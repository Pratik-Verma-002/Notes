package app.notes.secret.cwp.splash

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.view.View

/**
 * Draws one bitmap at a time, scaled to fit the view while keeping its aspect ratio (never stretched).
 * The empty area around the picture is filled with [letterboxColor] (white for the Notes App splash frames).
 */
class FrameAnimationView(context: Context) : View(context) {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val dst = Rect()
    private var frame: Bitmap? = null

    var letterboxColor: Int = Color.WHITE
        set(value) { field = value; invalidate() }

    /** Shows [bitmap]. The view does not own it: the player recycles bitmaps, the view only draws them. */
    fun setFrame(bitmap: Bitmap?) {
        frame = bitmap
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(letterboxColor)
        val b = frame ?: return
        if (b.isRecycled || b.width <= 0 || b.height <= 0) return
        val (w, h) = FrameMath.fitSize(b.width, b.height, width, height)
        val left = (width - w) / 2
        val top = (height - h) / 2
        dst.set(left, top, left + w, top + h)
        canvas.drawBitmap(b, null, dst, paint)
    }
}
