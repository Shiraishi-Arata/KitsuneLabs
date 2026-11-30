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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val TAG = "GameRecorder"
private const val MIME = "video/avc"

/**
 * ゲーム画面だけを録るビルトインレコーダー。
 *
 * 権限ダイアログは出さない。画面キャプチャじゃなくてゲームの GL フレームバッファを
 * 直接読むから、操作レイヤーも IME も通知も入らない。フレームの取得時刻から
 * PTS を作るから、ゲームが重くなっても動画が早送りにならない。
 */
object GameRecorder {
    private enum class State { IDLE, RECORDING, STOPPING }

    private val lock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val _isRecording = MutableStateFlow(false)

    /* 録画状態。ゲーム内メニューからそのまま collect して使える。 */
    val isRecording: StateFlow<Boolean> = _isRecording

    private var state: State = State.IDLE
    private var encoder: MediaCodec? = null
    private var muxer: MediaMuxer? = null
    private var outputFile: File? = null
    private var trackIndex = -1
    private var muxerStarted = false
    private var baseWallNs = 0L
    private var appContext: Context? = null

    /* キューに積めたフレーム数。フレームが全然来ないときの切り分け用。 */
    fun capturedFrames(): Int = RecorderBridge.nativeGetCapturedFrames()

    /* 成功したら null、失敗したらユーザーに見せるエラーメッセージを返す。 */
    fun start(context: Context): String? {
        // [lock] を持ったまま native を呼ばないで。変換スレッドが native のロックを
        // 持ったまま onFrame() を呼んでるからデッドロックする。
        val resolution = RecorderSettings.resolution.getValue()
        val frameRate = RecorderSettings.frameRate.getValue()
        if (!RecorderBridge.nativeConfigure(resolution.maxDimension, frameRate.fps)) {
            Logger.error(TAG, "Native configure failed: ${RecorderBridge.nativeGetLastError()}")
            return context.getString(R.string.recorder_error_start)
        }

        synchronized(lock) {
            if (state != State.IDLE) return null
            state = State.RECORDING
            appContext = context.applicationContext
            baseWallNs = 0L
            _isRecording.value = true
        }

        RecorderBridge.nativeSetRecording(true)
        Logger.info(TAG, "Recording started, fps=${frameRate.fps}, maxDimension=${resolution.maxDimension}")
        notifyService(context)
        return null
    }

    /**
     * 録画を止めて MP4 を完成させる。どのスレッドから呼んでもいいし、
     * 録画してないときに呼んでも何も起きない。
     */
    fun stop() {
        // まずキャプチャを止めてからエンコーダーを壊す。ロック順を逆にすると
        // 絶対デッドロックするからな。
        RecorderBridge.nativeSetRecording(false)
        val captured = capturedFrames()
        if (captured == 0) {
            Logger.error(TAG, "No frames were captured. Check the active renderer.")
        } else {
            Logger.info(TAG, "Captured frames: $captured")
        }

        var finishedFile: File? = null
        var context: Context? = null
        synchronized(lock) {
            if (state == State.IDLE) return
            state = State.STOPPING
            finishedFile = releaseEncoderLocked(finalize = true)
            context = appContext
            appContext = null
            baseWallNs = 0L
            state = State.IDLE
            _isRecording.value = false
        }

        if (context != null) {
            notifyService(context)
            if (finishedFile != null) scanFile(context, finishedFile)
        }
    }

    /* native の変換スレッドから呼ばれる。 */
    fun onFrame(frame: ByteArray, width: Int, height: Int, timestampNs: Long) {
        synchronized(lock) {
            if (state != State.RECORDING) return
            if (width < 2 || height < 2) return
            if (frame.size.toLong() != width.toLong() * height * 3 / 2) return

            // フレーム数じゃなく取得時刻から PTS を出す。ここがズレると早送りになる。
            if (baseWallNs == 0L) {
                baseWallNs = timestampNs
                Logger.info(TAG, "First frame ${width}x${height}")
            }
            val ptsUs = ((timestampNs - baseWallNs) / 1000L).coerceAtLeast(0L)

            try {
                if (encoder == null && !ensureEncoderLocked(width, height)) {
                    failLocked("Encoder setup failed")
                    return
                }
                val mediaCodec = encoder ?: return
                val index = mediaCodec.dequeueInputBuffer(0)
                if (index < 0) return // 詰まってたら捨てる

                val buffer = mediaCodec.getInputBuffer(index)
                if (buffer == null) {
                    mediaCodec.queueInputBuffer(index, 0, 0, ptsUs, 0)
                    return
                }
                buffer.clear()
                buffer.put(frame)
                mediaCodec.queueInputBuffer(index, 0, frame.size, ptsUs, 0)
                drainLocked(mediaCodec, finalize = false)
            } catch (t: Throwable) {
                Logger.error(TAG, "Failed to encode frame", t)
                failLocked("Frame encoding failed")
            }
        }
    }

