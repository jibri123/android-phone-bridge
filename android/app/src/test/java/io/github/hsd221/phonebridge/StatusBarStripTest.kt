package io.github.hsd221.phonebridge

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusBarStripTest {
    private fun strip(owner: String = "com.android.systemui", type: Int = 3, active: Boolean = false, focused: Boolean = false,
        top: Int = 0, bottom: Int = 72, bar: Int = 72) = StatusBarStrip.matches(owner, type, active, focused, top, bottom, bar)
    @Test fun onlyTheCollapsedStatusBarIsExempt() {
        assertTrue(strip())
        assertFalse("expanded shade", strip(bottom = 2280))
        assertFalse("active", strip(active = true))
        assertFalse("focused", strip(focused = true))
        assertFalse("other app overlay", strip(owner = "com.example.overlay"))
        assertFalse("application window", strip(type = 1))
        assertFalse("not at the top", strip(top = 100, bottom = 150))
        assertFalse("unknown height fails closed", strip(bar = 0))
    }
    private fun nav(owner: String = "com.android.systemui", type: Int = 3, active: Boolean = false, focused: Boolean = false,
        top: Int = 2136, bottom: Int = 2280, max: Int = 144) = StatusBarStrip.matchesNavigation(owner, type, active, focused, top, bottom, 2280, max)
    @Test fun onlyTheThinNavigationBarIsExempt() {
        assertTrue(nav())
        assertFalse("taller panel", nav(top = 2000))
        assertFalse("full screen shade", nav(top = 0))
        assertFalse("not at the bottom", nav(top = 2000, bottom = 2100))
        assertFalse("active", nav(active = true))
        assertFalse("focused", nav(focused = true))
        assertFalse("other app overlay", nav(owner = "com.example.overlay"))
        assertFalse("application window", nav(type = 1))
        assertFalse("unknown height fails closed", nav(max = 0))
    }
    private fun cutout(owner: String = "com.android.systemui", type: Int = 3, active: Boolean = false, focused: Boolean = false,
        area: IntArray = intArrayOf(0, 485, 72, 595), cutouts: List<IntArray> = listOf(intArrayOf(0, 0, 0, 0), intArrayOf(0, 485, 72, 595))) =
        StatusBarStrip.matchesCutout(owner, type, active, focused, area, cutouts)
    @Test fun onlyTheCameraCutoutWindowIsExemptInLandscape() {
        assertTrue(cutout())
        assertTrue("rotated the other way", cutout(area = intArrayOf(2208, 485, 2280, 595), cutouts = listOf(intArrayOf(2208, 485, 2280, 595))))
        assertFalse("larger than the cutout", cutout(area = intArrayOf(0, 0, 72, 1080)))
        assertFalse("full screen shade", cutout(area = intArrayOf(0, 0, 2280, 1080)))
        assertFalse("elsewhere", cutout(area = intArrayOf(900, 485, 972, 595)))
        assertFalse("empty area", cutout(area = intArrayOf(0, 0, 0, 0)))
        assertFalse("active", cutout(active = true))
        assertFalse("focused", cutout(focused = true))
        assertFalse("other app overlay", cutout(owner = "com.example.overlay"))
        assertFalse("application window", cutout(type = 1))
        assertFalse("no cutout fails closed", cutout(cutouts = emptyList()))
    }
    @Test fun touchesOnTheStripAreRejected() {
        assertTrue(StatusBarStrip.contains(0, 72)); assertTrue(StatusBarStrip.contains(71, 72)); assertFalse(StatusBarStrip.contains(72, 72))
    }
}
