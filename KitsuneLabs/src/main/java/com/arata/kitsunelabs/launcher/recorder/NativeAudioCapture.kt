package com.arata.kitsunelabs.launcher.recorder

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import com.arata.kitsunelabs.launcher.utils.logging.Logger
import java.util.concurrent.atomic.AtomicBoolean

private const val AUDIO_TAG = "KitsuneAudioTapKt"
private const val AAC_MIME = "audio/mp4a-latm"
private const val DEFAULT_RATE = 48000
private const val DEFAULT_CHANNELS = 2

/**
 * OpenAL/AAudio 出力タップから PCM を読んで AAC にする。
 *
 * MediaProjection は使わない。libopenal の AAudioStream_write をフックして
 * 最終ミックスを直接拾うから、ほかのアプリの音も権限ダイアログも出ない。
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
        val pcm = ByteArray(4096)
        var localEncoder: MediaCodec? = null
        var rate = 0
        var channels = 0
        try {
            while (running.get()) {
                val read = RecorderBridge.nativeAudioTapRead(pcm, pcm.size)
                if (read <= 0) {
                    if (running.get()) Thread.sleep(4L)
                    continue
                }
                if (localEncoder == null) {
                    rate = RecorderBridge.nativeAudioTapRate().takeIf { it > 0 } ?: DEFAULT_RATE
                    channels = RecorderBridge.nativeAudioTapChannels().takeIf { it in 1..2 } ?: DEFAULT_CHANNELS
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

                val base = baseNsProvider()
                val ptsUs = if (base == 0L) 0L else
                    ((System.currentTimeMillis() * 1_000_000L - base) / 1000L).coerceAtLeast(0L)
                val enc = localEncoder
                val index = enc.dequeueInputBuffer(0)
                if (index < 0) continue
                val input = enc.getInputBuffer(index) ?: continue
                input.clear()
                input.put(pcm, 0, read)
                enc.queueInputBuffer(index, 0, read, ptsUs, 0)
                drain(enc, finalize = false)
            }
        } catch (t: Throwable) {
            Logger.error(AUDIO_TAG, "Audio tap loop failed", t)
        } finally {
            localEncoder?.let { enc ->
                try {
                    enc.signalEndOfInputStream()
                    drain(enc, finalize = true)
                } catch (t: Throwable) {
                    Logger.error(AUDIO_TAG, "Audio drain failed", t)
                }
                try {
                    enc.stop()
                } catch (_: Throwable) {
                }
                try {
                    enc.release()
                } catch (_: Throwable) {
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
            if (index == MediaCodec.INFO_TRY_AGAIN_LATER) return
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                onFormat(encoder.outputFormat)
                continue
            }
            if (index == MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED) continue
            if (index < 0) return
            if (info.size > 0) {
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
        running.set(false)
        try {
            thread?.join(3000L)
        } catch (_: Throwable) {
        }
        thread = null
        RecorderBridge.nativeAudioTapStop()
        Logger.info(
            AUDIO_TAG,
            "Audio tap stopped, dropped=${RecorderBridge.nativeAudioTapDropped()}"
        )
    }
}
