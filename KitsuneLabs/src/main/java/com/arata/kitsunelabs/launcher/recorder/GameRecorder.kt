package com.arata.kitsunelabs.launcher.recorder

import android.content.Context
import android.content.Intent
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.os.Environment
import android.os.Handler
import android.os.Looper
import com.arata.kitsunelabs.launcher.R
import com.arata.kitsunelabs.launcher.game.launch.GameService
import com.arata.kitsunelabs.launcher.setting.RecorderSettings
import com.arata.kitsunelabs.launcher.utils.logging.Logger
import com.arata.kitsunelabs.launcher.vision.AIVisionService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

private const val TAG = "GameRecorder"
private const val MIME = "video/avc"
private const val MAX_PENDING_SAMPLES = 512
private const val AUDIO_START_TIMEOUT_MS = 5000L

/* muxer の起動前に出たサンプルを抱える。 */
private class PendingSample(
    val data: ByteArray,
    val info: MediaCodec.BufferInfo
)

private class FailureCleanup(
    val capture: NativeAudioCapture?,
    val context: Context?
)

/**
 * ゲーム画面だけを録るビルトインレコーダー。
 *
 * 画面は描画バッファを直接読み、音は libopenal の最終出力を拾う。
 * Android の画面・マイク権限は使わない。
 */
object GameRecorder {
    private enum class State { IDLE, RECORDING, STOPPING }

    private val lock = Any()
    private val controlLock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val stopExecutor = Executors.newSingleThreadExecutor()
    private val _isRecording = MutableStateFlow(false)
    private val _isStopping = MutableStateFlow(false)

    val isRecording: StateFlow<Boolean> = _isRecording
    val isStopping: StateFlow<Boolean> = _isStopping

    private var state: State = State.IDLE
    /** False for a capture-only session: frames are available, but no MP4 is created. */
    private var videoOutput = true
    private var lastCompletedFile: File? = null
    private var encoder: MediaCodec? = null
    private var encoderUsesImage = false
    private var encoderStride = 0
    private var encoderSliceHeight = 0
    private var audioCapture: NativeAudioCapture? = null
    private var muxer: MediaMuxer? = null
    private var outputFile: File? = null
    private var videoFormat: MediaFormat? = null
    private var audioFormat: MediaFormat? = null
    private var videoTrackIndex = -1
    private var audioTrackIndex = -1
    private var videoFormatReady = false
    private var audioFormatReady = false
    private var muxerStarted = false
    private var muxedVideoSamples = 0L
    private var muxedAudioSamples = 0L
    private var sampleWriteErrors = 0L
    private val pendingVideo = ArrayDeque<PendingSample>()
    private val pendingAudio = ArrayDeque<PendingSample>()

    /* 最初の映像フレームを音声との共通時刻原点にする。音声スレッドからも読む。 */
    @Volatile
    private var recordingStartNs = 0L
    private var appContext: Context? = null
    private var failureCleanup: FailureCleanup? = null

    /* キューに積めたフレーム数。フレームが全然来ないときの切り分け用。 */
    fun capturedFrames(): Int = RecorderBridge.nativeGetCapturedFrames()

    /* 音が来ないときは動画だけでも muxer を始めるための猶予。 */
    private val audioTimeout: Runnable = Runnable {
        synchronized(lock) {
            if (state == State.RECORDING && !muxerStarted) {
                if (recordingStartNs == 0L) {
                    // 映像開始前に音声を捨てている間は video-only を確定しない。
                    mainHandler.postDelayed(audioTimeout, AUDIO_START_TIMEOUT_MS)
                } else if (!RecorderBridge.nativeAudioTapBackendSeen()) {
                    // ゲームの音声初期化がまだなら、映像だけへは切り替えない。
                    mainHandler.postDelayed(audioTimeout, AUDIO_START_TIMEOUT_MS)
                } else if (audioFormatReady && audioFormat != null && pendingAudio.isNotEmpty()) {
                    maybeStartMuxerLocked()
                } else {
                    // format だけ来て sample が無い track も muxer を壊すから採用しない。
                    Logger.warning(TAG, "No audio samples; recording video only")
                    audioFormat = null
                    audioFormatReady = true
                    maybeStartMuxerLocked()
                }
            }
        }
    }

