package app.mlbblimiter

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Restarts the guard after a reboot (match detection still needs to be started by hand). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        if (!Perms.hasUsage(context) || !Perms.hasOverlay(context)) return
        try {
            context.startForegroundService(Intent(context, GuardService::class.java))
        } catch (e: Exception) {
            // the user can start it by opening the app
        }
    }
}
