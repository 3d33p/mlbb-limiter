package app.mlbblimiter

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.progressindicator.LinearProgressIndicator

/**
 * Main screen, styled after MotoKey+: a header with an OPEN / LOCKED pill, three tab cards
 * (Today, Limits, Setup) and the selected tab's page below.
 *
 * Card colours come from view states, so they follow the wallpaper colours:
 * selected = filled accent card (a tab, or a setup item that's done), activated = needs attention.
 */
class MainActivity : AppCompatActivity() {

    private val reqNotif = 2
    private val ui = Handler(Looper.getMainLooper())

    /** One of the three tab cards. */
    private class Tab(val v: View, title: String) {
        val badge: TextView = v.findViewById(R.id.tabBadge)
        val sub: TextView = v.findViewById(R.id.tabSub)

        init {
            v.findViewById<TextView>(R.id.tabTitle).text = title
        }

        fun show(badgeText: String, subText: String, warn: Boolean = false) {
            badge.text = badgeText
            sub.text = subText
            v.isActivated = warn
        }
    }

    private lateinit var tabs: List<Tab>
    private lateinit var pages: List<View>
    private lateinit var scroll: ScrollView
    private var currentTab = 0

    private lateinit var statusPill: View
    private lateinit var tvLockState: TextView
    private lateinit var tvCount: TextView
    private lateinit var tvResets: TextView
    private lateinit var progress: LinearProgressIndicator
    private lateinit var etPkg: EditText
    private lateinit var etMatches: EditText
    private lateinit var etGrace: EditText

    private lateinit var rowExtra: Row
    private lateinit var rowCurfew: Row
    private lateinit var rowLast: Row
    private lateinit var rowGuard: Row
    private lateinit var rowGame: Row
    private lateinit var rowScan: Row
    private lateinit var rowOcr: Row
    private lateinit var rowUsage: Row
    private lateinit var rowOverlay: Row
    private lateinit var rowDetect: Row
    private lateinit var rowBattery: Row
    private lateinit var rowNotif: Row
    private lateinit var rowRepair: Row

    // Permission checks are calls into the system, so they're re-read every 5 s (and whenever the
    // screen comes back from Settings) instead of every second.
    private var hasUsage = false
    private var hasOverlay = false
    private var hasBattery = false
    private var hasNotif = false
    private var hasSecure = false
    private var ticks = 0
    private var lastProgress = -1

    private fun refreshPerms() {
        hasUsage = Perms.hasUsage(this)
        hasOverlay = Perms.hasOverlay(this)
        hasBattery = Perms.hasUnrestrictedBattery(this)
        hasNotif = Perms.hasNotifications(this)
        hasSecure = Perms.hasSecureSettings(this)
    }

