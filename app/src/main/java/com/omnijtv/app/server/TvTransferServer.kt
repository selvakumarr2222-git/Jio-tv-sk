package com.omnijtv.app.server

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Tiny, zero-dependency LAN HTTP server opened ONLY while the TV's
 * "Phone Browser Transfer" modal is on screen.
 * Solves Android TV's lack of a file picker (SAF) for JSON backup import/export
 * AND lets users paste long M3U / .m3u8 / Live TV addon URLs straight from their phone!
 */
class TvTransferServer(
    private val getSettingsJson: () -> String,
    private val onImportSettingsJson: (String) -> String,
    private val onAddIptvLink: (url: String, name: String?) -> String
) {
    private var serverSocket: ServerSocket? = null
    private val running = AtomicBoolean(false)
    private val executor = Executors.newCachedThreadPool()

    var port: Int = 8765
        private set

    fun start(): String? {
        if (running.get()) return buildDisplayUrl()
        val ss = runCatching { ServerSocket(8765) }
            .recoverCatching { ServerSocket(0) }
            .getOrNull() ?: return null
        serverSocket = ss
        port = ss.localPort
        running.set(true)
        executor.execute {
            while (running.get()) {
                val client = runCatching { ss.accept() }.getOrNull() ?: break
                executor.execute { handleClient(client) }
            }
        }
        return buildDisplayUrl()
    }

    fun stop() {
        running.set(false)
        runCatching { serverSocket?.close() }
        serverSocket = null
        executor.shutdownNow()
    }

    fun buildDisplayUrl(): String {
        val ip = findLanIpAddress() ?: "127.0.0.1"
        return "http://$ip:$port"
    }

    private fun handleClient(socket: Socket) {
        socket.use { sock ->
            sock.soTimeout = 10_000
            val input = BufferedInputStream(sock.getInputStream())
            val out = sock.getOutputStream()

            val headerBytes = ByteArrayOutputStream()
            var prev3 = 0
            var prev2 = 0
            var prev1 = 0
            var b: Int
            while (headerBytes.size() < 64 * 1024) {
                b = input.read()
                if (b == -1) return
                headerBytes.write(b)
                if (prev3 == '\r'.code && prev2 == '\n'.code && prev1 == '\r'.code && b == '\n'.code) break
                prev3 = prev2; prev2 = prev1; prev1 = b
            }

            val headerText = headerBytes.toString("UTF-8")
            val lines = headerText.split("\r\n").filter { it.isNotEmpty() }
            if (lines.isEmpty()) return
            val requestParts = lines.first().split(' ')
            if (requestParts.size < 2) return
            val method = requestParts[0].uppercase()
            val path = requestParts[1].substringBefore('?')

            val contentLength = lines.drop(1)
                .firstOrNull { it.startsWith("Content-Length:", ignoreCase = true) }
                ?.substringAfter(':')
                ?.trim()
                ?.toIntOrNull() ?: 0

            val maxBody = 2 * 1024 * 1024 // 2 MB cap
            val bodyBytes = if (contentLength in 1..maxBody) {
                val buf = ByteArray(contentLength)
                var readTotal = 0
                while (readTotal < contentLength) {
                    val n = input.read(buf, readTotal, contentLength - readTotal)
                    if (n <= 0) break
                    readTotal += n
                }
                buf.copyOf(readTotal)
            } else {
                ByteArray(0)
            }
            val bodyText = String(bodyBytes, Charsets.UTF_8)

            when {
                method == "GET" && path == "/" -> {
                    sendResponse(out, "200 OK", "text/html; charset=utf-8", webPageHtml())
                }
                method == "GET" && path == "/export" -> {
                    val json = getSettingsJson()
                    sendResponse(
                        out,
                        "200 OK",
                        "application/json; charset=utf-8",
                        json,
                        extraHeaders = mapOf("Content-Disposition" to "attachment; filename=\"omni_jtv_settings.json\"")
                    )
                }
                method == "POST" && path == "/import" -> {
                    val json = bodyText.trim()
                    val msg = onImportSettingsJson(json)
                    sendResponse(out, "200 OK", "text/plain; charset=utf-8", msg)
                }
                method == "POST" && path == "/add-link" -> {
                    val form = parseFormUrlEncoded(bodyText)
                    val url = form["url"].orEmpty().trim()
                    val name = form["name"]?.trim()?.ifBlank { null }
                    val msg = if (url.isBlank()) {
                        "Please enter a link URL."
                    } else {
                        onAddIptvLink(url, name)
                    }
                    sendResponse(out, "200 OK", "text/plain; charset=utf-8", msg)
                }
                else -> sendResponse(out, "404 Not Found", "text/plain; charset=utf-8", "Not found")
            }
        }
    }

    private fun parseFormUrlEncoded(body: String): Map<String, String> =
        body.split('&').mapNotNull { pair ->
            val eq = pair.indexOf('=')
            if (eq <= 0) null
            else {
                val k = runCatching { URLDecoder.decode(pair.substring(0, eq), "UTF-8") }.getOrDefault(pair.substring(0, eq))
                val v = runCatching { URLDecoder.decode(pair.substring(eq + 1), "UTF-8") }.getOrDefault(pair.substring(eq + 1))
                k to v
            }
        }.toMap()

    private fun sendResponse(
        out: java.io.OutputStream,
        status: String,
        contentType: String,
        body: String,
        extraHeaders: Map<String, String> = emptyMap()
    ) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val sb = StringBuilder()
        sb.append("HTTP/1.1 ").append(status).append("\r\n")
        sb.append("Content-Type: ").append(contentType).append("\r\n")
        sb.append("Content-Length: ").append(bytes.size).append("\r\n")
        sb.append("Connection: close\r\n")
        extraHeaders.forEach { (k, v) -> sb.append(k).append(": ").append(v).append("\r\n") }
        sb.append("\r\n")
        out.write(sb.toString().toByteArray(Charsets.UTF_8))
        out.write(bytes)
        out.flush()
    }

    private fun webPageHtml(): String = """
        <!doctype html>
        <html lang="en">
        <head>
        <meta charset="utf-8" />
        <meta name="viewport" content="width=device-width,initial-scale=1" />
        <title>Omni JTV TV Transfer</title>
        <style>
          body{margin:0;padding:18px;font-family:-apple-system,Segoe UI,Roboto,sans-serif;background:#090B10;color:#F8FAFC}
          h1{color:#FFB800;font-size:22px;margin:0 0 6px}
          .sub{color:#8E9AAF;font-size:13px;margin-bottom:18px}
          .card{background:#121620;border:1px solid #2A3142;border-radius:16px;padding:16px;margin-bottom:14px}
          h2{font-size:16px;margin:0 0 10px;color:#FFD166}
          input,textarea{width:100%;box-sizing:border-box;background:#090B10;color:#F8FAFC;border:1px solid #2A3142;border-radius:10px;padding:10px;font-size:14px;margin-bottom:10px}
          button,a.btn{display:inline-block;background:#FFB800;color:#0B0D12;border:none;border-radius:999px;padding:10px 18px;font-weight:800;font-size:14px;text-decoration:none;cursor:pointer}
          .msg{margin-top:8px;font-size:13px;color:#FFD166;white-space:pre-wrap}
        </style>
        </head>
        <body>
          <h1>Omni JTV — TV Transfer</h1>
          <div class="sub">No file picker needed. Connected directly to your Android TV over Wi-Fi.</div>

          <div class="card">
            <h2>1. Import Settings JSON to TV</h2>
            <input type="file" id="jsonFile" accept=".json,application/json,text/plain" />
            <textarea id="jsonText" rows="5" placeholder="Or paste settings JSON here..."></textarea>
            <button onclick="sendJson()">Import to TV</button>
            <div class="msg" id="importMsg"></div>
          </div>

          <div class="card">
            <h2>2. Download Settings JSON from TV</h2>
            <a class="btn" href="/export">Download omni_jtv_settings.json</a>
          </div>

          <div class="card">
            <h2>3. Send M3U / .m3u8 / Live TV Addon Link</h2>
            <input type="url" id="linkUrl" placeholder="https://.../playlist.m3u or .m3u8 or manifest.json" />
            <input type="text" id="linkName" placeholder="Optional channel name (for single .m3u8 stream)" />
            <button onclick="sendLink()">Send &amp; Sync on TV</button>
            <div class="msg" id="linkMsg"></div>
          </div>

          <script>
            document.getElementById('jsonFile').addEventListener('change', async (e) => {
              const f = e.target.files[0];
              if (f) document.getElementById('jsonText').value = await f.text();
            });
            async function sendJson() {
              const txt = document.getElementById('jsonText').value.trim();
              if (!txt) { document.getElementById('importMsg').textContent = 'Select a JSON file or paste JSON first.'; return; }
              const r = await fetch('/import', { method: 'POST', headers: {'Content-Type':'application/json'}, body: txt });
              document.getElementById('importMsg').textContent = await r.text();
            }
            async function sendLink() {
              const url = document.getElementById('linkUrl').value.trim();
              const name = document.getElementById('linkName').value.trim();
              if (!url) { document.getElementById('linkMsg').textContent = 'Enter a link first.'; return; }
              const body = 'url=' + encodeURIComponent(url) + '&name=' + encodeURIComponent(name);
              const r = await fetch('/add-link', { method: 'POST', headers: {'Content-Type':'application/x-www-form-urlencoded'}, body });
              document.getElementById('linkMsg').textContent = await r.text();
            }
          </script>
        </body>
        </html>
    """.trimIndent()

    companion object {
        fun findLanIpAddress(): String? = runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            for (nif in interfaces) {
                if (!nif.isUp || nif.isLoopback) continue
                for (addr in nif.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                        return addr.hostAddress
                    }
                }
            }
            null
        }.getOrNull()
    }
}
