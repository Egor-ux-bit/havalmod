package ru.havalmod.companion.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.hypot

class TouchpadView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    var onTap: ((Float, Float) -> Unit)? = null
    var onSwipe: ((Float, Float, Float, Float) -> Unit)? = null
    var onMove: ((Float, Float) -> Unit)? = null
    var relativeMode: Boolean = false

    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var pointerX = -1f
    private var pointerY = -1f

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FF8A3D")
        style = Paint.Style.FILL
    }

    private val slop: Float = 24f * resources.displayMetrics.density

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                lastX = event.x
                lastY = event.y
                pointerX = event.x
                pointerY = event.y
                invalidate()
            }

            MotionEvent.ACTION_MOVE -> {
                if (relativeMode) {
                    val dx = event.x - lastX
                    val dy = event.y - lastY
                    lastX = event.x
                    lastY = event.y
                    if (dx != 0f || dy != 0f) onMove?.invoke(dx, dy)
                }
                pointerX = event.x
                pointerY = event.y
                invalidate()
            }

            MotionEvent.ACTION_UP -> {
                val w = width.toFloat()
                val h = height.toFloat()
                pointerX = -1f
                invalidate()
                if (w <= 0f || h <= 0f) return true
                val dist = hypot(event.x - downX, event.y - downY)
                if (relativeMode) {
                    if (dist < slop) onTap?.invoke(event.x / w, event.y / h)
                } else if (dist < slop) {
                    onTap?.invoke(event.x / w, event.y / h)
                } else {
                    onSwipe?.invoke(downX / w, downY / h, event.x / w, event.y / h)
                }
            }

            MotionEvent.ACTION_CANCEL -> {
                pointerX = -1f
                invalidate()
            }
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (pointerX >= 0f) {
            canvas.drawCircle(pointerX, pointerY, 28f * resources.displayMetrics.density, paint)
        }
    }
}
