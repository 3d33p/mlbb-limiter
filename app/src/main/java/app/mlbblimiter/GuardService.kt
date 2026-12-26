package app.mlbblimiter

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import com.google.android.material.color.DynamicColors

/**
 * Always-on guard. Uses Usage Access to see which app is in the foreground, and covers
 * the game with a "limit reached" screen once a lock applies (daily match limit or
 * the 12:30 AM curfew).
 *
 * Also repairs the Accessibility service if the phone switched it off (needs the one-time ADB grant).
 */
class GuardService : Service() {

    companion object {
        private const val CHANNEL_ID = "guard"
    }

    private val handler = Handler(Looper.getMainLooper())

    // Activities currently on screen, as "package/class": added when resumed, removed only when
    // stopped (fully hidden). A floating window, split screen or a dialog from another app pauses
    // the game at most, so the game still counts as open behind it. Tracking each activity
    // separately means a late event from the game's previous screen can't wipe out its new one.
    private val visible = HashSet<String>()
    private var lastQuery = 0L
    private var overlay: View? = null

    // Looked up once instead of on every poll.
    private val usm by lazy { getSystemService(UsageStatsManager::class.java) }
    private val wm by lazy { getSystemService(WindowManager::class.java) }
    private val power by lazy { getSystemService(PowerManager::class.java) }

    /** True while the screen is off: the loop stops and the screen-on broadcast restarts it. */
    private fun asleep(): Boolean {
        if (power.isInteractive) return false
        State.mlbbForeground = false
        return true
    }

    private val tick = object : Runnable {
        override fun run() {
            if (asleep()) return
            try {
                poll()
            } catch (e: Exception) {
                // ignore, try again next time
            }
            handler.postDelayed(this, 2000)
        }
    }

    private val screenOn = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            startLoop()
        }
    }

    private fun startLoop() {
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    override fun onCreate() {
        super.onCreate()
        val filter = IntentFilter(Intent.ACTION_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(screenOn, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(screenOn, filter)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Limiter", NotificationManager.IMPORTANCE_LOW)
        )
        val n = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("MLBB Limiter")
            .setContentText("Match limit is active")
            .setSmallIcon(R.drawable.ic_notif)
            .setLargeIcon(launcherBitmap())
            .setOngoing(true)
            .build()
        startForeground(2, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)

        State.guardRunning = true
        startLoop()
        return START_STICKY
    }

    /** The coloured app icon as a bitmap, for the notification's large icon. */
    private fun launcherBitmap(): Bitmap? {
        val d = getDrawable(R.mipmap.ic_launcher) ?: return null
        val size = (64 * resources.displayMetrics.density).toInt()
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, size, size)
        d.draw(Canvas(bmp))
        return bmp
    }

    /** Works out the foreground package from usage events. */
    private fun poll() {
        val now = System.currentTimeMillis()
        // Re-read the last 5 s every time: the system can report events a little late.
        // Replaying them in order is harmless.
        val begin = if (lastQuery == 0L) now - 24L * 3600_000L else lastQuery - 5000L
        val events = usm.queryEvents(begin, now)
        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            val pkg = e.packageName ?: continue
            val key = pkg + "/" + (e.className ?: "")
            when (e.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> visible.add(key)
                UsageEvents.Event.ACTIVITY_STOPPED -> visible.remove(key)
            }
        }
        lastQuery = now

        val game = Prefs.targetPackage(this) + "/"
        val inGame = visible.any { it.startsWith(game) }
        State.mlbbForeground = inGame

        Repair.ensureAccessibility(this)

        if (inGame && Prefs.shouldBlock(this) && Perms.hasOverlay(this)) {
            showOverlay()
        } else {
            hideOverlay()
        }
    }

    private fun showOverlay() {
        if (overlay != null) return
        var ctx: Context = ContextThemeWrapper(this, R.style.Theme_Limiter_Overlay)
        if (DynamicColors.isDynamicColorAvailable()) {
            // The lock screen is always dark, so use the dark version of the phone's dynamic colours.
            ctx = ContextThemeWrapper(ctx, com.google.android.material.R.style.ThemeOverlay_Material3_DynamicColors_Dark)
        }
        val root = LayoutInflater.from(ctx).inflate(R.layout.overlay_lock, null)
        val curfew = Prefs.curfewLocked(this)

        root.findViewById<TextView>(R.id.ovTitle).text =
            if (curfew) "No more matches tonight" else "Daily limit reached"
        root.findViewById<TextView>(R.id.ovSub).text =
            if (curfew) {
                "It's past 12:30 AM.\nThis resets at 6 AM."
            } else {
                "You've played ${Prefs.matchesToday(this)} matches today.\nYour limit resets at 6 AM."
            }

        val rowExtra = Row(root.findViewById(R.id.rowExtraMatch), "Play one more match", R.drawable.ic_bonus)
        val rowMinute = Row(root.findViewById(R.id.rowMinute), "+1 minute", R.drawable.ic_timer, Row.Tone.TERTIARY)
        val rowHome = Row(root.findViewById(R.id.rowHome), "Go to home screen", R.drawable.ic_home, Row.Tone.SECONDARY)
        if (ctx.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
            rowExtra.compact()
            rowMinute.compact()
            rowHome.compact()
        }

        fun disableExtra() {
            rowExtra.show(
                if (Prefs.pastExtraCutoff()) "None after 1:30 AM" else "All ${Prefs.EXTRA_MATCHES} used today",
                warn = true
            )
            rowExtra.disable()
        }
        if (Prefs.extraAvailable(this)) {
            // The main choice, so it gets the filled accent card.
            val left = Prefs.extrasLeft(this)
            rowExtra.show("$left of ${Prefs.EXTRA_MATCHES} left today", done = true, showCheck = false)
            rowExtra.onTap {
                // Checked again on tap: the lock screen may have been up since before 1:30 AM.
                if (Prefs.extraAvailable(this)) {
                    Prefs.grantExtra(this)
                    hideOverlay()
                } else {
                    disableExtra()
                }
            }
        } else {
            disableExtra()
        }

        rowMinute.show("For rewards and events")
        rowMinute.onTap {
            Prefs.addMinute()
            hideOverlay()
        }
        rowHome.show("Leave the game for now")
        rowHome.onTap { goHome() }

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        // Cover the camera hole-punch/notch too. Overlay windows stay out of the cutout
        // by default, whatever the phone's "Full screen" setting says.
        lp.layoutInDisplayCutoutMode =
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        // Also don't shrink the window to make room for the status or navigation bar.
        lp.fitInsetsTypes = 0
        wm.addView(root, lp)
        overlay = root
    }

    private fun hideOverlay() {
        val v = overlay ?: return
        try {
            wm.removeView(v)
        } catch (e: Exception) {
            // already gone
        }
        overlay = null
    }

    private fun goHome() {
        hideOverlay()
        startActivity(
            Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    override fun onDestroy() {
        try {
            unregisterReceiver(screenOn)
        } catch (e: Exception) {
            // wasn't registered
        }
        handler.removeCallbacks(tick)
        hideOverlay()
        State.guardRunning = false
        State.mlbbForeground = false
        super.onDestroy()
    }
}