    /* [lock] を持った変換スレッドから呼ぶ。native の後始末はメインに投げる。 */
    private fun failLocked(reason: String) {
        Logger.error(TAG, reason)
        releaseEncoderLocked(finalize = false)
        val context = appContext
        appContext = null
        state = State.IDLE
        _isRecording.value = false
        mainHandler.post {
            RecorderBridge.nativeSetRecording(false)
            if (context != null) notifyService(context)
        }
    }

    /* 最初のフレームでエンコーダーと muxer を作る。 */
    private fun ensureEncoderLocked(width: Int, height: Int): Boolean {
        var newEncoder: MediaCodec? = null
        var newMuxer: MediaMuxer? = null
        try {
            val context = appContext ?: return false
            val fps = RecorderSettings.frameRate.getValue().fps
            val format = MediaFormat.createVideoFormat(MIME, width, height).apply {
                setInteger(
                    MediaFormat.KEY_COLOR_FORMAT,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar
                )
                setInteger(MediaFormat.KEY_BIT_RATE, RecorderSettings.bitrateMbps.getValue() * 1_000_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
            }
            newEncoder = MediaCodec.createEncoderByType(MIME)
            newEncoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            newEncoder.start()

            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES), "KitsuneLabs")
            if (!dir.isDirectory && !dir.mkdirs()) {
                throw IllegalStateException("Cannot create recorder output directory: $dir")
            }
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            val file = File(dir, "game-$stamp.mp4")
            newMuxer = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            encoder = newEncoder
            muxer = newMuxer
            outputFile = file
            Logger.info(TAG, "Encoder ready: ${file.absolutePath}")
            return true
        } catch (t: Throwable) {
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

    private fun drainLocked(mediaCodec: MediaCodec, finalize: Boolean) {
        val maxAttempts = if (finalize) 200 else 1
        val timeoutUs = if (finalize) 10_000L else 0L
        var attempt = 0
        val info = MediaCodec.BufferInfo()
        while (attempt < maxAttempts) {
            attempt++
            val index = mediaCodec.dequeueOutputBuffer(info, timeoutUs)
            if (index == MediaCodec.INFO_TRY_AGAIN_LATER) return
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                val mediaMuxer = muxer ?: return
                if (!muxerStarted) {
                    trackIndex = mediaMuxer.addTrack(mediaCodec.outputFormat)
                    mediaMuxer.start()
                    muxerStarted = true
                    Logger.info(TAG, "Muxer started, track=$trackIndex")
                }
                continue
            }
            if (index == MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED) continue
            if (index < 0) return

            val output = mediaCodec.getOutputBuffer(index)
            if (output != null && muxerStarted && info.size > 0 && trackIndex >= 0) {
                output.position(info.offset)
                output.limit(info.offset + info.size)
                muxer?.writeSampleData(trackIndex, output, info)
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
        this.encoder = null
        this.muxer = null
        if (mediaCodec == null) return null

        try {
            if (finalize) {
                try {
                    mediaCodec.signalEndOfInputStream()
                } catch (_: Throwable) {
                }
                drainLocked(mediaCodec, finalize = true)
            }
        } catch (t: Throwable) {
            Logger.error(TAG, "Failed while draining recorder", t)
        }
        try {
            mediaCodec.stop()
        } catch (_: Throwable) {
        }
        try {
            mediaCodec.release()
        } catch (_: Throwable) {
        }

        var completed: File? = null
        if (mediaMuxer != null) {
            try {
                if (muxerStarted) mediaMuxer.stop()
                mediaMuxer.release()
                completed = outputFile
                Logger.info(TAG, "Recording saved to ${completed?.absolutePath}, started=$muxerStarted")
            } catch (t: Throwable) {
                Logger.error(TAG, "Failed to finalise recording", t)
                completed = null
            }
        }
        outputFile = null
        trackIndex = -1
        muxerStarted = false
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
