package app.aarc

import android.content.Context
import android.os.Build
import android.view.MotionEvent
import android.view.ViewConfiguration
import kotlin.math.abs

/**
 * Two-finger swipe for back (fingers move right) and forward (fingers move left).
 *  - Touchpad: a two-finger sideways scroll. Android reports it as scroll events (ACTION_SCROLL) or, on Android 14+,
 *    as touchpad gesture events. Natural scrolling is assumed; Settings > Gestures can reverse the direction.
 *  - Touch screen: two fingers moving sideways together. Fingers moving apart or together (a pinch) are left to the page.
 */
class SwipeNav(
    ctx: Context,
    private val settings: () -> AppSettings,
    private val navigate: (Int) -> Unit, // -1 = back, +1 = forward
) {
    private val density = ctx.resources.displayMetrics.density
    private val vc = ViewConfiguration.get(ctx)
    private val hScale = vc.scaledHorizontalScrollFactor // pixels per scroll unit
    private val vScale = vc.scaledVerticalScrollFactor

    private fun threshold() = settings().swipeDistance.dp * density

    // ---------------- touchpad / wheel ----------------
    private var sx = 0f
    private var sy = 0f
    private var lastTime = 0L
    private var fired = false

    /** Scroll events. Returns true while the event belongs to a swipe that has already navigated. */
    fun onGeneric(ev: MotionEvent): Boolean {
        if (!settings().swipeNav || ev.actionMasked != MotionEvent.ACTION_SCROLL) return false
        return accumulate(
            ev.eventTime,
            ev.getAxisValue(MotionEvent.AXIS_HSCROLL) * hScale,
            ev.getAxisValue(MotionEvent.AXIS_VSCROLL) * vScale,
        )
    }

    /** Touchpad gesture events (Android 14+). Called for every touch event; only two-finger swipes count. */
    fun onTouchpadGesture(ev: MotionEvent): Boolean {
        if (!settings().swipeNav || Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return false
        if (ev.classification != MotionEvent.CLASSIFICATION_TWO_FINGER_SWIPE) return false
        return accumulate(
            ev.eventTime,
            ev.getAxisValue(MotionEvent.AXIS_GESTURE_SCROLL_X_DISTANCE),
            ev.getAxisValue(MotionEvent.AXIS_GESTURE_SCROLL_Y_DISTANCE),
        )
    }

    private fun accumulate(time: Long, dx: Float, dy: Float): Boolean {
        if (time - lastTime > 350) { sx = 0f; sy = 0f; fired = false } // a pause starts a new swipe
        lastTime = time
        if (fired) return true // swallow the rest of a swipe that already navigated (including inertia)
        sx += dx
        sy += dy
        if (abs(sx) >= threshold() && abs(sx) >= 1.6f * abs(sy)) {
            fired = true
            // Natural scrolling: fingers moving right scroll the page left, which Android reports as a negative value.
            val fingersRight = (sx < 0) != settings().swipeReverse
            navigate(if (fingersRight) -1 else 1)
            return true
        }
        return false
    }

    // ---------------- touch screen ----------------
    private var tracking = false
    private var touchFired = false
    private var startX = 0f
    private var startY = 0f
    private var startDist = 0f

    private fun cx(e: MotionEvent) = (e.getX(0) + e.getX(1)) / 2f
    private fun cy(e: MotionEvent) = (e.getY(0) + e.getY(1)) / 2f
    private fun dist(e: MotionEvent) = Math.hypot((e.getX(0) - e.getX(1)).toDouble(), (e.getY(0) - e.getY(1)).toDouble()).toFloat()

    /** Returns true on the event that completes a two-finger swipe (the caller then cancels the page's touch). */
    fun onTouch(ev: MotionEvent): Boolean {
        if (!settings().swipeNav) { tracking = false; return false }
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> { tracking = false; touchFired = false }
            MotionEvent.ACTION_POINTER_DOWN -> {
                tracking = ev.pointerCount == 2 && !touchFired
                if (tracking) { startX = cx(ev); startY = cy(ev); startDist = dist(ev) }
            }
            MotionEvent.ACTION_MOVE -> if (tracking && ev.pointerCount == 2) {
                val dx = cx(ev) - startX
                val dy = cy(ev) - startY
                if (abs(dist(ev) - startDist) > 48 * density) {
                    tracking = false // fingers moving apart or together: that's a zoom, not a swipe
                } else if (abs(dx) >= threshold() && abs(dx) >= 2f * abs(dy)) {
                    tracking = false
                    touchFired = true
                    navigate(if (dx > 0) -1 else 1)
                    return true
                }
            }
            MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> tracking = false
        }
        return false
    }
}
