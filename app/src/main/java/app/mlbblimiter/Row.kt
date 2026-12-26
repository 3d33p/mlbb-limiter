package app.mlbblimiter

import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes

/**
 * One MotoKey+-style list row (layout/item_row.xml): coloured icon square, bold title, subtitle,
 * and a check circle. Used on the main screen and on the lock screen.
 *
 * Colours come from view states: selected = filled accent card, activated = red subtitle.
 */
class Row(val v: View, title: String, @DrawableRes icon: Int, tone: Tone = Tone.PRIMARY) {

    enum class Tone(@ColorRes val bg: Int, @ColorRes val fg: Int) {
        PRIMARY(R.color.icon_bg_primary, R.color.icon_fg_primary),
        SECONDARY(R.color.icon_bg_secondary, R.color.icon_fg_secondary),
        TERTIARY(R.color.icon_bg_tertiary, R.color.icon_fg_tertiary)
    }

    private val img: ImageView = v.findViewById(R.id.rowIcon)
    private val sub: TextView = v.findViewById(R.id.rowSub)
    private val check: View = v.findViewById(R.id.rowCheck)

    init {
        v.findViewById<TextView>(R.id.rowTitle).text = title
        img.setImageResource(icon)
        val c = v.context
        img.backgroundTintList = c.getColorStateList(tone.bg)
        img.imageTintList = c.getColorStateList(tone.fg)
    }

    /**
     * [done] fills the card, [warn] turns the subtitle red, [showCheck] shows the check circle
     * (by default whenever the row is done).
     */
    fun show(text: String, done: Boolean = false, warn: Boolean = false, showCheck: Boolean = done) {
        if (sub.text != text) sub.text = text
        v.isSelected = done
        v.isActivated = warn && !done
        check.visibility = if (showCheck) View.VISIBLE else View.GONE
    }

    fun onTap(action: () -> Unit) = v.setOnClickListener { action() }

    /** Greyed out and not tappable. */
    fun disable() {
        v.isClickable = false
        v.alpha = 0.55f
    }

    /** Shorter row, for the lock screen in landscape where height is tight. */
    fun compact() {
        val d = v.resources.displayMetrics.density
        fun dp(x: Int) = (x * d).toInt()
        v.minimumHeight = dp(72)
        v.setPadding(dp(16), dp(10), dp(16), dp(10))
        img.layoutParams = img.layoutParams.apply { width = dp(44); height = dp(44) }
        img.setPadding(dp(11), dp(11), dp(11), dp(11))
        (v.layoutParams as? android.view.ViewGroup.MarginLayoutParams)?.topMargin = dp(8)
    }
}
