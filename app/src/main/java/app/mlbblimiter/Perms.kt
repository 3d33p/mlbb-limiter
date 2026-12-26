package app.mlbblimiter

import android.app.AppOpsManager
import android.content.Context
import android.os.PowerManager
import android.os.Process
import android.provider.Settings

object Perms {
    /** "Usage access": lets the app see which app is in the foreground (what Digital Wellbeing-style apps use). */
    fun hasUsage(c: Context): Boolean {
        val ops = c.getSystemService(AppOpsManager::class.java)
        val mode = ops.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /**
     * WRITE_SECURE_SETTINGS, granted once over ADB. Lets the app switch its own
     * Accessibility service back on if the phone turns it off.
     */
    fun hasSecureSettings(c: Context): Boolean =
        c.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED

    /** Battery "unrestricted": the app is exempt from Android's battery optimisation. */
    fun hasUnrestrictedBattery(c: Context): Boolean {
        val pm = c.getSystemService(PowerManager::class.java)
        return pm.isIgnoringBatteryOptimizations(c.packageName)
    }

    /** Notifications on: needed for the "matches left" toast while the game is open. */
    fun hasNotifications(c: Context): Boolean =
        c.getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled()

    /** "Display over other apps": lets the app show the limit-reached screen on top of the game. */
    fun hasOverlay(c: Context): Boolean = Settings.canDrawOverlays(c)
}
