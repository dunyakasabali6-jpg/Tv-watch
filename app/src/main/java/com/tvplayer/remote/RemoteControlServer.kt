package com.tvplayer.remote

import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.tvplayer.model.VideoShaderPreset
import com.tvplayer.player.PlayerController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

class RemoteControlServer(
    private val controller: PlayerController,
    private val onPlayUrl: (String) -> Unit,
    private val onReResolve: () -> Unit,
    private val currentTitle: () -> String
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val token = ByteArray(32).also(SecureRandom()::nextBytes).let {
        Base64.getUrlEncoder().withoutPadding().encodeToString(it)
    }
    private val workers = ThreadPoolExecutor(
        2, 4, 30, TimeUnit.SECONDS, ArrayBlockingQueue(16)
    )
    private val _serverUrl = MutableStateFlow<String?>(null)
    val serverUrl: StateFlow<String?> = _serverUrl.asStateFlow()

    @Volatile
    private var running = false
    @Volatile
    private var serverSocket: ServerSocket? = null

    fun start() {
        if (running) return
        running = true
        Thread(::serve, "tv-remote-server").apply { isDaemon = true }.start()
    }

    fun stop() {
        running = false
        runCatching { serverSocket?.close() }
        serverSocket = null
        _serverUrl.value = null
        workers.shutdownNow()
    }

    private fun serve() {
        val socket = try {
            ServerSocket(PREFERRED_PORT, 16, InetAddress.getByName("0.0.0.0"))
        } catch (preferredError: java.io.IOException) {
            Log.w(TAG, "Preferred web remote port is unavailable; using an ephemeral port", preferredError)
            runCatching { ServerSocket(0, 16, InetAddress.getByName("0.0.0.0")) }
                .onFailure { Log.e(TAG, "Unable to start the web remote server", it) }
                .getOrNull()
        }
        if (socket == null) {
            running = false
            return
        }
        serverSocket = socket
        if (!running) {
            runCatching { socket.close() }
            return
        }
        val ip = findLanIpv4Address()
        if (ip != null) {
            _serverUrl.value = "http://$ip:${socket.localPort}/?token=$token"
        } else {
            Log.w(TAG, "Web remote started, but no private IPv4 address is available")
        }

        while (running && !socket.isClosed) {
            val client = try {
                socket.accept()
            } catch (_: java.io.IOException) {
                break
            }
            try {
                workers.execute { handleClient(client, ip?.let { "$it:${socket.localPort}" }) }
            } catch (_: RejectedExecutionException) {
                runCatching { client.close() }
            }
        }
        running = false
    }

    private fun handleClient(socket: Socket, expectedHost: String?) {
        socket.use { client ->
            client.soTimeout = CLIENT_TIMEOUT_MS
            val input = BufferedInputStream(client.getInputStream())
            val output = client.getOutputStream()
            val headerBytes = readHeaders(input) ?: return
            val lines = String(headerBytes, StandardCharsets.ISO_8859_1).split("\r\n")
            val requestLine = lines.firstOrNull()?.split(' ') ?: return
            if (requestLine.size < 2) return

            val headers = lines.drop(1).mapNotNull { line ->
                val colon = line.indexOf(':')
                if (colon <= 0) null else line.substring(0, colon).trim().lowercase() to line.substring(colon + 1).trim()
            }.toMap()
            if (expectedHost == null || headers["host"] != expectedHost) {
                respond(output, 403, "text/plain; charset=utf-8", "Forbidden")
                return
            }

            val method = requestLine[0].uppercase()
            val target = Uri.parse(requestLine[1])
            val path = target.path ?: "/"
            val rootToken = target.getQueryParameter("token")
            val authorized = if (method == "GET" && path == "/") {
                secureEquals(rootToken, token)
            } else {
                val authorization = headers["authorization"].orEmpty()
                secureEquals(authorization.removePrefix("Bearer "), token)
            }
            if (!authorized) {
                respond(output, 401, "application/json; charset=utf-8", """{"ok":false,"error":"Unauthorized"}""")
                return
            }

            val contentLength = headers["content-length"]?.toIntOrNull() ?: 0
            if (contentLength !in 0..MAX_BODY_BYTES) {
                respond(output, 413, "application/json; charset=utf-8", """{"ok":false,"error":"Payload too large"}""")
                return
            }
            val body = if (contentLength > 0) readBody(input, contentLength) ?: run {
                respond(output, 400, "application/json; charset=utf-8", """{"ok":false,"error":"Invalid request body"}""")
                return
            } else ""

            when {
                method == "GET" && path == "/" ->
                    respond(output, 200, "text/html; charset=utf-8", REMOTE_HTML)
                method == "GET" && path == "/api/state" ->
                    respond(output, 200, "application/json; charset=utf-8", buildStateJson())
                method == "POST" && path == "/api/play" -> {
                    val url = parseJson(body)?.optString("url")?.trim().orEmpty()
                    val uri = runCatching { java.net.URI(url) }.getOrNull()
                    if (url.length > MAX_URL_LENGTH || uri == null ||
                        uri.scheme !in setOf("http", "https") || uri.host.isNullOrBlank() || uri.rawUserInfo != null
                    ) {
                        respond(output, 400, "application/json; charset=utf-8", """{"ok":false,"error":"Invalid URL"}""")
                    } else {
                        mainHandler.post { onPlayUrl(url) }
                        respond(output, 200, "application/json; charset=utf-8", """{"ok":true}""")
                    }
                }
                method == "POST" && path == "/api/cmd" -> {
                    val action = parseJson(body)?.optString("action").orEmpty()
                    if (!executeCommand(action)) {
                        respond(output, 400, "application/json; charset=utf-8", """{"ok":false,"error":"Unknown action"}""")
                    } else {
                        respond(output, 200, "application/json; charset=utf-8", """{"ok":true}""")
                    }
                }
                else -> respond(output, 404, "text/plain; charset=utf-8", "Not Found")
            }
        }
    }

    private fun executeCommand(action: String): Boolean {
        val valid = action in COMMANDS
        if (!valid) return false
        mainHandler.post {
            val settings = controller.currentSettings()
            when (action) {
                "toggle" -> controller.togglePlayPause()
                "seek_back_10" -> controller.seekBy(-10_000L)
                "seek_fwd_10" -> controller.seekBy(10_000L)
                "seek_back_30" -> controller.seekBy(-30_000L)
                "seek_fwd_30" -> controller.seekBy(30_000L)
                "toggle_night" -> controller.setNightAudioMode(!settings.nightAudioMode)
                "toggle_ambient" -> controller.setAmbientGlowEnabled(!settings.ambientGlowEnabled)
                "toggle_afr" -> controller.setAfrEnabled(!settings.afrEnabled)
                "toggle_stats" -> controller.setShowStats(!settings.showStats)
                "cycle_shader" -> {
                    val presets = VideoShaderPreset.entries
                    controller.cycleShaderPreset(presets[(settings.shaderPreset.ordinal + 1) % presets.size])
                }
                "re_resolve" -> onReResolve()
            }
        }
        return true
    }

    private fun buildStateJson(): String {
        val snapshot = controller.uiSnapshot.value
        val settings = controller.currentSettings()
        val stats = controller.stats.value
        return JSONObject()
            .put("title", currentTitle())
            .put("playing", snapshot.isPlaying)
            .put("buffering", snapshot.isBuffering)
            .put("night", settings.nightAudioMode)
            .put("ambient", settings.ambientGlowEnabled)
            .put("afr", settings.afrEnabled)
            .put("stats", settings.showStats)
            .put("shader", settings.shaderPreset.label)
            .put("cdn", stats.activeCdnHost)
            .put("prewarm", stats.prewarmedHostsCount)
            .put("res", "${stats.width}x${stats.height}")
            .put("fps", "%.2f".format(java.util.Locale.US, stats.fps))
            .toString()
    }

    private fun readHeaders(input: BufferedInputStream): ByteArray? {
        val output = ByteArrayOutputStream()
        var state = 0
        while (output.size() < MAX_HEADER_BYTES) {
            val byte = input.read()
            if (byte == -1) return null
            output.write(byte)
            state = when {
                (state == 0 || state == 2) && byte == '\r'.code -> state + 1
                state == 1 && byte == '\n'.code -> 2
                state == 3 && byte == '\n'.code -> return output.toByteArray()
                else -> 0
            }
        }
        return null
    }

    private fun readBody(input: BufferedInputStream, length: Int): String? {
        val bytes = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = input.read(bytes, offset, length - offset)
            if (read < 0) return null
            offset += read
        }
        return String(bytes, StandardCharsets.UTF_8)
    }

    private fun parseJson(body: String): JSONObject? = runCatching { JSONObject(body) }.getOrNull()

    private fun secureEquals(supplied: String?, expected: String): Boolean =
        supplied != null && MessageDigest.isEqual(
            supplied.toByteArray(StandardCharsets.UTF_8),
            expected.toByteArray(StandardCharsets.UTF_8)
        )

    private fun respond(output: OutputStream, status: Int, contentType: String, body: String) {
        val bodyBytes = body.toByteArray(StandardCharsets.UTF_8)
        val reason = when (status) {
            200 -> "OK"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            403 -> "Forbidden"
            404 -> "Not Found"
            413 -> "Payload Too Large"
            else -> "Internal Server Error"
        }
        val header = (
            "HTTP/1.1 $status $reason\r\n" +
                "Content-Type: $contentType\r\n" +
                "Content-Length: ${bodyBytes.size}\r\n" +
                "Cache-Control: no-store\r\n" +
                "X-Content-Type-Options: nosniff\r\n" +
                "Connection: close\r\n\r\n"
            ).toByteArray(StandardCharsets.US_ASCII)
        output.write(header)
        output.write(bodyBytes)
        output.flush()
    }

    private fun findLanIpv4Address(): String? {
        val addresses = runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { it.isUp && !it.isLoopback && !it.isVirtual }
                .flatMap { it.inetAddresses.toList() }
                .filterIsInstance<Inet4Address>()
                .filter { it.isSiteLocalAddress && !it.isLinkLocalAddress }
                .mapNotNull { it.hostAddress }
        }.getOrDefault(emptyList())
        return addresses.firstOrNull { it.startsWith("192.168.") }
            ?: addresses.firstOrNull { it.startsWith("10.") }
            ?: addresses.firstOrNull { ip ->
                val second = ip.split('.').getOrNull(1)?.toIntOrNull()
                ip.startsWith("172.") && second != null && second in 16..31
            }
    }

    private companion object {
        const val TAG = "TvRemoteServer"
        const val PREFERRED_PORT = 8765
        const val CLIENT_TIMEOUT_MS = 5_000
        const val MAX_HEADER_BYTES = 16_384
        const val MAX_BODY_BYTES = 8_192
        const val MAX_URL_LENGTH = 2_048
        val COMMANDS = setOf(
            "toggle", "seek_back_10", "seek_fwd_10", "seek_back_30", "seek_fwd_30",
            "toggle_night", "toggle_ambient", "toggle_afr", "toggle_stats", "cycle_shader", "re_resolve"
        )
        val REMOTE_HTML = """
<!doctype html>
<html lang="tr"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1">
<title>TV Web Kumanda</title>
<style>
body{margin:0;background:#0b0e14;color:#f1f5f9;font-family:system-ui,sans-serif;padding:18px}
.card{background:#141923;border:1px solid #263144;border-radius:14px;padding:16px;margin-bottom:14px}
h2{margin:0 0 8px;font-size:17px;color:#38bdf8}
input{width:100%;box-sizing:border-box;padding:12px;border-radius:10px;border:1px solid #334155;background:#0f141d;color:#fff;font-size:14px}
button{background:#1e293b;color:#f8fafc;border:1px solid #334155;border-radius:10px;padding:12px 8px;font-size:14px;font-weight:600}
button.primary{background:#38bdf8;color:#06131f;border:0;width:100%;margin-top:10px}
.row{display:grid;grid-template-columns:repeat(5,1fr);gap:8px;margin-top:10px}
.toggles{display:grid;grid-template-columns:1fr 1fr;gap:8px;margin-top:10px}
.meta{font-size:12px;color:#94a3b8;font-family:monospace;margin-top:6px;overflow-wrap:anywhere}
</style></head>
<body>
<div class="card"><h2>Telefondan TV'ye link gönder</h2><input id="u" type="url" maxlength="2048" placeholder="https://...">
<button class="primary" onclick="sendPlay()">TV'de çözümle ve oynat</button></div>
<div class="card"><h2 id="title">TV durumu bekleniyor...</h2><div id="meta" class="meta">-</div>
<div class="row"><button onclick="cmd('seek_back_30')">-30s</button><button onclick="cmd('seek_back_10')">-10s</button>
<button onclick="cmd('toggle')">⏯</button><button onclick="cmd('seek_fwd_10')">+10s</button><button onclick="cmd('seek_fwd_30')">+30s</button></div>
<div class="toggles"><button onclick="cmd('toggle_night')">Gece sesi</button><button onclick="cmd('toggle_ambient')">Ambiyans</button>
<button onclick="cmd('cycle_shader')">Shader</button><button onclick="cmd('toggle_afr')">AFR</button>
<button onclick="cmd('toggle_stats')">Stats</button><button onclick="cmd('re_resolve')">Yeniden çözümle</button></div></div>
<script>
const token=new URLSearchParams(location.search).get('token')||'';
history.replaceState(null,'',location.pathname);
const headers={'Authorization':'Bearer '+token,'Content-Type':'application/json'};
async function sendPlay(){const url=document.getElementById('u').value.trim();if(url)await fetch('/api/play',{method:'POST',headers,body:JSON.stringify({url})});}
async function cmd(action){await fetch('/api/cmd',{method:'POST',headers,body:JSON.stringify({action})});setTimeout(refresh,180);}
async function refresh(){try{const r=await fetch('/api/state',{headers:{'Authorization':'Bearer '+token},cache:'no-store'});if(!r.ok)return;const s=await r.json();
document.getElementById('title').textContent=s.title||'Hazır';
document.getElementById('meta').textContent=s.res+' @ '+s.fps+'fps • CDN: '+s.cdn+' • Isıtılan: '+s.prewarm+' • Shader: '+s.shader;
}catch(e){}}
setInterval(refresh,2000);refresh();
</script></body></html>
        """.trimIndent()
    }
}
