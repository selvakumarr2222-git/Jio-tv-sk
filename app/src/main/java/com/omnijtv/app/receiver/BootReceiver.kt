package com.omnijtv.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.omnijtv.app.MainActivity
import com.omnijtv.app.data.local.PreferencesRepository

/**
 * Automatically launches Omni JTV when an Android TV / Set-Top Box finishes booting,
 * if the user enabled "Open app when TV turns on" in Settings.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == "android.intent.action.QUICKBOOT_POWERON" ||
            action == "com.htc.intent.action.QUICKBOOT_POWERON"
        ) {
            val prefs = context.getSharedPreferences(
                PreferencesRepository.BOOT_PREFS_NAME,
                Context.MODE_PRIVATE
            )
            val shouldLaunch = prefs.getBoolean(PreferencesRepository.BOOT_PREFS_KEY_LAUNCH, false)
            if (shouldLaunch) {
                val launchIntent = Intent(context, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                }
                runCatching {
                    context.startActivity(launchIntent)
                }
            }
        }
    }
}
