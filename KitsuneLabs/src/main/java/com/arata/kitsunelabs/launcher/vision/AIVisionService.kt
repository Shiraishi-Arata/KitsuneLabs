package com.arata.kitsunelabs.launcher.vision

import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import com.arata.kitsunelabs.launcher.recorder.RecorderBridge
import com.arata.kitsunelabs.launcher.utils.logging.Logger
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.cio.CIO
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.header
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondBytesWriter
import io.ktor.server.response.respondText
import io.ktor.server.routing.RoutingContext
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.SecureRandom

private const val TAG = "AIVisionService"

/** 最新の1フレームだけを保持する（NV12 のまま）。 */
private class LatestFrame {
    private val lock = Any()
    private var data: ByteArray? = null
    @Volatile var width: Int = 0
        private set
    @Volatile var height: Int = 0
        private set
    @Volatile var frameTimeNs: Long = 0L
        private set
    @Volatile var sequence: Long = 0L
        private set

    fun update(frame: ByteArray, w: Int, h: Int, timestampNs: Long) {
        val copy = frame.copyOf()
        synchronized(lock) {
            data = copy
            width = w
            height = h
            frameTimeNs = timestampNs
            sequence += 1
        }
    }

    fun snapshot(): FrameSnapshot? = synchronized(lock) {
        val bytes = data ?: return null
        FrameSnapshot(bytes, width, height, frameTimeNs, sequence)
    }

    fun clear() = synchronized(lock) {
        data = null
        width = 0
        height = 0
        frameTimeNs = 0L
        sequence = 0L
    }

    data class FrameSnapshot(
        val nv12: ByteArray,
        val width: Int,
        val height: Int,
        val timestampNs: Long,
        val sequence: Long,
    )
}

/**
 * ゲーム画面を AI クライアントへ共有するための読み取り専用 HTTP サーバ。
 *
 * 内蔵レコーダーと同じ NV12 フレームを使い、MP4 は作らない。
 * 最新フレームをメモリ上にだけ保持し、`/v1/vision/snapshot.jpg` と
 * `/v1/vision/stream.mjpeg` で配信する。認証はランダムなアクセスキー。
 */
object AIVisionService {
    private const val JPEG_QUALITY = 80
    private const val MIN_STREAM_FPS = 1
    private const val MAX_STREAM_FPS = 15
    private const val STREAM_BOUNDARY = "kitsune-vision-frame"
    private const val PREFERRED_PORT = 8211

    private val frame = LatestFrame()
    private val stateLock = Any()

    private var server: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>? = null
    private var accessKey: String = ""
    private var port: Int = 0
    private var host: String = "127.0.0.1"
    private var startedAtNs: Long = 0L
    private var encodedFrames: Long = 0L

    private val _isEnabled = MutableStateFlow(false)
    val isEnabled: StateFlow<Boolean> = _isEnabled

    private val _snapshotUrl = MutableStateFlow<String?>(null)
    val snapshotUrl: StateFlow<String?> = _snapshotUrl

    private val _streamUrl = MutableStateFlow<String?>(null)
    val streamUrl: StateFlow<String?> = _streamUrl

    private val _statusUrl = MutableStateFlow<String?>(null)
    val statusUrl: StateFlow<String?> = _statusUrl