    /** Start one capture session. Returns null on success, or a user-facing error. */
    fun start(context: Context, saveVideo: Boolean): String? = synchronized(controlLock) {
        startLocked(context, saveVideo)
    }

    private fun startLocked(context: Context, saveVideo: Boolean): String? {
        runFailureCleanupLocked()
        synchronized(lock) {
            if (state != State.IDLE) {
                Logger.warning(TAG, "Start ignored before configure: state=$state")
                return null
            }
        }
        val resolution = RecorderSettings.resolution.getValue()
        val frameRate = RecorderSettings.frameRate.getValue()
        if (!RecorderBridge.nativeConfigure(resolution.maxDimension, frameRate.fps)) {
            Logger.error(TAG, "Native configure failed: ${RecorderBridge.nativeGetLastError()}")
            return context.getString(R.string.recorder_error_start)
        }

        synchronized(lock) {
            if (state != State.IDLE) {
                Logger.warning(TAG, "Start ignored after configure: state=$state")
                return null
            }
            state = State.RECORDING
            videoOutput = saveVideo
            lastCompletedFile = null
            appContext = context.applicationContext
            recordingStartNs = 0L
            videoFormatReady = false
            audioFormatReady = false
            videoFormat = null
            audioFormat = null
            videoTrackIndex = -1
            audioTrackIndex = -1
            muxerStarted = false
            muxedVideoSamples = 0L
            muxedAudioSamples = 0L
            sampleWriteErrors = 0L
            pendingVideo.clear()
            pendingAudio.clear()
            _isRecording.value = true
        }

        // OpenAL backend が見つかれば音も録る。権限リクエストは出さない。
        if (!saveVideo) {
            synchronized(lock) { audioFormatReady = true }
        } else if (RecorderBridge.nativeAudioTapAvailable()) {
            try {
                val capture = NativeAudioCapture(
                    baseNsProvider = { recordingStartNs },
                    onFormat = { format ->
                        synchronized(lock) {
                            audioFormat = format
                            audioFormatReady = true
                            maybeStartMuxerLocked()
                        }
                    },
                    onSample = { data, info ->
                        synchronized(lock) {
                            writeOrBufferLocked(PendingSample(data, info), isVideo = false)
                        }
                    }
                )
                audioCapture = capture
                capture.start()
            } catch (t: Throwable) {
                Logger.error(TAG, "Audio tap failed to start", t)
                audioCapture = null
                synchronized(lock) { audioFormatReady = true }
            }
        } else {
            synchronized(lock) { audioFormatReady = true }
        }

        RecorderBridge.setRecorderEnabled(true)
        Logger.info(TAG, "Capture started, fps=${frameRate.fps}, maxDimension=${resolution.maxDimension}, mp4=$saveVideo")
        notifyService(context)
        return null
    }

    private fun runFailureCleanup() = synchronized(controlLock) {
        runFailureCleanupLocked()
    }

    /* 古い停止処理が次の録画を切らないよう、開始前にも必ずここを通す。 */
    private fun runFailureCleanupLocked() {
        val cleanup = synchronized(lock) {
            failureCleanup.also { failureCleanup = null }
        } ?: return
        try {
            cleanup.capture?.stop()
        } catch (t: Throwable) {
            Logger.error(TAG, "Failed audio capture cleanup", t)
        }
        RecorderBridge.setRecorderEnabled(false)
        cleanup.context?.let(::notifyService)
    }

    /** 録画を止めて MP4 を完成させる。失敗時と未開始時は null。 */
    fun stop(): File? = synchronized(controlLock) {
        stopLocked()
    }

    /* codec の drain を UI スレッドで待たない。完了通知だけメインへ戻す。 */
    fun stopAsync(onComplete: ((File?) -> Unit)? = null) {
        stopExecutor.execute {
            val completed = try {
                stop()
            } catch (t: Throwable) {
                Logger.error(TAG, "Async recorder stop failed", t)
                null
            }
            if (onComplete != null) {
                mainHandler.post { onComplete(completed) }
            }
        }
    }

