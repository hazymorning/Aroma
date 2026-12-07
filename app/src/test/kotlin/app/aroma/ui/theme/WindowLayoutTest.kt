package app.aroma.ui.theme

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The window, not the device, decides where the tabs stand and how many columns a page gets. */
class WindowLayoutTest {
    @Test
    fun `widths fall into Material's classes at its thresholds`() {
        assertEquals(WindowWidth.Compact, WindowWidth.of(599.dp))
        assertEquals(WindowWidth.Medium, WindowWidth.of(600.dp))
        assertEquals(WindowWidth.Medium, WindowWidth.of(839.dp))
        assertEquals(WindowWidth.Expanded, WindowWidth.of(840.dp))
        assertEquals(WindowWidth.Expanded, WindowWidth.of(1199.dp))
        assertEquals(WindowWidth.Large, WindowWidth.of(1200.dp))
        assertEquals(WindowWidth.Large, WindowWidth.of(1599.dp))
        assertEquals(WindowWidth.ExtraLarge, WindowWidth.of(1600.dp))
    }

    @Test
    fun `a phone held upright keeps the tab bar and its bars across the bottom`() {
        val phone = WindowLayout.of(411.dp, 891.dp)
        assertFalse(phone.tabsAtSide)
        assertFalse(phone.floatingActions)
        assertFalse(phone.twoPanes)
    }

    @Test
    fun `a phone held sideways gets the tabs at the side and two panes, but no list beside its detail`() {
        val phone = WindowLayout.of(891.dp, 411.dp)
        assertTrue(phone.shortHeight)
        assertTrue(phone.tabsAtSide)
        assertTrue(phone.floatingActions)
        assertTrue(phone.twoPanes)
        assertFalse(phone.listBesideDetail)
        assertFalse(phone.wide)
    }

    @Test
    fun `a tablet held upright gets the tabs at the side and keeps one column`() {
        val tablet = WindowLayout.of(800.dp, 1280.dp)
        assertTrue(tablet.tabsAtSide)
        assertTrue(tablet.floatingActions)
        assertFalse(tablet.twoPanes)
    }

    @Test
    fun `a tablet held sideways shows lists beside their detail and the whole week`() {
        val small = WindowLayout.of(1024.dp, 768.dp)
        assertTrue(small.listBesideDetail)
        assertFalse(small.wide)
        val large = WindowLayout.of(1280.dp, 800.dp)
        assertTrue(large.listBesideDetail)
        assertTrue(large.wide)
    }

    @Test
    fun `a narrow window keeps its bars across the bottom, however short`() {
        val split = WindowLayout.of(457.dp, 411.dp)
        assertTrue(split.shortHeight)
        assertFalse(split.tabsAtSide)
        assertFalse(split.floatingActions)
    }

    @Test
    fun `height counts as short below 480 dp`() {
        assertTrue(WindowLayout.of(1000.dp, 479.dp).shortHeight)
        assertFalse(WindowLayout.of(1000.dp, 480.dp).shortHeight)
    }
}