    /** 開始する。失敗した場合はユーザーに表示するエラーメッセージを返す。 */
    fun start(): String? = synchronized(stateLock) {
        if (_isEnabled.value) return null
        var engine: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>? = null
        return try {
            val key = generateAccessKey()
            val lanHost = findLanAddress() ?: "127.0.0.1"
            val candidate = embeddedServer(CIO, port = PREFERRED_PORT) {
                routing {
                    get("/v1/vision/snapshot.jpg") { if (authorize(call)) serveSnapshot(call) }
                    get("/v1/vision/stream.mjpeg") { if (authorize(call)) serveStream(call) }
                    get("/v1/vision/status") { if (authorize(call)) serveStatus(call) }
                }
            }
            engine = candidate
            candidate.start(wait = false)
            val resolvedPort = runBlocking {
                runCatching { candidate.engine.resolvedConnectors().firstOrNull()?.port }
                    .getOrNull()
            } ?: PREFERRED_PORT
            server = candidate
            accessKey = key
            port = resolvedPort
            host = lanHost
            startedAtNs = System.nanoTime()
            encodedFrames = 0L
            frame.clear()
            RecorderBridge.setVisionEnabled(true)
            val base = "http://$host:$port/v1/vision"
            _snapshotUrl.value = "$base/snapshot.jpg?key=$key"
            _streamUrl.value = "$base/stream.mjpeg?key=$key&fps=5"
            _statusUrl.value = "$base/status?key=$key"
            _isEnabled.value = true
            Logger.info(TAG, "Vision sharing started on $host:$resolvedPort")
            null
        } catch (t: Throwable) {
            Logger.error(TAG, "Failed to start vision sharing", t)
            runCatching { engine?.stop(500, 1000) }
            server = null
            accessKey = ""
            RecorderBridge.setVisionEnabled(false)
            t.message ?: "Failed to start AI vision sharing"
        }
    }

    fun stop() = synchronized(stateLock) {
        val current = server
        val wasEnabled = _isEnabled.value || current != null
        _isEnabled.value = false
        _snapshotUrl.value = null
        _streamUrl.value = null
        _statusUrl.value = null
        frame.clear()
        encodedFrames = 0L
        startedAtNs = 0L
        server = null
        accessKey = ""
        if (current != null) {
            runCatching { current.stop(500, 1500) }
                .onFailure { Logger.error(TAG, "Failed to stop vision server", it) }
        }
        if (wasEnabled) {
            RecorderBridge.setVisionEnabled(false)
            Logger.info(TAG, "Vision sharing stopped")
        }
    }

    /** ネイティブの描画スレッドから呼ばれる。 */
    fun onFrame(nv12: ByteArray, width: Int, height: Int, timestampNs: Long) {
        if (!_isEnabled.value) return
        if (width < 2 || height < 2) return
        if (width % 2 != 0 || height % 2 != 0) return
        if (nv12.size.toLong() != width.toLong() * height.toLong() * 3L / 2L) return
        frame.update(nv12, width, height, timestampNs)
    }

    /** 認証済みなら true。失敗時は 401 を返して false。 */
    private suspend fun RoutingContext.authorize(call: ApplicationCall): Boolean {
        val expected = accessKey
        val provided = call.request.queryParameters["key"]
            ?: call.request.headers["X-Vision-Key"]
        if (expected.isNotEmpty() && provided != null && constantTimeEquals(provided, expected)) {
            return true
        }
        call.respondText("unauthorized\n", ContentType.Text.Plain, HttpStatusCode.Unauthorized)
        return false
    }

    private suspend fun RoutingContext.serveSnapshot(call: ApplicationCall) {
        val snapshot = frame.snapshot()
        if (snapshot == null) {
            call.respondText("no frame yet\n", ContentType.Text.Plain, HttpStatusCode.ServiceUnavailable)
            return
        }
        val jpeg = encodeJpeg(snapshot)
        if (jpeg == null) {
            call.respondText("failed to encode frame\n", ContentType.Text.Plain, HttpStatusCode.InternalServerError)
            return
        }
        call.response.header("Cache-Control", "no-store")
        call.respondBytes(jpeg, ContentType.Image.JPEG)
    }

    private suspend fun RoutingContext.serveStatus(call: ApplicationCall) {
        val snapshot = frame.snapshot()
        val uptime = if (startedAtNs == 0L) 0L else (System.nanoTime() - startedAtNs) / 1_000_000_000L
        val encoded = synchronized(stateLock) { encodedFrames }
        val body = buildString {
            append('{')
            append("\"enabled\":true,")
            append("\"width\":").append(snapshot?.width ?: 0).append(',')
            append("\"height\":").append(snapshot?.height ?: 0).append(',')
            append("\"frameSequence\":").append(snapshot?.sequence ?: 0L).append(',')
            append("\"frameTimestampNs\":").append(snapshot?.timestampNs ?: 0L).append(',')
            append("\"encodedFrames\":").append(encoded).append(',')
            append("\"uptimeSeconds\":").append(uptime)
            append('}')
        }
        call.response.header("Cache-Control", "no-store")
        call.respondText(body, ContentType.Application.Json)
    }