    private val refresh = object : Runnable {
        override fun run() {
            if (ticks++ % 5 == 0) refreshPerms()
            ensureGuard()
            render()
            ui.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        statusPill = findViewById(R.id.statusPill)
        tvLockState = findViewById(R.id.tvLockState)
        tvCount = findViewById(R.id.tvCount)
        tvResets = findViewById(R.id.tvResets)
        progress = findViewById(R.id.progress)
        etPkg = findViewById(R.id.etPkg)
        etMatches = findViewById(R.id.etMatches)
        etGrace = findViewById(R.id.etGrace)
        scroll = findViewById(R.id.scroll)

        tabs = listOf(
            Tab(findViewById(R.id.tabToday), "Today"),
            Tab(findViewById(R.id.tabLimits), "Limits"),
            Tab(findViewById(R.id.tabSetup), "Setup")
        )
        pages = listOf(findViewById(R.id.pageToday), findViewById(R.id.pageLimits), findViewById(R.id.pageSetup))
        tabs.forEachIndexed { i, t -> t.v.setOnClickListener { selectTab(i) } }

        // Today
        rowExtra = Row(findViewById(R.id.rowExtra), "Extra matches", R.drawable.ic_bonus, Row.Tone.TERTIARY)
        rowCurfew = Row(findViewById(R.id.rowCurfew), "Night curfew", R.drawable.ic_moon, Row.Tone.SECONDARY)
        rowLast = Row(findViewById(R.id.rowLast), "Last result", R.drawable.ic_trophy)

        // Limits: live status
        rowGuard = Row(findViewById(R.id.rowGuard), "Guard", R.drawable.ic_shield)
        rowGame = Row(findViewById(R.id.rowGame), "Game", R.drawable.ic_gamepad, Row.Tone.TERTIARY)
        rowScan = Row(findViewById(R.id.rowScan), "Screenshots", R.drawable.ic_eye, Row.Tone.SECONDARY)
        rowOcr = Row(findViewById(R.id.rowOcr), "OCR words", R.drawable.ic_text, Row.Tone.SECONDARY)

        // Setup
        rowUsage = Row(findViewById(R.id.rowUsage), "Usage access", R.drawable.ic_chart)
        rowOverlay = Row(findViewById(R.id.rowOverlay), "Display over apps", R.drawable.ic_layers, Row.Tone.TERTIARY)
        rowDetect = Row(findViewById(R.id.rowDetect), "Match detection", R.drawable.ic_eye)
        rowBattery = Row(findViewById(R.id.rowBattery), "Unrestricted battery", R.drawable.ic_battery, Row.Tone.TERTIARY)
        rowNotif = Row(findViewById(R.id.rowNotif), "Notifications", R.drawable.ic_bell, Row.Tone.SECONDARY)
        rowRepair = Row(findViewById(R.id.rowRepair), "Auto-repair", R.drawable.ic_wrench, Row.Tone.SECONDARY)

        etPkg.setText(Prefs.targetPackage(this))
        etMatches.setText(Prefs.maxMatches(this).toString())
        etGrace.setText(Prefs.graceSeconds(this).toString())

        findViewById<Button>(R.id.btnSave).setOnClickListener {
            Prefs.saveSettings(
                this,
                etPkg.text.toString(),
                etMatches.text.toString().toIntOrNull() ?: 0,
                etGrace.text.toString().toIntOrNull() ?: 0
            )
            Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show()
            render()
        }

        // Manual +1 for a match whose result screens got skipped. There is deliberately no "-1".
        findViewById<Button>(R.id.btnAddMatch).setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Add a missed match?")
                .setMessage("This counts one finished match today and can't be undone.")
                .setPositiveButton("Add +1") { _, _ ->
                    Prefs.addMatch(this)
                    State.lastResult = "manual +1"
                    Toast.makeText(this, Prefs.matchEndMessage(this), Toast.LENGTH_LONG).show()
                    render()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        rowUsage.onTap {
            open(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:$packageName")))
        }
        rowOverlay.onTap {
            open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        rowDetect.onTap { open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        rowBattery.onTap {
            open(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")),
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            )
        }
        rowNotif.onTap {
            open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        }
        rowRepair.onTap {
            val cmd = "adb shell pm grant $packageName android.permission.WRITE_SECURE_SETTINGS"
            getSystemService(ClipboardManager::class.java)
                .setPrimaryClip(ClipData.newPlainText("adb command", cmd))
            Toast.makeText(this, "Command copied. Run it on a computer with USB debugging on.", Toast.LENGTH_LONG).show()
        }

        selectTab(savedInstanceState?.getInt("tab", 0) ?: 0)

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), reqNotif)
        }
    }

    private fun selectTab(i: Int) {
        currentTab = i.coerceIn(0, tabs.size - 1)
        tabs.forEachIndexed { j, t -> t.v.isSelected = j == currentTab }
        pages.forEachIndexed { j, p -> p.visibility = if (j == currentTab) View.VISIBLE else View.GONE }
        scroll.scrollTo(0, 0)
    }

    /** Opens a Settings screen, trying [fallback] if the first one isn't available on this phone. */
    private fun open(intent: Intent, fallback: Intent? = null) {
        try {
            startActivity(intent)
        } catch (e: Exception) {
            if (fallback != null) {
                try {
                    startActivity(fallback)
                } catch (e2: Exception) {
                    // nothing more to try
                }
            }
        }
    }

    /** Starts the always-on guard as soon as both permissions are granted. */
    private fun ensureGuard() {
        if (!State.guardRunning && hasUsage && hasOverlay) {
            try {
                startForegroundService(Intent(this, GuardService::class.java))
            } catch (e: Exception) {
                // try again on the next refresh
            }
        }
    }

    private fun render() {
        val matches = Prefs.matchesToday(this)
        val max = Prefs.maxMatches(this)
        val extra = Prefs.extraGranted(this)
        val limit = max + extra
        val curfew = Prefs.curfewLocked(this)
        val locked = Prefs.limitReached(this)
        val left = if (max > 0) maxOf(0, limit - matches) else -1

        // Header
        tvLockState.text = if (locked) "LOCKED" else "OPEN"
        statusPill.isActivated = locked

        // Tab cards
        val lockWord = if (curfew) "Curfew" else "Locked"
        tabs[0].show(
            if (max > 0) "$matches/$limit" else "$matches",
            when {
                locked -> lockWord
                left >= 0 -> "$left left"
                else -> "No limit"
            },
            warn = locked
        )
        tabs[1].show(
            if (max > 0) "${max}x" else "∞",
            if (State.guardRunning) "+${Prefs.graceSeconds(this)} s extra" else "Guard off",
            warn = !State.guardRunning
        )
        val required = listOf(hasUsage, hasOverlay, State.captureRunning, hasBattery, hasNotif)
        val done = required.count { it }
        tabs[2].show(
            "$done/${required.size}",
            if (done == required.size) "All set" else "${required.size - done} to fix",
            warn = done < required.size
        )

        // Page 1: today
        tvCount.text = "$matches / " + if (max > 0) "$limit" else "∞"
        tvResets.text = when {
            curfew -> "Curfew: no more matches until 6 AM"
            locked -> "Limit reached · resets at 6 AM"
            left >= 0 -> "$left " + (if (left == 1) "match" else "matches") + " left · resets at 6 AM"
            else -> "No daily limit set"
        }
        progress.max = maxOf(1, limit)
        val p = if (max > 0) minOf(matches, limit) else 0
        if (p != lastProgress) {
            progress.setProgressCompat(p, lastProgress >= 0)
            lastProgress = p
        }
        progress.setIndicatorColor(getColor(if (locked) R.color.c_error else R.color.c_primary))

        val extrasLeft = Prefs.extrasLeft(this)
        rowExtra.show(
            when {
                Prefs.pastExtraCutoff() -> "None after 1:30 AM"
                extrasLeft == 0 -> "All ${Prefs.EXTRA_MATCHES} used today"
                else -> "$extrasLeft of ${Prefs.EXTRA_MATCHES} left · not after 1:30 AM"
            },
            warn = extrasLeft == 0 || Prefs.pastExtraCutoff()
        )
        rowCurfew.show(
            if (curfew) "On: locked until 6 AM" else "A match ending after 12:30 AM locks until 6 AM",
            warn = curfew
        )
        rowLast.show(State.lastResult.ifEmpty { "None yet" }.replaceFirstChar { it.uppercase() })

        // Page 2: live status
        rowGuard.show(
            if (State.guardRunning) "Running" else "Stopped: grant Usage access and Display over apps",
            done = State.guardRunning, warn = !State.guardRunning
        )
        rowGame.show(if (State.mlbbForeground) "Open" else "Not open")
        val quietSecs = (State.quietUntil - System.currentTimeMillis()) / 1000
        rowScan.show(
            when {
                !State.captureRunning -> "Off: match detection isn't running"
                !State.mlbbForeground -> "Off while the game isn't open"
                quietSecs > 0 -> "Paused after a match, ${quietSecs / 60}m ${quietSecs % 60}s left"
                else -> "Scanning every 1.5 s" + if (State.scanPath.isNotEmpty()) " (${State.scanPath})" else ""
            },
            warn = !State.captureRunning
        )
        rowOcr.show(State.lastOcr.ifEmpty { "-" })

        // Page 3: setup
        rowUsage.show(if (hasUsage) "Knows when the game is open" else "Not granted · tap to fix", hasUsage, true)
        rowOverlay.show(if (hasOverlay) "Shows the lock screen on the game" else "Not granted · tap to fix", hasOverlay, true)
        rowDetect.show(
            if (State.captureRunning) "Spots the Victory / Defeat screens" else "Off · tap to turn on",
            State.captureRunning, true
        )
        rowBattery.show(if (hasBattery) "The phone won't shut the app down" else "Restricted · tap to fix", hasBattery, true)
        rowNotif.show(if (hasNotif) "Shows matches left after each game" else "Off · tap to turn on", hasNotif, true)
        rowRepair.show(
            if (hasSecure) "Turns Accessibility back on if the phone switches it off"
            else "Tap to copy the one-time ADB command",
            done = hasSecure
        )
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("tab", currentTab)
    }

    override fun onResume() {
        super.onResume()
        ticks = 0 // re-check permissions straight away, e.g. after coming back from Settings
        ui.removeCallbacks(refresh)
        ui.post(refresh)
    }

    override fun onPause() {
        super.onPause()
        ui.removeCallbacks(refresh)
    }
}
