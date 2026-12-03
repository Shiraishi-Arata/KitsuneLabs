package com.arata.kitsunelabs.launcher.recorder

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Process
import com.arata.kitsunelabs.launcher.utils.logging.Logger
import java.util.concurrent.atomic.AtomicBoolean

private const val AUDIO_TAG = "KitsuneAudioTapKt"
private const val AAC_MIME = "audio/mp4a-latm"

/* 各 PCM チャンクの enqueue 時刻を使い、読み出し遅延や欠落を PTS に累積させない。 */
internal class AudioSampleClock {
    private var rate = 0
    private var endPtsUs: Long? = null

    fun next(timestampNs: Long, recordingStartNs: Long, sampleRate: Int, frameCount: Long): Long? {
        if (recordingStartNs <= 0L || timestampNs < recordingStartNs) return null
        require(sampleRate > 0 && frameCount >= 0L)
        if (rate == 0) rate = sampleRate
        check(rate == sampleRate) { "PCM sample rate changed during recording" }
        val ptsUs = ((timestampNs - recordingStartNs) / 1000L).coerceAtLeast(0L)
        endPtsUs = ptsUs + frameCount * 1_000_000L / rate
        return ptsUs
    }

    fun endPtsUs(): Long? = endPtsUs
}

/**
 * OpenAL の Oboe/AAudio 出力から PCM を読んで AAC にする。
 * libopenal の最終ミックスだけだから、マイクも他アプリの音も入らない。
 */
class NativeAudioCapture(
    private val baseNsProvider: () -> Long,
    private val onFormat: (MediaFormat) -> Unit,
    private val onSample: (ByteArray, MediaCodec.BufferInfo) -> Unit
) {
    private val running = AtomicBoolean(false)
    private var encoder: MediaCodec? = null
    private var thread: Thread? = null

    fun start() {
        if (running.get()) return
        RecorderBridge.nativeAudioTapStart()
        running.set(true)
        thread = Thread({ loop() }, "KitsuneAudioTapReader").also { it.start() }
        Logger.info(AUDIO_TAG, "Audio tap reader started")
    }

    private fun loop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val pcm = ByteArray(4096)
        val timing = LongArray(3)
        val sampleClock = AudioSampleClock()
        var localEncoder: MediaCodec? = null
        var rate = 0
        var channels = 0
        var pendingRead = 0
        var pendingPtsUs = 0L
        try {
            while (true) {
                if (pendingRead == 0) {
                    val read = RecorderBridge.nativeAudioTapRead(pcm, pcm.size, timing)
                    if (read <= 0) {
                        if (!running.get()) break
                        try {
                            Thread.sleep(4L)
                        } catch (_: InterruptedException) {
                        }
                        continue
                    }
                    val baseNs = baseNsProvider()
                    // 最初の映像フレームより前の PCM は記録しない。
                    if (baseNs <= 0L || timing[0] < baseNs) continue
                    if (localEncoder == null) {
                        rate = timing[1].toInt().also { require(it > 0) }
                        channels = timing[2].toInt().also { require(it in 1..2) }
                        val format = MediaFormat.createAudioFormat(AAC_MIME, rate, channels).apply {
                            setInteger(
                                MediaFormat.KEY_AAC_PROFILE,
                                MediaCodecInfo.CodecProfileLevel.AACObjectLC
                            )
                            setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
                            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, pcm.size)
                        }
                        val newEncoder = MediaCodec.createEncoderByType(AAC_MIME)
                        newEncoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                        newEncoder.start()
                        localEncoder = newEncoder
                        encoder = newEncoder
                        Logger.info(AUDIO_TAG, "Audio encoder started: $rate Hz, $channels ch")
                    }

                    check(timing[1].toInt() == rate && timing[2].toInt() == channels) {
                        "OpenAL stream format changed during recording"
                    }
                    val frameCount = (read / (channels * 2)).toLong()
                    val ptsUs = sampleClock.next(timing[0], baseNs, rate, frameCount) ?: continue
                    pendingRead = read
                    pendingPtsUs = ptsUs
                }

                val enc = localEncoder ?: continue
                val index = enc.dequeueInputBuffer(if (running.get()) 10_000L else 0L)
                if (index < 0) {
                    // 読み出し済み PCM を保持したまま出力側を空けて再試行する。
                    drain(enc, finalize = false)
                    if (!running.get()) break
                    continue
                }
                val input = checkNotNull(enc.getInputBuffer(index)) {
                    "Encoder returned a null input buffer"
                }
                input.clear()
                input.put(pcm, 0, pendingRead)
                enc.queueInputBuffer(index, 0, pendingRead, pendingPtsUs, 0)
                pendingRead = 0
                drain(enc, finalize = false)
            }
        } catch (t: Throwable) {
            Logger.error(AUDIO_TAG, "Audio tap loop failed", t)
        } finally {
            localEncoder?.let { enc ->
                try {
                    val eosIndex = enc.dequeueInputBuffer(10_000L)
                    if (eosIndex >= 0) {
                        val ptsUs = sampleClock.endPtsUs() ?: 0L
                        enc.queueInputBuffer(
                            eosIndex, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                        )
                    } else {
                        Logger.warning(AUDIO_TAG, "No audio input buffer available for EOS")
                    }
                    drain(enc, finalize = true)
                } catch (t: Throwable) {
                    Logger.error(AUDIO_TAG, "Audio drain failed", t)
                }
                try {
                    enc.stop()
                } catch (t: Throwable) {
                    Logger.warning(AUDIO_TAG, "Failed to stop audio encoder", t)
                }
                try {
                    enc.release()
                } catch (t: Throwable) {
                    Logger.warning(AUDIO_TAG, "Failed to release audio encoder", t)
                }
            }
            encoder = null
            Logger.info(AUDIO_TAG, "Audio tap reader stopped")
        }
    }

    private fun drain(encoder: MediaCodec, finalize: Boolean) {
        val info = MediaCodec.BufferInfo()
        val attempts = if (finalize) 200 else 1
        val timeout = if (finalize) 10_000L else 0L
        var attempt = 0
        while (attempt < attempts) {
            attempt++
            val index = encoder.dequeueOutputBuffer(info, timeout)
            if (index == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (finalize) continue
                return
            }
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                onFormat(encoder.outputFormat)
                continue
            }
            if (index == MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED) continue
            if (index < 0) return
            if (info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                val output = encoder.getOutputBuffer(index)
                if (output != null) {
                    output.position(info.offset)
                    output.limit(info.offset + info.size)
                    val copy = ByteArray(info.size)
                    output.get(copy)
                    onSample(copy, MediaCodec.BufferInfo().apply {
                        set(0, info.size, info.presentationTimeUs, info.flags)
                    })
                }
            }
            val end = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
            encoder.releaseOutputBuffer(index, false)
            if (end) return
        }
    }

    fun stop() {
        RecorderBridge.nativeAudioTapStop()
        running.set(false)
        val reader = thread
        reader?.interrupt()
        var interrupted = false
        while (reader?.isAlive == true) {
            try {
                reader.join()
            } catch (_: InterruptedException) {
                interrupted = true
            }
        }
        if (interrupted) Thread.currentThread().interrupt()
        thread = null
        Logger.info(
            AUDIO_TAG,
            "Audio tap stopped, dropped=${RecorderBridge.nativeAudioTapDropped()}"
        )
    }
}
