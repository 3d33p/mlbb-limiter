package app.mlbblimiter

import android.graphics.Bitmap
import android.graphics.HardwareRenderer
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RenderNode
import android.hardware.HardwareBuffer
import android.media.ImageReader

/**
 * Crops and shrinks a screenshot on the graphics chip, so only the small result is copied into
 * normal memory (about 0.8 MB on the Motorola instead of the full 18 MB frame).
 *
 * The screenshot arrives as a GPU ("hardware") bitmap. It is drawn, cropped and scaled, into a
 * small off-screen surface ([ImageReader]); then only that surface's pixels are read back.
 * Not used by anything else; if it ever fails, the caller falls back to the full copy.
 */
class GpuCropper : AutoCloseable {

    private var reader: ImageReader? = null
    private var renderer: HardwareRenderer? = null
    private val node = RenderNode("scan")
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var width = 0
    private var height = 0

    /** Draws the [src] part of [hw] at [outW] x [outH] and returns it as a normal bitmap, or null. */
    fun crop(hw: Bitmap, src: Rect, outW: Int, outH: Int): Bitmap? {
        ensureSize(outW, outH)
        val r = renderer ?: return null
        val rd = reader ?: return null

        val canvas = node.beginRecording(outW, outH)
        try {
            canvas.drawBitmap(hw, src, Rect(0, 0, outW, outH), paint)
        } finally {
            node.endRecording()
        }
        r.createRenderRequest().setWaitForPresent(true).syncAndDraw()

        val image = rd.acquireLatestImage() ?: return null
        try {
            val plane = image.planes[0]
            val rowPixels = plane.rowStride / plane.pixelStride
            // Rows can be padded, so read into a bitmap as wide as a padded row, then trim.
            val padded = Bitmap.createBitmap(rowPixels, outH, Bitmap.Config.ARGB_8888)
            val buf = plane.buffer
            val needed = plane.rowStride * outH
            if (buf.remaining() >= needed) {
                padded.copyPixelsFromBuffer(buf)
            } else {
                // Some phones don't pad the last row: copy into a full-size buffer first.
                val full = java.nio.ByteBuffer.allocate(needed)
                full.put(buf)
                full.rewind()
                padded.copyPixelsFromBuffer(full)
            }
            if (rowPixels == outW) return padded
            val trimmed = Bitmap.createBitmap(padded, 0, 0, outW, outH)
            padded.recycle()
            return trimmed
        } finally {
            image.close()
        }
    }

    /** Builds the off-screen surface the first time, or again if the screen size changed. */
    private fun ensureSize(w: Int, h: Int) {
        if (w == width && h == height && renderer != null) return
        close()
        val rd = ImageReader.newInstance(
            w, h, PixelFormat.RGBA_8888, 2,
            HardwareBuffer.USAGE_CPU_READ_OFTEN or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT
        )
        node.setPosition(0, 0, w, h)
        val r = HardwareRenderer()
        r.setSurface(rd.surface)
        r.setContentRoot(node)
        reader = rd
        renderer = r
        width = w
        height = h
    }

    override fun close() {
        renderer?.destroy()
        renderer = null
        reader?.close()
        reader = null
        width = 0
        height = 0
    }
}
