package com.nuvio.tv.core.cleanstream

import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.Window
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull

/**
 * NuvioTv-Clean: touch on phones and tablets (December 2026: on a phone nothing could be
 * tapped). The app's buttons are TV buttons, which react only to the remote's OK. On a
 * device that is not a TV, a short tap is turned into a press of whatever can be pressed
 * under the finger: the screen's own description of its buttons (the same one TalkBack
 * reads) is searched for the deepest pressable item at that spot, it gets focus and is
 * pressed, and the touch itself is cancelled so nothing is pressed twice. Swipes, scrolls
 * and long presses are left alone. TVs are not touched.
 */
class CleanStreamTouchTaps(context: Context) {
    private val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private var downX = 0f
    private var downY = 0f
    private var downAt = 0L
    private var tapping = false

    /**
     * Call for each touch of a window whose content is [root]. Returns true when the tap
     * was turned into a press: the caller then cancels the touch instead of passing it on.
     */
    fun onTouch(root: View, event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x; downY = event.y
                downAt = SystemClock.uptimeMillis()
                tapping = true
            }
            MotionEvent.ACTION_MOVE ->
                if (kotlin.math.abs(event.x - downX) > slop || kotlin.math.abs(event.y - downY) > slop) tapping = false
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> tapping = false
            MotionEvent.ACTION_UP -> {
                val wasTap = tapping && SystemClock.uptimeMillis() - downAt < LONG_PRESS_MS
                tapping = false
                if (wasTap) return runCatching { press(root, event.x, event.y) }.getOrDefault(false)
            }
        }
        return false
    }

    private fun press(root: View, x: Float, y: Float): Boolean {
        val point = Offset(x, y)
        // The topmost Compose screen first (the last one added draws on top)
        for (compose in composeRoots(root).asReversed()) {
            val node = hit(compose.semanticsOwner.rootSemanticsNode, point) ?: continue
            node.config.getOrNull(SemanticsActions.RequestFocus)?.action?.invoke()
            node.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke()
            return true
        }
        return false
    }

    /** The deepest pressable item at [point], later (upper) items first. */
    private fun hit(node: SemanticsNode, point: Offset): SemanticsNode? {
        for (child in node.children.asReversed()) {
            hit(child, point)?.let { return it }
        }
        val config = node.config
        val pressable = config.getOrNull(SemanticsActions.OnClick)?.action != null &&
            !config.contains(SemanticsProperties.Disabled)
        return node.takeIf { pressable && it.boundsInWindow.contains(point) }
    }

    private fun composeRoots(view: View): List<RootForTest> {
        val found = mutableListOf<RootForTest>()
        fun walk(v: View) {
            if (!v.isShown) return
            if (v is RootForTest) { found += v; return }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(view)
        return found
    }

    companion object {
        private const val LONG_PRESS_MS = 500L

        fun isTouchDevice(context: Context): Boolean =
            !context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)

        /**
         * For a dialog's own window (Compose dialogs are separate windows the activity
         * doesn't see): wraps its touch handling once.
         */
        fun attachTo(window: Window, context: Context) {
            if (!isTouchDevice(context)) return
            val current = window.callback ?: return
            if (current is TapCallback) return
            window.callback = TapCallback(current, window, CleanStreamTouchTaps(context))
        }
    }

    private class TapCallback(
        private val base: Window.Callback,
        private val window: Window,
        private val taps: CleanStreamTouchTaps,
    ) : Window.Callback by base {
        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            if (taps.onTouch(window.decorView, event)) {
                val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
                base.dispatchTouchEvent(cancel)
                cancel.recycle()
                return true
            }
            return base.dispatchTouchEvent(event)
        }
    }
}
