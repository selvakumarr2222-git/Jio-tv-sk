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
    private val onAddIptvLink: (url: String, name: String?) -> String,
    private val getLogsText: () -> String = { "No logs captured yet." }
) {
    private var serverSocket: ServerSocket? = null
    private val running = AtomicBoolean(false)
    private val executor = Executors.newCachedThreadPool()

    var port: Int = 8765
        private set

    fun start(): String? {
        if (running.get()) return buildDisplayUrl()
        val ss = runCatching {
            ServerSocket().apply {
                reuseAddress = true
                bind(java.net.InetSocketAddress(8765))
            }
        }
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
            sock.soTimeout = 20_000
            sock.tcpNoDelay = true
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

            val headers = mutableMapOf<String, String>()
            for (line in lines.drop(1)) {
                val colon = line.indexOf(':')
                if (colon > 0) {
                    headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
                }
            }

            // Support browsers / curl that send Expect: 100-continue before POST body
            if (headers["expect"]?.equals("100-continue", ignoreCase = true) == true) {
                out.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray(Charsets.US_ASCII))
                out.flush()
            }

            if (method == "OPTIONS") {
                sendResponse(out, "204 No Content", "text/plain; charset=utf-8", "")
                return
            }

            val maxBody = 4 * 1024 * 1024 // 4 MB cap
            val transferEncoding = headers["transfer-encoding"].orEmpty().lowercase()
            val contentLength = headers["content-length"]?.toIntOrNull() ?: 0
            val contentType = headers["content-type"].orEmpty()

            val bodyBytes = when {
                transferEncoding.contains("chunked") -> readChunkedBody(input, maxBody)
                contentLength in 1..maxBody -> readFixedBody(input, contentLength)
                else -> ByteArray(0)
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
                method == "GET" && path == "/logs" -> {
                    val logs = getLogsText()
                    sendResponse(
                        out,
                        "200 OK",
                        "text/plain; charset=utf-8",
                        logs,
                        extraHeaders = mapOf("Content-Disposition" to "attachment; filename=\"omni_jtv_logs.txt\"")
                    )
                }
                method == "POST" && path == "/import" -> {
                    val extracted = if (contentType.contains("multipart/form-data", ignoreCase = true)) {
                        extractMultipartPayload(bodyBytes, contentType) ?: bodyText
                    } else {
                        bodyText
                    }
                    val json = extracted.replace("\uFEFF", "").trim()
                    if (json.isEmpty()) {
                        sendResponse(out, "400 Bad Request", "text/plain; charset=utf-8", "No JSON received. Select a .json file or paste JSON first.")
                    } else {
                        val msg = onImportSettingsJson(json)
                        val isError = msg.startsWith("Invalid", ignoreCase = true) ||
                            msg.startsWith("Could not", ignoreCase = true) ||
                            msg.startsWith("Error", ignoreCase = true)
                        sendResponse(
                            out,
                            if (isError) "400 Bad Request" else "200 OK",
                            "text/plain; charset=utf-8",
                            msg
                        )
                    }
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

    private fun readFixedBody(input: BufferedInputStream, length: Int): ByteArray {
        val buf = ByteArray(length)
        var readTotal = 0
        while (readTotal < length) {
            val n = input.read(buf, readTotal, length - readTotal)
            if (n <= 0) break
            readTotal += n
        }
        return buf.copyOf(readTotal)
    }

    private fun readChunkedBody(input: BufferedInputStream, maxBody: Int): ByteArray {
        val out = ByteArrayOutputStream()
        while (out.size() < maxBody) {
            val sizeLine = readLineAscii(input) ?: break
            val chunkSize = sizeLine.substringBefore(';').trim().toIntOrNull(16) ?: break
            if (chunkSize == 0) break
            val toRead = minOf(chunkSize, maxBody - out.size())
            var read = 0
            val tmp = ByteArray(minOf(toRead, 8192))
            while (read < toRead) {
                val n = input.read(tmp, 0, minOf(tmp.size, toRead - read))
                if (n <= 0) break
                out.write(tmp, 0, n)
                read += n
            }
            // Consume trailing CRLF after chunk data
            readLineAscii(input)
        }
        return out.toByteArray()
    }

    private fun readLineAscii(input: BufferedInputStream): String? {
        val line = ByteArrayOutputStream()
        var prev = -1
        while (line.size() < 4096) {
            val b = input.read()
            if (b == -1) return if (line.size() == 0) null else line.toString("US-ASCII")
            if (b == '\n'.code) {
                val s = line.toString("US-ASCII")
                return if (prev == '\r'.code) s.dropLast(1) else s
            }
            line.write(b)
            prev = b
        }
        return line.toString("US-ASCII")
    }

    internal fun extractMultipartPayload(bodyBytes: ByteArray, contentType: String): String? {
        val boundaryMatch = Regex("""boundary="?([^";\s]+)"?""", RegexOption.IGNORE_CASE).find(contentType)
            ?: return null
        val boundary = "--" + boundaryMatch.groupValues[1]
        val text = String(bodyBytes, Charsets.UTF_8)
        val parts = text.split(boundary)
        for (part in parts) {
            val headerEnd = part.indexOf("\r\n\r\n")
            if (headerEnd < 0) continue
            val partHeaders = part.substring(0, headerEnd)
            if (partHeaders.contains("name=\"file\"", ignoreCase = true) ||
                partHeaders.contains("filename=", ignoreCase = true) ||
                partHeaders.contains("application/json", ignoreCase = true)
            ) {
                val payload = part.substring(headerEnd + 4)
                    .removeSuffix("\r\n")
                    .removeSuffix("--")
                    .replace("\uFEFF", "")
                    .trim()
                if (payload.isNotEmpty()) return payload
            }
        }
        return null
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
        sb.append("Cache-Control: no-store, no-cache, must-revalidate\r\n")
        sb.append("Access-Control-Allow-Origin: *\r\n")
        sb.append("Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n")
        sb.append("Access-Control-Allow-Headers: Content-Type\r\n")
        sb.append("Connection: close\r\n")
        extraHeaders.forEach { (k, v) -> sb.append(k).append(": ").append(v).append("\r\n") }
        sb.append("\r\n")
        out.write(sb.toString().toByteArray(Charsets.UTF_8))
        if (bytes.isNotEmpty()) out.write(bytes)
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
          button:disabled{opacity:0.55;cursor:not-allowed}
          .msg{margin-top:8px;font-size:13px;color:#FFD166;white-space:pre-wrap}
          .err{color:#FF6B6B}
          .ok{color:#5EEAD4}
          .hint{font-size:12px;color:#8E9AAF;margin-bottom:8px}
        </style>
        </head>
        <body>
          <h1>Omni JTV — TV Transfer</h1>
          <div class="sub">Connected directly to your Android TV over Wi-Fi. No TV file picker needed.</div>

          <div class="card">
            <h2>1. Import Settings JSON to TV</h2>
            <div class="hint">Includes all IPTV, .m3u8, and Live TV addon URLs. They auto-sync on TV after import.</div>
            <input type="file" id="jsonFile" accept=".json,application/json,text/plain,*/*" />
            <div class="hint" id="fileInfo"></div>
            <textarea id="jsonText" rows="5" placeholder="Or paste settings JSON here..."></textarea>
            <button id="importBtn" onclick="sendJson()">Import to TV</button>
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
            <button id="linkBtn" onclick="sendLink()">Send &amp; Sync on TV</button>
            <div class="msg" id="linkMsg"></div>
          </div>

          <div class="card">
            <h2>4. Download Playback &amp; Error Logs</h2>
            <div class="hint">Tokens and passwords are automatically redacted for safe sharing.</div>
            <a class="btn" href="/logs">Download omni_jtv_logs.txt</a>
          </div>

          <script>
            function setStatus(id, text, cls) {
              const el = document.getElementById(id);
              el.className = 'msg' + (cls ? ' ' + cls : '');
              el.textContent = text;
            }
            function readFileText(file) {
              return new Promise((resolve, reject) => {
                try {
                  const reader = new FileReader();
                  reader.onload = () => resolve(String(reader.result || '').replace(/^\uFEFF/, ''));
                  reader.onerror = () => reject(reader.error || new Error('Could not read file'));
                  reader.readAsText(file, 'UTF-8');
                } catch (err) {
                  if (file && file.text) {
                    file.text().then(t => resolve(t.replace(/^\uFEFF/, '')), reject);
                  } else {
                    reject(err);
                  }
                }
              });
            }
            async function postWithSingleRetry(url, options) {
              try {
                return await fetch(url, options);
              } catch (firstErr) {
                await new Promise(res => setTimeout(res, 250));
                return await fetch(url, options);
              }
            }
            document.getElementById('jsonFile').addEventListener('change', async (e) => {
              const f = e.target.files && e.target.files[0];
              const info = document.getElementById('fileInfo');
              if (!f) { info.textContent = ''; return; }
              info.textContent = 'Reading ' + f.name + '...';
              try {
                const txt = (await readFileText(f)).trim();
                document.getElementById('jsonText').value = txt;
                info.textContent = 'Ready: ' + f.name + ' (' + Math.max(1, Math.round(f.size / 1024)) + ' KB)';
                setStatus('importMsg', '', '');
              } catch (err) {
                info.textContent = 'Browser could not preview file; tap Import to TV to upload directly.';
              }
            });
            async function sendJson() {
              const btn = document.getElementById('importBtn');
              const fileInput = document.getElementById('jsonFile');
              const selectedFile = fileInput.files && fileInput.files[0];
              let txt = document.getElementById('jsonText').value.replace(/^\uFEFF/, '').trim();
              if (!txt && selectedFile) {
                try {
                  txt = (await readFileText(selectedFile)).trim();
                  document.getElementById('jsonText').value = txt;
                } catch (err) {
                  // Fallback to direct multipart upload below
                }
              }
              if (!txt && !selectedFile) {
                setStatus('importMsg', 'Select a JSON file or paste JSON first.', 'err');
                return;
              }
              btn.disabled = true;
              setStatus('importMsg', 'Uploading settings to TV...', '');
              try {
                let r;
                if (txt) {
                  r = await postWithSingleRetry('/import', {
                    method: 'POST',
                    headers: {'Content-Type': 'application/json; charset=utf-8'},
                    cache: 'no-store',
                    body: txt
                  });
                } else {
                  const fd = new FormData();
                  fd.append('file', selectedFile, selectedFile.name || 'settings.json');
                  r = await postWithSingleRetry('/import', {
                    method: 'POST',
                    cache: 'no-store',
                    body: fd
                  });
                }
                const msg = await r.text();
                setStatus('importMsg', msg, r.ok ? 'ok' : 'err');
              } catch (err) {
                setStatus('importMsg', 'Connection failed: ' + (err && err.message ? err.message : 'check Wi-Fi and try again'), 'err');
              } finally {
                btn.disabled = false;
              }
            }
            async function sendLink() {
              const btn = document.getElementById('linkBtn');
              const url = document.getElementById('linkUrl').value.trim();
              const name = document.getElementById('linkName').value.trim();
              if (!url) { setStatus('linkMsg', 'Enter a link first.', 'err'); return; }
              btn.disabled = true;
              setStatus('linkMsg', 'Sending link to TV...', '');
              try {
                const body = 'url=' + encodeURIComponent(url) + '&name=' + encodeURIComponent(name);
                const r = await postWithSingleRetry('/add-link', {
                  method: 'POST',
                  headers: {'Content-Type': 'application/x-www-form-urlencoded; charset=utf-8'},
                  cache: 'no-store',
                  body
                });
                const msg = await r.text();
                setStatus('linkMsg', msg, r.ok ? 'ok' : 'err');
              } catch (err) {
                setStatus('linkMsg', 'Connection failed: ' + (err && err.message ? err.message : 'check Wi-Fi'), 'err');
              } finally {
                btn.disabled = false;
              }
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