    private fun stopLocked(): File? {
        synchronized(lock) {
            // 停止の再入では新しく失敗させず、さっき完成したファイルをそのまま返す。
            if (state == State.IDLE) {
                val result = lastCompletedFile
                if (result == null) {
                    Logger.error(TAG, "Stop rejected: no active recording and no completed file")
                } else {
                    Logger.info(TAG, "Duplicate stop: already saved ${result.absolutePath}")
                }
                return result
            }
            state = State.STOPPING
            _isStopping.value = true
        }
        Logger.info(TAG, "Stop requested")
        // AI sharing belongs to this capture session and must not outlive it.
        AIVisionService.stop()
        // 音を先に止めてエンコーダをドレインしてから、映像を止める。
        val capture = audioCapture
        audioCapture = null
        mainHandler.removeCallbacks(audioTimeout)
        try {
            capture?.stop()
        } catch (t: Throwable) {
            Logger.error(TAG, "Audio capture stop failed", t)
        }

        RecorderBridge.setRecorderEnabled(false)
        val captured = capturedFrames()
        if (captured == 0) {
            Logger.error(TAG, "No frames were captured. Check the active renderer.")
        } else {
            Logger.info(TAG, "Captured frames: $captured")
        }

        if (!videoOutput) {
            val captureContext = synchronized(lock) {
                val current = appContext
                appContext = null
                recordingStartNs = 0L
                lastCompletedFile = null
                state = State.IDLE
                _isRecording.value = false
                _isStopping.value = false
                current
            }
            captureContext?.let(::notifyService)
            return null
        }

        var finishedFile: File? = null
        var context: Context? = null
        synchronized(lock) {
            if (state == State.IDLE) {
                val result = lastCompletedFile
                Logger.warning(TAG, "Stop finished on another path: result=$result")
                _isStopping.value = false
                return result
            }
            finishedFile = releaseEncoderLocked(finalize = true)
            context = appContext
            appContext = null
            recordingStartNs = 0L
            lastCompletedFile = finishedFile
            state = State.IDLE
            _isRecording.value = false
            _isStopping.value = false
        }

        if (context != null) {
            notifyService(context)
            if (finishedFile != null) scanFile(context, finishedFile)
        }
        return finishedFile
    }

    /* native の変換スレッドから呼ばれる。 */
    fun onFrame(frame: ByteArray, width: Int, height: Int, timestampNs: Long) {
        synchronized(lock) {
            if (state != State.RECORDING || !videoOutput) return
            if (width < 2 || height < 2) return
            if (frame.size.toLong() != width.toLong() * height * 3 / 2) return

            if (recordingStartNs == 0L) {
                recordingStartNs = timestampNs
                // AAC の初期化時間を録画開始ではなく映像開始から数える。
                mainHandler.removeCallbacks(audioTimeout)
                mainHandler.postDelayed(audioTimeout, AUDIO_START_TIMEOUT_MS)
            }
            if (encoder == null) Logger.info(TAG, "First frame ${width}x${height}")
            val ptsUs = ((timestampNs - recordingStartNs) / 1000L).coerceAtLeast(0L)

            try {
                if (encoder == null && !ensureEncoderLocked(width, height)) {
                    failLocked("Encoder setup failed")
                    return
                }
                val mediaCodec = encoder ?: return
                val index = mediaCodec.dequeueInputBuffer(0)
                if (index < 0) return

                val inputSize = if (encoderUsesImage) {
                    YuvFrameWriter.write(mediaCodec, index, frame, width, height)
                    frame.size
                } else {
                    YuvFrameWriter.writePacked(
                        mediaCodec, index, frame, width, height, encoderStride, encoderSliceHeight
                    )
                }
                // Image を使っても queueInputBuffer は指定サイズで入力範囲を切る。0 にすると空フレームだ。
                mediaCodec.queueInputBuffer(index, 0, inputSize, ptsUs, 0)
                drainLocked(mediaCodec, finalize = false)
            } catch (t: Throwable) {
                Logger.error(TAG, "Failed to encode frame", t)
                failLocked("Frame encoding failed")
            }
        }
    }

