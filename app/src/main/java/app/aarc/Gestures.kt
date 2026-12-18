package app.aarc

import android.content.Context
import android.os.Build
import android.view.MotionEvent
import android.view.ViewConfiguration
import kotlin.math.abs

/**
 * Back/forward gestures:
 *  - Touchpad: two-finger horizontal swipe over the page = back/forward; over the sidebar = change Space.
 *  - Touchscreen: one-finger swipe inward from either screen edge.
 * Settings > Gestures can reverse touchpad scrolling direction.
 */
class SwipeNav(
    ctx: Context,
    private val settings: () -> AppSettings,
    private val navigate: (Int) -> Unit, // -1 = back, +1 = forward
    private val inSidebar: (Float) -> Boolean,
    private val changeSpace: (Int) -> Unit, // -1 = previous Space, +1 = next Space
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
        val dx = ev.getAxisValue(MotionEvent.AXIS_GESTURE_SCROLL_X_DISTANCE)
        val dy = ev.getAxisValue(MotionEvent.AXIS_GESTURE_SCROLL_Y_DISTANCE)
        // Horizontal swipes over the sidebar cycle Spaces; the same gesture over the page navigates history.
        if (inSidebar(ev.x) && abs(dx) > abs(dy)) return accumulateSpace(ev.eventTime, dx)
        return accumulate(ev.eventTime, dx, dy)
    }

    private var spaceY = 0f
    private var spaceLastTime = 0L
    private var spaceFired = false

    private fun accumulateSpace(time: Long, dy: Float): Boolean {
        if (time - spaceLastTime > 350) { spaceY = 0f; spaceFired = false }
        spaceLastTime = time
        if (spaceFired) return true
        spaceY += dy
        if (abs(spaceY) >= threshold()) {
            spaceFired = true
            // Android reports touchpad scroll opposite to finger travel: negative X is a finger swipe right.
            changeSpace(if (spaceY < 0f) 1 else -1)
            return true
        }
        return false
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
    // Edge-only gestures avoid interfering with normal page scrolling and carousels.
    private var tracking = false
    private var startX = 0f
    private var startY = 0f
    private var fromLeftEdge = false
    private val edgeWidth get() = 32f * density
    private val screenWidth = ctx.resources.displayMetrics.widthPixels.toFloat()

    /**
     * One-finger edge swipe: left edge -> back, right edge -> forward.
     * The caller cancels the page's touch stream when this returns true.
     */
    fun onTouch(ev: MotionEvent): Boolean {
        if (!settings().swipeNav) {
            tracking = false
            return false
        }
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                fromLeftEdge = ev.x <= edgeWidth
                tracking = ev.pointerCount == 1 &&
                    (fromLeftEdge || ev.x >= screenWidth - edgeWidth)
                startX = ev.x
                startY = ev.y
            }
            MotionEvent.ACTION_MOVE -> if (tracking && ev.pointerCount == 1) {
                val dx = ev.x - startX
                val dy = ev.y - startY
                if (abs(dx) >= threshold() && abs(dx) >= 1.6f * abs(dy)) {
                    val inward = if (fromLeftEdge) dx > 0 else dx < 0
                    tracking = false
                    if (inward) {
                        navigate(if (fromLeftEdge) -1 else 1)
                        return true
                    }
                }
            }
            MotionEvent.ACTION_POINTER_DOWN,
            MotionEvent.ACTION_POINTER_UP,
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> tracking = false
        }
        return false
    }
}