    private suspend fun RoutingContext.serveStream(call: ApplicationCall) {
        val fps = (call.request.queryParameters["fps"]?.toIntOrNull() ?: 5)
            .coerceIn(MIN_STREAM_FPS, MAX_STREAM_FPS)
        val frameIntervalMs = (1000L / fps).coerceAtLeast(1L)
        call.response.header("Cache-Control", "no-store")
        call.response.header("X-Accel-Buffering", "no")
        call.respondBytesWriter(
            contentType = ContentType.parse("multipart/x-mixed-replace; boundary=$STREAM_BOUNDARY")
        ) {
            writeMjpegStream(frameIntervalMs)
        }
    }

    private suspend fun ByteWriteChannel.writeMjpegStream(frameIntervalMs: Long) {
        var lastSequence = -1L
        while (currentCoroutineContext().isActive && !isClosedForWrite) {
            val snapshot = frame.snapshot()
            if (snapshot != null && snapshot.sequence != lastSequence) {
                val jpeg = encodeJpeg(snapshot)
                if (jpeg != null) {
                    val header = buildString {
                        append("--").append(STREAM_BOUNDARY).append("\r\n")
                        append("Content-Type: image/jpeg\r\n")
                        append("Content-Length: ").append(jpeg.size).append("\r\n\r\n")
                    }.toByteArray(Charsets.US_ASCII)
                    try {
                        writeFully(header)
                        writeFully(jpeg)
                        writeFully("\r\n".toByteArray(Charsets.US_ASCII))
                        flush()
                    } catch (_: Throwable) {
                        // クライアント切断。ストリームを終了する。
                        return
                    }
                    lastSequence = snapshot.sequence
                }
            }
            delay(frameIntervalMs)
        }
    }

    private fun encodeJpeg(snapshot: LatestFrame.FrameSnapshot): ByteArray? {
        // ネイティブ側は NV12 (U,V の順) で書き出す。YuvImage が扱えるのは NV21 (V,U) だけなので入れ替える。
        val nv21 = nv12ToNv21(snapshot.nv12, snapshot.width, snapshot.height)
        val jpeg = try {
            val image = YuvImage(nv21, ImageFormat.NV21, snapshot.width, snapshot.height, null)
            val out = ByteArrayOutputStream()
            if (!image.compressToJpeg(Rect(0, 0, snapshot.width, snapshot.height), JPEG_QUALITY, out)) {
                return null
            }
            out.toByteArray()
        } catch (t: Throwable) {
            Logger.error(TAG, "Failed to encode vision frame", t)
            return null
        }
        synchronized(stateLock) { encodedFrames += 1 }
        return jpeg
    }

    private fun nv12ToNv21(nv12: ByteArray, width: Int, height: Int): ByteArray {
        val result = nv12.copyOf()
        val uvStart = width * height
        var i = uvStart
        val end = minOf(result.size, uvStart + width * height / 2)
        while (i + 1 < end) {
            val u = result[i]
            result[i] = result[i + 1]
            result[i + 1] = u
            i += 2
        }
        return result
    }

    private fun generateAccessKey(): String {
        val bytes = ByteArray(24)
        SecureRandom().nextBytes(bytes)
        return android.util.Base64.encodeToString(
            bytes,
            android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING
        )
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        var diff = 0
        for (i in a.indices) {
            diff = diff or (a[i].code xor b[i].code)
        }
        return diff == 0
    }

    private fun findLanAddress(): String? {
        return try {
            NetworkInterface.getNetworkInterfaces()?.toList()
                ?.asSequence()
                ?.filter { runCatching { it.isUp && !it.isLoopback && !it.isVirtual }.getOrDefault(false) }
                ?.flatMap { it.inetAddresses.toList().asSequence() }
                ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
                ?.hostAddress
        } catch (t: Throwable) {
            Logger.warning(TAG, "Failed to enumerate network interfaces", t)
            null
        }
    }
}