    private fun failLocked(reason: String) {
        Logger.error(TAG, reason)
        releaseEncoderLocked(finalize = false)
        val context = appContext
        val failedCapture = audioCapture
        audioCapture = null
        appContext = null
        lastCompletedFile = null
        state = State.IDLE
        _isRecording.value = false
        _isStopping.value = false
        mainHandler.removeCallbacks(audioTimeout)
        failureCleanup = FailureCleanup(failedCapture, context)
        mainHandler.post {
            // 音声スレッドのコールバックは lock が要るので、ここでは lock を持たない。
            runFailureCleanup()
        }
    }

    private fun ensureEncoderLocked(width: Int, height: Int): Boolean {
        var newEncoder: MediaCodec? = null
        var newMuxer: MediaMuxer? = null
        try {
            val context = appContext ?: return false
            val fps = RecorderSettings.frameRate.getValue().fps
            newEncoder = MediaCodec.createEncoderByType(MIME)
            val colorFormats = newEncoder.codecInfo.getCapabilitiesForType(MIME).colorFormats
            val colorFormat = YuvFrameWriter.selectColorFormat(colorFormats)
                ?: throw IllegalStateException("Encoder does not accept YUV420 input")
            val format = MediaFormat.createVideoFormat(MIME, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, colorFormat)
                setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT601_NTSC)
                setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
                setInteger(MediaFormat.KEY_BIT_RATE, RecorderSettings.bitrateMbps.getValue() * 1_000_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
            }
            newEncoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            newEncoder.start()
            encoderUsesImage =
                colorFormat == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
            encoderStride = width
            encoderSliceHeight = height
            if (!encoderUsesImage) {
                val inputFormat = newEncoder.inputFormat
                if (inputFormat.containsKey(MediaFormat.KEY_STRIDE)) {
                    encoderStride = inputFormat.getInteger(MediaFormat.KEY_STRIDE)
                }
                if (inputFormat.containsKey(MediaFormat.KEY_SLICE_HEIGHT)) {
                    encoderSliceHeight = inputFormat.getInteger(MediaFormat.KEY_SLICE_HEIGHT)
                }
                require(encoderStride >= width && encoderStride % 2 == 0)
                require(encoderSliceHeight >= height && encoderSliceHeight % 2 == 0)
            }

            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES), "KitsuneLabs")
            if (!dir.isDirectory && !dir.mkdirs()) {
                throw IllegalStateException("Cannot create recorder output directory: $dir")
            }
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(Date())
            val file = File(dir, "game-$stamp.mp4")
            newMuxer = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            encoder = newEncoder
            muxer = newMuxer
            outputFile = file
            Logger.info(TAG, "Encoder ready: ${file.absolutePath}")
            return true
        } catch (t: Throwable) {
            encoderUsesImage = false
            encoderStride = 0
            encoderSliceHeight = 0
            Logger.error(TAG, "Could not create video encoder", t)
            try {
                newEncoder?.stop()
            } catch (_: Throwable) {
            }
            try {
                newEncoder?.release()
            } catch (_: Throwable) {
            }
            try {
                newMuxer?.release()
            } catch (_: Throwable) {
            }
            return false
        }
    }

    /* 映像と音のフォーマットが揃ってから muxer を起動する。 */
    private fun maybeStartMuxerLocked() {
        val mediaMuxer = muxer ?: return
        if (muxerStarted || !videoFormatReady || !audioFormatReady) return
        val selectedAudioFormat = audioFormat
        if (selectedAudioFormat != null && pendingAudio.isEmpty()) return
        videoTrackIndex = mediaMuxer.addTrack(videoFormat ?: return)
        if (selectedAudioFormat != null) {
            audioTrackIndex = mediaMuxer.addTrack(selectedAudioFormat)
        } else {
            Logger.warning(TAG, "Recording without audio track")
        }
        mediaMuxer.start()
        muxerStarted = true
        Logger.info(TAG, "Muxer started, video=$videoTrackIndex audio=$audioTrackIndex")
        for (sample in pendingVideo) {
            mediaMuxer.writeSampleData(videoTrackIndex, ByteBuffer.wrap(sample.data), sample.info)
            muxedVideoSamples++
        }
        for (sample in pendingAudio) {
            if (audioTrackIndex < 0) break
            mediaMuxer.writeSampleData(audioTrackIndex, ByteBuffer.wrap(sample.data), sample.info)
            muxedAudioSamples++
        }
        pendingVideo.clear()
        pendingAudio.clear()
    }

    private fun writeOrBufferLocked(sample: PendingSample, isVideo: Boolean) {
        if (state == State.IDLE) return
        val mediaMuxer = muxer
        if (muxerStarted && mediaMuxer != null) {
            val track = if (isVideo) videoTrackIndex else audioTrackIndex
            if (track < 0) return
            try {
                mediaMuxer.writeSampleData(track, ByteBuffer.wrap(sample.data), sample.info)
                if (isVideo) muxedVideoSamples++ else muxedAudioSamples++
            } catch (t: Throwable) {
                sampleWriteErrors++
                if (sampleWriteErrors == 1L || sampleWriteErrors % 64L == 0L) {
                    Logger.error(
                        TAG,
                        "Failed to write sample: video=$isVideo, pts=${sample.info.presentationTimeUs}, size=${sample.info.size}, flags=${sample.info.flags}, errors=$sampleWriteErrors",
                        t
                    )
                }
            }
        } else {
            val pending = if (isVideo) pendingVideo else pendingAudio
            // 描画が止まっても音声だけでメモリを食い続けないようにする。
            if (pending.size >= MAX_PENDING_SAMPLES) pending.removeFirst()
            pending.add(sample)
            maybeStartMuxerLocked()
        }
    }

    private fun drainLocked(mediaCodec: MediaCodec, finalize: Boolean) {
        val maxAttempts = if (finalize) 200 else 1
        val timeoutUs = if (finalize) 10_000L else 0L
        var attempt = 0
        val info = MediaCodec.BufferInfo()
        while (attempt < maxAttempts) {
            attempt++
            val index = mediaCodec.dequeueOutputBuffer(info, timeoutUs)
            if (index == MediaCodec.INFO_TRY_AGAIN_LATER) {
                // EOS 後は encoder が吐き切るまで待つ。ここで帰ると最後の sample が欠ける。
                if (finalize) continue
                return
            }
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                videoFormat = mediaCodec.outputFormat
                videoFormatReady = true
                maybeStartMuxerLocked()
                continue
            }
            if (index == MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED) continue
            if (index < 0) return

            val output = mediaCodec.getOutputBuffer(index)
            if (output != null && info.size > 0 &&
                (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                output.position(info.offset)
                output.limit(info.offset + info.size)
                val copy = ByteArray(info.size)
                output.get(copy)
                writeOrBufferLocked(
                    PendingSample(copy, MediaCodec.BufferInfo().apply {
                        set(0, info.size, info.presentationTimeUs, info.flags)
                    }),
                    isVideo = true
                )
            }
            val endOfStream = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
            mediaCodec.releaseOutputBuffer(index, false)
            if (endOfStream) return
        }
    }

    /* エンコーダーと muxer を解放して、完成したファイルがあれば返す。 */
    private fun releaseEncoderLocked(finalize: Boolean): File? {
        val mediaCodec = encoder
        val mediaMuxer = muxer
        if (mediaCodec == null) {
            Logger.error(
                TAG,
                "Cannot finalize: encoder is null, finalize=$finalize, muxerStarted=$muxerStarted, video=$muxedVideoSamples, audio=$muxedAudioSamples"
            )
            return null
        }

        try {
            if (finalize) {
                val eosIndex = mediaCodec.dequeueInputBuffer(10_000L)
                if (eosIndex >= 0) {
                    val ptsUs = ((System.nanoTime() - recordingStartNs) / 1000L).coerceAtLeast(0L)
                    mediaCodec.queueInputBuffer(
                        eosIndex, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                    )
                } else {
                    Logger.warning(TAG, "No video input buffer available for EOS")
                }
                drainLocked(mediaCodec, finalize = true)
                Logger.info(
                    TAG,
                    "Video drained: videoFormat=$videoFormatReady, audioFormat=$audioFormatReady, muxerStarted=$muxerStarted, pendingVideo=${pendingVideo.size}, pendingAudio=${pendingAudio.size}, video=$muxedVideoSamples, audio=$muxedAudioSamples"
                )
                // 音が来ていないときはここで動画だけの muxer を始める。
                if (!muxerStarted) {
                    if (audioFormat != null && pendingAudio.isEmpty()) {
                        Logger.warning(TAG, "Dropping empty audio track")
                        audioFormat = null
                    }
                    audioFormatReady = true
                    maybeStartMuxerLocked()
                }
            }
        } catch (t: Throwable) {
            Logger.error(TAG, "Failed while draining recorder", t)
        }
        try {
            mediaCodec.stop()
        } catch (t: Throwable) {
            Logger.warning(TAG, "Failed to stop video encoder", t)
        }
        try {
            mediaCodec.release()
        } catch (t: Throwable) {
            Logger.warning(TAG, "Failed to release video encoder", t)
        }

        // drain 中に muxer を必要とするから、ここで初めてフィールドを捨てる。
        encoder = null
        encoderUsesImage = false
        encoderStride = 0
        encoderSliceHeight = 0
        muxer = null

        var completed: File? = null
        if (mediaMuxer != null) {
            val audioComplete = audioTrackIndex < 0 || muxedAudioSamples > 0
            try {
                if (finalize && muxerStarted && muxedVideoSamples > 0 && audioComplete) {
                    mediaMuxer.stop()
                    completed = outputFile
                }
            } catch (t: Throwable) {
                Logger.error(TAG, "Failed to finalise recording", t)
                completed = null
            } finally {
                try {
                    mediaMuxer.release()
                } catch (t: Throwable) {
                    Logger.warning(TAG, "Failed to release recorder muxer", t)
                }
            }
        }
        // 0 sample や stop 失敗のファイルを完成品として残さない。
        if (completed == null) outputFile?.delete()
        if (completed != null) {
            Logger.info(
                TAG,
                "Recording saved to ${completed.absolutePath}, video=$muxedVideoSamples, audio=$muxedAudioSamples, videoOnly=${audioTrackIndex < 0}, writeErrors=$sampleWriteErrors"
            )
        } else {
            Logger.error(
                TAG,
                "Recording discarded: finalize=$finalize, muxer=${mediaMuxer != null}, muxerStarted=$muxerStarted, videoFormat=$videoFormatReady, audioFormat=$audioFormatReady, video=$muxedVideoSamples, audio=$muxedAudioSamples, writeErrors=$sampleWriteErrors"
            )
        }
        outputFile = null
        videoFormat = null
        audioFormat = null
        videoTrackIndex = -1
        audioTrackIndex = -1
        videoFormatReady = false
        audioFormatReady = false
        muxerStarted = false
        muxedVideoSamples = 0L
        muxedAudioSamples = 0L
        sampleWriteErrors = 0L
        pendingVideo.clear()
        pendingAudio.clear()
        return completed
    }

    private fun notifyService(context: Context) {
        runCatching {
            context.startService(Intent(context, GameService::class.java))
        }.onFailure { Logger.warning(TAG, "Could not refresh game service notification", it) }
    }

    private fun scanFile(context: Context, file: File) {
        runCatching {
            MediaScannerConnection.scanFile(
                context.applicationContext,
                arrayOf(file.absolutePath),
                arrayOf("video/mp4"),
                null
            )
        }.onFailure { Logger.warning(TAG, "Media scan failed", it) }
    }
}
