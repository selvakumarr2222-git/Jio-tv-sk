package com.omnijtv.app.server

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.omnijtv.app.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL

sealed class EmbeddedServerState {
    data object Stopped : EmbeddedServerState()
    data object Starting : EmbeddedServerState()
    data class Running(val url: String = EmbeddedJioTvGoService.LOCAL_SERVER_URL) : EmbeddedServerState()
    data class Error(val message: String) : EmbeddedServerState()
}

/**
 * Runs the bundled official `libjiotv_go.so` binary directly inside Omni JTV as a
 * foreground service — matching JioTV-Go/jiotv_go_app's plug-and-play architecture
 * while keeping targetSdk 35 via `jniLibs` extraction (`nativeLibraryDir`).
 *
 * Requires NO Termux, NO PC, and NO external server.
 */
class EmbeddedJioTvGoService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverProcess: Process? = null
    private var monitorJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopEmbeddedProcess()
                _state.value = EmbeddedServerState.Stopped
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
        }

        val notification = buildNotification("Starting built-in JioTV Go server...")
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)

        if (serverProcess?.isAlive == true && _state.value is EmbeddedServerState.Running) {
            return START_STICKY
        }

        startEmbeddedProcess()
        return START_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(TAG, "Foreground service timeout reached (fgsType=$fgsType); stopping cleanly")
        stopEmbeddedProcess()
        _state.value = EmbeddedServerState.Stopped
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopEmbeddedProcess()
        serviceScope.cancel()
        if (_state.value !is EmbeddedServerState.Error) {
            _state.value = EmbeddedServerState.Stopped
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startEmbeddedProcess() {
        stopEmbeddedProcess()
        _state.value = EmbeddedServerState.Starting
        _logTail.value = ""

        monitorJob = serviceScope.launch {
            try {
                val binaryFile = resolveBinaryFile()
                if (binaryFile == null || !binaryFile.exists()) {
                    _state.value = EmbeddedServerState.Error(
                        "Built-in JioTV Go binary not found for this device ABI (${Build.SUPPORTED_ABIS.joinToString()})."
                    )
                    return@launch
                }

                val configFile = ensureConfigFile()
                val workDir = configFile.parentFile ?: filesDir

                // Check if port 5001 is already serving (e.g., restarted activity or existing instance)
                if (isPortResponding(LOCAL_SERVER_URL, allowHttpFallback = true)) {
                    _state.value = EmbeddedServerState.Running(LOCAL_SERVER_URL)
                    updateNotification("Running on $LOCAL_SERVER_URL")
                    return@launch
                }

                val pb = ProcessBuilder(
                    binaryFile.absolutePath,
                    "--config", configFile.absolutePath,
                    "run",
                    "--port", SERVER_PORT.toString()
                ).apply {
                    directory(workDir)
                    redirectErrorStream(true)
                    environment()["HOME"] = filesDir.absolutePath
                    environment()["JIOTV_PATH_PREFIX"] = filesDir.absolutePath
                    environment()["JIOTV_EPG"] = "true"
                    environment()["JIOTV_DRM"] = "true"
                    environment()["JIOTV_LOG_TO_STDOUT"] = "true"
                }

                Log.i(TAG, "Starting built-in JioTV Go: ${binaryFile.absolutePath} --config ${configFile.absolutePath} run --port $SERVER_PORT")
                val proc = pb.start()
                serverProcess = proc

                // Read combined stdout/stderr so pipe never blocks and throttle UI log emissions
                launch(Dispatchers.IO) {
                    val buffer = ArrayDeque<String>()
                    var lastEmitMs = 0L
                    try {
                        proc.inputStream.bufferedReader().useLines { lines ->
                            lines.forEach { line ->
                                Log.d(TAG, line)
                                if (buffer.size >= 25) buffer.removeFirst()
                                buffer.addLast(line)
                                val now = System.currentTimeMillis()
                                val isImportant = line.contains("err", ignoreCase = true) ||
                                    line.contains("fail", ignoreCase = true) ||
                                    line.contains("listening on", ignoreCase = true)
                                if (isImportant || now - lastEmitMs >= 1_000L) {
                                    lastEmitMs = now
                                    _logTail.value = buffer.joinToString("\n")
                                }
                                // Slow Android TV CPUs may take 3-4s on initial GET / — mark Running as soon as server answers
                                if (_state.value !is EmbeddedServerState.Running &&
                                    serverProcess === proc &&
                                    (line.contains("200 -") || line.contains("listening on", ignoreCase = true) || line.contains("GET /"))
                                ) {
                                    _state.value = EmbeddedServerState.Running(LOCAL_SERVER_URL)
                                    updateNotification("Built-in JioTV Go ready ($LOCAL_SERVER_URL)")
                                }
                            }
                        }
                    } catch (_: Exception) {
                        // Stream closed on process stop
                    }
                    val finalTail = buffer.joinToString("\n")
                    val exitCode = runCatching { proc.waitFor() }.getOrDefault(-1)
                    if (serverProcess === proc && _state.value !is EmbeddedServerState.Stopped) {
                        _logTail.value = finalTail
                        val detail = finalTail.lines().lastOrNull { it.isNotBlank() }
                        _state.value = EmbeddedServerState.Error(
                            "Server exited (code $exitCode)${if (!detail.isNullOrBlank()) ": $detail" else ""}"
                        )
                    }
                }

                // Wait for localhost:5001 TCP listener (up to 30s for slower Android TV CPUs)
                val ready = awaitServerReady(LOCAL_SERVER_URL, timeoutMs = 30_000L)
                if (serverProcess !== proc) return@launch
                if (ready) {
                    _state.value = EmbeddedServerState.Running(LOCAL_SERVER_URL)
                    updateNotification("Built-in JioTV Go ready ($LOCAL_SERVER_URL)")
                } else if (proc.isAlive && _state.value !is EmbeddedServerState.Running) {
                    _state.value = EmbeddedServerState.Error(
                        "Server started but port $SERVER_PORT did not respond in time. ${_logTail.value.lines().lastOrNull().orEmpty()}"
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start built-in JioTV Go server", e)
                _state.value = EmbeddedServerState.Error(
                    "Could not start built-in server: ${e.message ?: e.javaClass.simpleName}"
                )
            }
        }
    }

    private fun stopEmbeddedProcess() {
        monitorJob?.cancel()
        monitorJob = null
        val proc = serverProcess
        serverProcess = null
        if (proc != null) {
            runCatching { proc.inputStream.close() }
            runCatching { proc.outputStream.close() }
            runCatching { proc.errorStream.close() }
            runCatching { proc.destroy() }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                runCatching { proc.destroyForcibly() }
            }
        }
    }

    private fun resolveBinaryFile(): File? {
        val nativeLib = File(applicationInfo.nativeLibraryDir, BINARY_NAME)
        if (nativeLib.exists()) return nativeLib
        val fallback = File(filesDir, "jiotv_go/$BINARY_NAME")
        return if (fallback.exists()) fallback else null
    }

    private fun ensureConfigFile(): File {
        val dir = File(filesDir, "jiotv_go").apply { mkdirs() }
        val configFile = File(dir, "jtv_config.json")
        val json = JSONObject().apply {
            put("epg", true)
            put("debug", false)
            put("disable_ts_handler", false)
            put("disable_logout", false)
            put("drm", true)
            put("title", "Omni JTV")
            put("disable_url_encryption", false)
            put("path_prefix", filesDir.absolutePath)
            put("proxy", "")
            put("log_to_stdout", true)
        }
        configFile.writeText(json.toString(2))
        return configFile
    }

    private suspend fun awaitServerReady(url: String, timeoutMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (serverProcess?.isAlive != true) return false
            if (isPortResponding(url, allowHttpFallback = false)) return true
            delay(350L)
        }
        return false
    }

    private fun isPortResponding(urlString: String, allowHttpFallback: Boolean): Boolean {
        // 1. Fast TCP handshake check (<1ms) so slow TV CPUs rendering "/" never false-timeout
        val tcpOk = try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress("127.0.0.1", SERVER_PORT), 1_000)
                true
            }
        } catch (_: java.net.ConnectException) {
            return false
        } catch (_: Exception) {
            false
        }
        if (tcpOk) return true
        if (!allowHttpFallback) return false

        // 2. Fallback HTTP probe
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL("$urlString/favicon.ico").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 2_000
                readTimeout = 4_000
                instanceFollowRedirects = false
            }
            conn.responseCode > 0
        } catch (_: Exception) {
            false
        } finally {
            conn?.disconnect()
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Omni JTV Built-in Server",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Runs the local JioTV Go streaming server inside Omni JTV"
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Omni JTV Local Server")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .build()
    }

    private fun updateNotification(text: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.notify(NOTIFICATION_ID, buildNotification(text))
    }

    companion object {
        private const val TAG = "EmbeddedJioTvGo"
        private const val CHANNEL_ID = "omni_jtv_local_server"
        private const val NOTIFICATION_ID = 5001
        private const val BINARY_NAME = "libjiotv_go.so"
        const val SERVER_PORT = 5001
        const val LOCAL_SERVER_URL = "http://127.0.0.1:$SERVER_PORT"

        const val ACTION_START = "com.omnijtv.app.action.START_EMBEDDED_SERVER"
        const val ACTION_STOP = "com.omnijtv.app.action.STOP_EMBEDDED_SERVER"

        private val _state = MutableStateFlow<EmbeddedServerState>(EmbeddedServerState.Stopped)
        val state: StateFlow<EmbeddedServerState> = _state.asStateFlow()

        private val _logTail = MutableStateFlow("")
        val logTail: StateFlow<String> = _logTail.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context.applicationContext, EmbeddedJioTvGoService::class.java).apply {
                action = ACTION_START
            }
            runCatching {
                ContextCompat.startForegroundService(context.applicationContext, intent)
            }.onFailure { err ->
                _state.value = EmbeddedServerState.Error(
                    "Unable to launch local server service: ${err.message ?: err.javaClass.simpleName}"
                )
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context.applicationContext, EmbeddedJioTvGoService::class.java)
            _state.value = EmbeddedServerState.Stopped
            runCatching { context.applicationContext.stopService(intent) }
        }
    }
}
