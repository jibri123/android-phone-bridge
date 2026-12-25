package io.github.hsd221.phonebridge

import android.content.Context
import android.graphics.Rect
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityWindowInfo

/**
 * The collapsed status bar is always on screen, so it alone is exempt from the per-app window check.
 * The notification shade and quick settings are taller or active, and stay denied like any other app.
 */
internal object StatusBarStrip {
    private const val OWNER = "com.android.systemui"
    fun matches(owner: String, type: Int, active: Boolean, focused: Boolean, top: Int, bottom: Int, barHeight: Int): Boolean =
        barHeight > 0 && owner == OWNER && type == AccessibilityWindowInfo.TYPE_SYSTEM && !active && !focused && top == 0 && bottom <= barHeight
    /**
     * With a keyboard open, gesture navigation also shows a thin bar at the bottom. Touches there stay
     * allowed: swiping up from it is how an app is sent to the background.
     */
    fun matchesNavigation(owner: String, type: Int, active: Boolean, focused: Boolean, top: Int, bottom: Int, displayHeight: Int, maxHeight: Int): Boolean =
        maxHeight > 0 && owner == OWNER && type == AccessibilityWindowInfo.TYPE_SYSTEM && !active && !focused &&
            bottom == displayHeight && top >= displayHeight - maxHeight
    /**
     * The system draws a small touchable window over the camera cutout. In portrait it lies inside the status
     * bar, but in landscape it moves to a side edge. Exempt it only when it fits inside a real cutout.
     */
    fun matchesCutout(owner: String, type: Int, active: Boolean, focused: Boolean, area: IntArray, cutouts: List<IntArray>): Boolean =
        owner == OWNER && type == AccessibilityWindowInfo.TYPE_SYSTEM && !active && !focused && area[0] < area[2] && area[1] < area[3] &&
            cutouts.any { it[0] <= area[0] && it[1] <= area[1] && it[2] >= area[2] && it[3] >= area[3] }
    fun edges(rect: Rect) = intArrayOf(rect.left, rect.top, rect.right, rect.bottom)
    /** Touches may not land on the status bar strip: a swipe from it would open the shade. */
    fun contains(y: Int, barHeight: Int) = y < barHeight
    fun navigationMaxHeight(context: Context): Int = (48 * context.resources.displayMetrics.density + .5f).toInt()
    fun height(context: Context): Int = context.getSystemService(WindowManager::class.java).currentWindowMetrics.windowInsets
        .getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top
}
