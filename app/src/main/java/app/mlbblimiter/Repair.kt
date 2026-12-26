package app.mlbblimiter

import android.content.ComponentName
import android.content.Context
import android.provider.Settings

/**
 * Switches the Accessibility service back on when the phone has turned it off.
 * Needs WRITE_SECURE_SETTINGS (one-time ADB grant). Called about once a second from GuardService.
 *
 * Limit: if the phone force-stops the whole app, this code stops too, so it can only repair
 * the case where the app is still alive but Accessibility was switched off.
 */
object Repair {
    private var lastAttempt = 0L
    private var notRunningSince = 0L

    fun ensureAccessibility(c: Context) {
        // Cheapest check first: this runs every poll, and the service is normally running.
        if (State.captureRunning) {
            notRunningSince = 0L
            return
        }
        if (!Perms.hasSecureSettings(c)) return
        val now = System.currentTimeMillis()

        if (notRunningSince == 0L) notRunningSince = now
        if (now - lastAttempt < 10_000L) return
        lastAttempt = now

        val me = ComponentName(c, MatchDetectorService::class.java)
        val cr = c.contentResolver
        val current = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
        val entries = current.split(':').filter { it.isNotBlank() }
        val listed = entries.any { ComponentName.unflattenFromString(it) == me }

        if (!listed) {
            // Switched off: add it back.
            val updated = (entries + me.flattenToString()).joinToString(":")
            Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, updated)
            Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
        } else if (now - notRunningSince > 30_000L) {
            // Listed as on but not actually running for 30 s: remove it now, the next attempt adds it back.
            val updated = entries.filter { ComponentName.unflattenFromString(it) != me }.joinToString(":")
            Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, updated)
        }
    }
}
