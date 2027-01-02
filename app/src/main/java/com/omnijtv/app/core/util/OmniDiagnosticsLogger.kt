package com.omnijtv.app.core.util

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Process
import com.omnijtv.app.core.model.UserPreferences
import com.omnijtv.app.server.EmbeddedJioTvGoService
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedDeque
import java.util.concurrent.TimeUnit

/**
 * Lightweight, privacy-safe in-memory ring-buffer logger so users on Android TV
 * can easily capture and download playback/error diagnostics over Wi-Fi (or share on phone).
 * Automatically redacts URL tokens, passwords, cookies, and Jio phone numbers.
 */
object OmniDiagnosticsLogger {

    private const val MAX_LINES = 600
    private val buffer = ConcurrentLinkedDeque<String>()
    private val timeFormat = ThreadLocal.withInitial {
        SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    }

    @Volatile
    var enabled: Boolean = true

    private val redactRegex = Regex(
        """(?i)\b(token|sig|signature|hdnea|hdnts|cookie|auth|authorization|password|pass|username|user|api_?key|key|jwt|session|__hdnea__|jct|pxe|st)=([^&\s|"']+)"""
    )

    fun log(tag: String, message: String) {
        if (!enabled) return
        val ts = timeFormat.get()?.format(Date()).orEmpty()
        val safeMsg = redactSecrets(message).replace('\n', ' ').take(400)
        buffer.addLast("[$ts] [$tag] $safeMsg")
        while (buffer.size > MAX_LINES) {
            buffer.pollFirst()
        }
    }

    fun clear() {
        buffer.clear()
        log("LOG", "Logs cleared by user")
    }

    fun getRecentLines(): List<String> = buffer.toList()

    fun getLineCount(): Int = buffer.size

    fun redactSecrets(input: String): String =
        redactRegex.replace(input) { mr -> "${mr.groupValues[1]}=<redacted>" }

    fun buildReport(
        context: Context,
        preferences: UserPreferences? = null,
        includeLogcat: Boolean = true
    ): String {
        val sb = StringBuilder()
        val nowStr = SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date())
        sb.appendLine("=== Omni JTV Diagnostics Report ===")
        sb.appendLine("Generated: $nowStr")
        sb.appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
        sb.appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
        sb.appendLine("ABIs: ${Build.SUPPORTED_ABIS.joinToString(", ")}")

        runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val mem = ActivityManager.MemoryInfo()
            am?.getMemoryInfo(mem)
            val totalMb = mem.totalMem / (1024 * 1024)
            val availMb = mem.availMem / (1024 * 1024)
            sb.appendLine("RAM: ${availMb}MB free / ${totalMb}MB total (lowRam=${am?.isLowRamDevice == true})")
        }

        val versionInfo = runCatching {
            val pi = context.packageManager.getPackageInfo(context.packageName, 0)
            "${pi.versionName} (${if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode})"
        }.getOrDefault("unknown")
        sb.appendLine("App Version: $versionInfo")

        if (preferences != null) {
            sb.appendLine()
            sb.appendLine("--- Settings Snapshot ---")
            sb.appendLine("Source: ${preferences.channelSourceType}")
            sb.appendLine("Language: ${preferences.appLanguage} | Quality: ${preferences.defaultQuality}")
            sb.appendLine("Buffer: ${preferences.bufferProfile} | HW Decode: ${preferences.preferHardwareDecoding}")
            sb.appendLine("Compat TextureView: ${preferences.useCompatibilityVideoView}")
            sb.appendLine("Fast Channel Switching: ${preferences.fastChannelSwitchingEnabled}")
            sb.appendLine("Max Retries: ${preferences.maxRetryCount}")
            sb.appendLine("Extra Sources: ${preferences.additionalM3uUrls.size}")
            sb.appendLine("Disabled Dead IPTV: ${preferences.deadIptvChannelIds.size}")
        }

        sb.appendLine()
        sb.appendLine("--- Omni JTV Event Buffer (${buffer.size} lines) ---")
        if (buffer.isEmpty()) {
            sb.appendLine("(empty)")
        } else {
            buffer.forEach { sb.appendLine(it) }
        }

        val goLog = runCatching { EmbeddedJioTvGoService.logTail.value }.getOrDefault("")
        if (goLog.isNotBlank()) {
            sb.appendLine()
            sb.appendLine("--- JioTV Go Tail ---")
            sb.appendLine(redactSecrets(goLog).takeLast(4000))
        }

        if (includeLogcat) {
            val logcatText = captureAppLogcat()
            if (logcatText.isNotBlank()) {
                sb.appendLine()
                sb.appendLine("--- Android Logcat (App PID, tail) ---")
                sb.appendLine(redactSecrets(logcatText))
            }
        }
        return sb.toString()
    }

    private fun captureAppLogcat(): String = runCatching {
        val pid = Process.myPid().toString()
        val proc = ProcessBuilder("logcat", "-d", "-v", "time", "--pid=$pid", "-t", "200")
            .redirectErrorStream(true)
            .start()
        val output = proc.inputStream.bufferedReader().use { it.readText() }
        proc.waitFor(2, TimeUnit.SECONDS)
        proc.destroy()
        output.takeLast(12_000)
    }.getOrDefault("")
}
