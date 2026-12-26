package app.mlbblimiter

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Rect
import android.widget.Toast
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

/**
 * Looks at one screenshot at a time (OCR, on-device) and counts a finished match from the
 * personal stats screen shown after every ranked match (the one with your gamer tag):
 *  - VICTORY / DEFEAT at the top left, and
 *  - a stat chart label (Laning, DMG Taken, Survival), which only that screen has and which is
 *    there whatever the medal.
 * The screen stays until Confirm is tapped, and with two signals together one sighting is enough.
 *
 * Only the stats screen is read (not the big banner right after the match), so each scan covers
 * a small part of the screen. If a game update moves things, the numbers below need updating.
 */
class MatchDetector(context: Context) {

    companion object {
        // The word must be absent this many scans in a row before the next match can count.
        private const val MISSES_TO_REARM = 6

        // VICTORY / DEFEAT: ~6.6% of the screen tall, centred at about x=24%, y=15% on the iQOO.
        // The box is generous so other screen shapes (e.g. the Motorola) still fit.
        private const val STATS_MIN_HEIGHT_FRAC = 0.04f
        private const val STATS_X_MIN = 0.10f
        private const val STATS_X_MAX = 0.40f
        private const val STATS_Y_MIN = 0.05f
        private const val STATS_Y_MAX = 0.28f

        // Chart labels inside the crop below (Laning ~y=30%, DMG Taken ~38%, Survival ~56%).
        // Any one of them confirms the stats screen.
        private val STATS_MARKS = listOf("laning", "taken", "survival")

        // Only this part of the screen is read: the word's box with room to spare, plus the top
        // half of the chart. About 39% of the screen.
        private const val CROP_LEFT = 0.04f
        private const val CROP_RIGHT = 0.72f
        private const val CROP_TOP = 0.03f
        private const val CROP_BOTTOM = 0.60f

        // Read at a third of full size: the word is still ~26 px tall on a 1080p-tall screen
        // (ML Kit needs ~16 px), and OCR work drops with the pixel count.
        private const val SCALE = 1f / 3f
    }

    /** True while screenshots are paused after a counted match. */
    fun inQuietPeriod(): Boolean = System.currentTimeMillis() < State.quietUntil

    private val ctx = context.applicationContext
    private val recognizerDelegate = lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }
    private val recognizer by recognizerDelegate

    /** True while a screenshot is being captured or analysed; callers skip scans meanwhile. */
    @Volatile var busy = false

    private var armed = true
    private var missStreak = 0

    /**
     * Reads one screenshot. Crops it to where the stats screen's words appear and shrinks that by
     * [SCALE] in one step, then runs OCR on the small copy. [frame] is only read during this
     * call, so the caller may recycle or reuse it straight after.
     */
    fun analyze(frame: Bitmap) {
        val r = cropRect(frame.width, frame.height)
        val m = Matrix().apply { setScale(SCALE, SCALE) }
        val crop = Bitmap.createBitmap(frame, r.left, r.top, r.width(), r.height(), m, true)
        analyzeCrop(crop, r, frame.width, frame.height)
    }

    /** The part of a [fw] x [fh] screenshot that is read, in full-screen pixels. */
    fun cropRect(fw: Int, fh: Int): Rect {
        val left = (fw * CROP_LEFT).toInt()
        val top = (fh * CROP_TOP).toInt()
        return Rect(left, top, (fw * CROP_RIGHT).toInt(), (fh * CROP_BOTTOM).toInt())
    }

    /** Size the [cropRect] area is shrunk to before reading. */
    fun scaledWidth(r: Rect) = maxOf(1, Math.round(r.width() * SCALE))
    fun scaledHeight(r: Rect) = maxOf(1, Math.round(r.height() * SCALE))

    /**
     * Reads an already cropped and shrunk image: [crop] shows area [r] of a [fw] x [fh]
     * screenshot. Takes ownership of [crop] and recycles it when done.
     */
    fun analyzeCrop(crop: Bitmap, r: Rect, fw: Int, fh: Int) {
        val map = FrameMap(r.left, r.top, crop.width.toFloat() / r.width(), crop.height.toFloat() / r.height(), fw, fh)
        recognizer.process(InputImage.fromBitmap(crop, 0))
            .addOnSuccessListener { text -> handleText(text, map) }
            .addOnFailureListener { e -> State.lastOcr = "ocr error: ${e.message}" }
            .addOnCompleteListener {
                busy = false
                crop.recycle()
            }
    }

    /** How to turn a box in the cropped, scaled image back into full-screen positions. */
    private class FrameMap(
        val left: Int, val top: Int, val sx: Float, val sy: Float,
        val frameWidth: Int, val frameHeight: Int
    )

    private fun handleText(text: Text, map: FrameMap) {
        val frameWidth = map.frameWidth
        val frameHeight = map.frameHeight
        var result: String? = null  // top-left VICTORY / DEFEAT
        var statsMark = false       // a chart label: only on the stats screen
        val seen = StringBuilder()
        for (block in text.textBlocks) {
            for (line in block.lines) {
                for (el in line.elements) {
                    val word = el.text.lowercase().filter { it.isLetter() }
                    if (word.isEmpty()) continue
                    if (seen.length < 200) seen.append(word).append(' ')
                    if (!statsMark && STATS_MARKS.any { editDistance(word, it) <= 1 }) {
                        statsMark = true
                        continue
                    }
                    // Check the word first: it's cheap and rules out almost everything.
                    val found = when {
                        editDistance(word, "victory") <= 1 -> "victory"
                        editDistance(word, "defeat") <= 1 -> "defeat"
                        else -> continue
                    }
                    val box = el.boundingBox ?: continue
                    val hFrac = box.height() / map.sy / frameHeight
                    val cx = (map.left + box.exactCenterX() / map.sx) / frameWidth
                    val cy = (map.top + box.exactCenterY() / map.sy) / frameHeight
                    if (hFrac >= STATS_MIN_HEIGHT_FRAC &&
                        cx in STATS_X_MIN..STATS_X_MAX && cy in STATS_Y_MIN..STATS_Y_MAX
                    ) {
                        result = found
                    }
                }
            }
        }
        State.lastOcr = seen.toString().trim()

        if (result == null || !statsMark) {
            noteMiss()
            return
        }
        missStreak = 0
        if (armed) count(result)
    }

    private fun count(result: String) {
        armed = false
        State.lastResult = result
        Prefs.addMatch(ctx)
        Toast.makeText(ctx, Prefs.matchEndMessage(ctx), Toast.LENGTH_LONG).show()
    }

    /** Called when a scan didn't find the stats screen (or the game isn't in front). */
    fun noteMiss() {
        missStreak++
        if (missStreak >= MISSES_TO_REARM) armed = true
    }

    private fun editDistance(a: String, b: String): Int {
        if (kotlin.math.abs(a.length - b.length) > 1) return 2
        val dp = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) dp[i][0] = i
        for (j in 0..b.length) dp[0][j] = j
        for (i in 1..a.length) {
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                dp[i][j] = minOf(dp[i - 1][j] + 1, dp[i][j - 1] + 1, dp[i - 1][j - 1] + cost)
            }
        }
        return dp[a.length][b.length]
    }

    fun close() {
        if (recognizerDelegate.isInitialized()) recognizerDelegate.value.close()
    }
}
