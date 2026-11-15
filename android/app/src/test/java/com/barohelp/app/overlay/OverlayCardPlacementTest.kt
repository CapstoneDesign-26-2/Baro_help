package com.barohelp.app.overlay

import com.barohelp.app.accessibility.ScreenBounds
import org.junit.Assert.*
import org.junit.Test

class OverlayCardPlacementTest {
    private val area = ScreenBounds(0, 40, 2304, 1360)

    @Test fun bottomButtonKeepsTopLeftTabsAccessible() {
        val target = ScreenBounds(1152, 1258, 2269, 1342)
        val card = cardPlacement(area, 980, 450, target, null)
        assertTrue(card.left > 440)
        assertTrue(card.bottom <= target.top)
        assertTrue(area.contains(card))
    }

    @Test fun userPositionSurvivesContentChangesUnlessItCoversTarget() {
        val target = ScreenBounds(1700, 1258, 2269, 1342)
        val moved = cardPlacement(area, 980, 450, target, 200 to 500)
        assertEquals(200, moved.left)
        assertEquals(500, moved.top)
        assertEquals(moved, cardPlacement(area, 980, 450, null, 200 to 500))
        val resized = cardPlacement(area, 980, 700, target, 200 to 900)
        assertTrue(area.contains(resized))
        assertTrue(resized.right <= target.left || resized.bottom <= target.top)
    }

    @Test fun draggedCardIsClampedInsidePortraitAndRotatedArea() {
        val portrait = ScreenBounds(0, 40, 1440, 2240)
        val card = cardPlacement(portrait, 980, 500, null, -900 to 4000)
        assertTrue(portrait.contains(card))
        assertEquals(0, card.left)
        assertEquals(portrait.bottom, card.bottom)
        assertTrue(area.contains(cardPlacement(area, 980, 500, null, card.left to card.top)))
    }

    @Test fun fullWidthCardStillAvoidsTopTarget() {
        val portrait = ScreenBounds(0, 40, 700, 1400)
        val target = ScreenBounds(20, 70, 650, 170)
        val card = cardPlacement(portrait, 980, 400, target, 0 to 40)
        assertEquals(700, card.width)
        assertTrue(card.top >= target.bottom)
    }
}
