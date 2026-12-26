package app.mlbblimiter

import android.content.Context
import android.content.SharedPreferences
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** Live state shared between the activity and the services (same process). */
object State {
    @Volatile var mlbbForeground = false
    @Volatile var guardRunning = false
    @Volatile var captureRunning = false
    @Volatile var lastOcr = ""
    @Volatile var lastResult = ""
    /** How screenshots are being shrunk: "GPU" or "full copy" (shown in Live status). */
    @Volatile var scanPath = ""

    /** No screenshots are taken before this time (right after a match, the next one can't end yet). */
    @Volatile var quietUntil = 0L
}

/**
 * Settings and today's counters. A "day" runs from 6 AM to 6 AM.
 *
 * Two ways to get locked:
 *  1. Daily match limit reached.
 *  2. Curfew: a match finishes after 12:30 AM (until 6 AM).
 */
object Prefs {
    private const val RESET_HOUR = 6

    /**
     * After a match is counted, screenshots pause for this long: queue + draft + a ranked match
     * can't finish sooner. If a real result ever lands inside this window it is not counted.
     */
    const val QUIET_MS = 8 * 60_000L

    /** How many times a day "Play one more match" can be used (daily limit and curfew together). */
    const val EXTRA_MATCHES = 3

    /** "Play one more match" isn't offered from 1:30 AM until the 6 AM reset (minutes after midnight). */
    private const val EXTRA_CUTOFF_MIN = 90

    /** Curfew starts at 00:30, expressed as minutes after midnight. */
    private const val CURFEW_START_MIN = 30

    /** Nobody is kicked out before this time (grace after a match, plus +1 minute presses). */
    @Volatile var graceUntil = 0L

    @Volatile private var prefs: SharedPreferences? = null

    /** Looked up once, then reused: this is read several times a second. */
    private fun sp(c: Context): SharedPreferences =
        prefs ?: c.applicationContext.getSharedPreferences("limiter_v2", Context.MODE_PRIVATE)
            .also { prefs = it }

    /** When the next 6 AM reset is due. Until then the day can't have changed, so no date maths. */
    @Volatile private var nextRollover = 0L

    private fun nextResetAt(now: Long): Long {
        val cal = Calendar.getInstance()
        cal.timeInMillis = now
        cal.set(Calendar.HOUR_OF_DAY, RESET_HOUR)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        if (cal.timeInMillis <= now) cal.add(Calendar.DAY_OF_MONTH, 1)
        return cal.timeInMillis
    }

    /** Date key shifted back by 6 hours, so 00:00-05:59 still belongs to the previous day. */
    private fun dayKey(): String {
        val cal = Calendar.getInstance()
        cal.add(Calendar.HOUR_OF_DAY, -RESET_HOUR)
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time)
    }

    /** True between 12:30 AM and 6 AM. */
    private fun inCurfewWindow(): Boolean {
        val cal = Calendar.getInstance()
        val minutes = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return minutes >= CURFEW_START_MIN && minutes < RESET_HOUR * 60
    }

    @Synchronized
    private fun rollover(c: Context) {
        val now = System.currentTimeMillis()
        if (now < nextRollover) return
        nextRollover = nextResetAt(now)
        val s = sp(c)
        val key = dayKey()
        if (s.getString("day", "") != key) {
            s.edit()
                .putString("day", key)
                .putInt("matches", 0)
                .putInt("extra", 0)
                .putBoolean("curfew", false)
                .apply()
        }
    }

    fun targetPackage(c: Context): String =
        sp(c).getString("pkg", "com.mobiin.gp") ?: "com.mobiin.gp"

    fun maxMatches(c: Context): Int = sp(c).getInt("maxMatches", 3)
    /** Default is 20 s. One-time reset on update so an older saved 60 s doesn't stick around. */
    fun graceSeconds(c: Context): Int {
        val s = sp(c)
        if (!s.getBoolean("grace20", false)) {
            s.edit().putInt("graceSeconds", 20).putBoolean("grace20", true).apply()
        }
        return s.getInt("graceSeconds", 20)
    }

    fun saveSettings(c: Context, pkg: String, maxMatches: Int, graceSeconds: Int) {
        sp(c).edit()
            .putString("pkg", pkg.trim())
            .putInt("maxMatches", maxMatches)
            .putInt("graceSeconds", graceSeconds)
            .apply()
    }

    @Synchronized
    fun matchesToday(c: Context): Int {
        rollover(c)
        return sp(c).getInt("matches", 0)
    }

    @Synchronized
    fun extraGranted(c: Context): Int {
        rollover(c)
        return sp(c).getInt("extra", 0)
    }

    /** True once a match has finished after 12:30 AM; stays true until the 6 AM reset. */
    @Synchronized
    fun curfewLocked(c: Context): Boolean {
        rollover(c)
        return sp(c).getBoolean("curfew", false)
    }

    /** True between 1:30 AM and 6 AM: no extra matches then. */
    fun pastExtraCutoff(): Boolean {
        val cal = Calendar.getInstance()
        val minutes = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return minutes >= EXTRA_CUTOFF_MIN && minutes < RESET_HOUR * 60
    }

    /** Extra matches still available today (shared between the daily limit and the curfew). */
    @Synchronized
    fun extrasLeft(c: Context): Int {
        rollover(c)
        return maxOf(0, EXTRA_MATCHES - sp(c).getInt("extra", 0))
    }

    @Synchronized
    fun extraAvailable(c: Context): Boolean = !pastExtraCutoff() && extrasLeft(c) > 0

    /** Allows one more match: raises today's limit by one and lifts the curfew until the next match ends. */
    @Synchronized
    fun grantExtra(c: Context) {
        rollover(c)
        val s = sp(c)
        s.edit()
            .putInt("extra", s.getInt("extra", 0) + 1)
            .putBoolean("curfew", false)
            .apply()
    }

    /** Adds one minute before the lock screen comes back. Can be pressed any number of times. */
    @Synchronized
    fun addMinute() {
        val now = System.currentTimeMillis()
        graceUntil = maxOf(now, graceUntil) + 60_000L
    }

    /** Called when a finished match is detected. Starts the grace period. */
    @Synchronized
    fun addMatch(c: Context) {
        rollover(c)
        val s = sp(c)
        val e = s.edit().putInt("matches", s.getInt("matches", 0) + 1)
        if (inCurfewWindow()) e.putBoolean("curfew", true)
        e.apply()
        val now = System.currentTimeMillis()
        graceUntil = now + graceSeconds(c) * 1000L
        State.quietUntil = now + QUIET_MS
    }

    /** Text for the toast shown right after a match is counted. */
    fun matchEndMessage(c: Context): String {
        val played = matchesToday(c)
        val grace = graceSeconds(c)
        if (curfewLocked(c)) return "Match finished · it's past 12:30 AM, locking in $grace s"
        val max = maxMatches(c)
        if (max <= 0) return "Match $played finished"
        val left = max + extraGranted(c) - played
        return if (left > 0) {
            "Match finished · $left " + (if (left == 1) "match" else "matches") + " left"
        } else {
            "Last match done · locking in $grace s"
        }
    }

    fun limitReached(c: Context): Boolean {
        if (curfewLocked(c)) return true
        val max = maxMatches(c)
        return max > 0 && matchesToday(c) >= max + extraGranted(c)
    }

    fun shouldBlock(c: Context): Boolean {
        if (System.currentTimeMillis() < graceUntil) return false
        return limitReached(c)
    }
}
