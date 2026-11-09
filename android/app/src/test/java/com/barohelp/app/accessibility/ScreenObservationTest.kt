package com.barohelp.app.accessibility

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScreenObservationTest {
    private val area = ScreenBounds(0, 0, 10, 10)

    private fun observe(vararg nodes: ObservedNode) = ScreenObservation(1, "test", nodes.toList())

    @Test
    fun `글자와 설명이 같은 영역을 가리키면 대상 하나로 찾는다`() {
        val text = ObservedNode("부산", null, clickable = true, enabled = true, area)
        val description = ObservedNode(null, "부산", clickable = true, enabled = true, area)
        assertEquals(text, observe(text, description).findUnique(TargetRef("부산")))
    }

    @Test
    fun `같은 이름의 다른 영역이 있으면 고르지 않는다`() {
        val first = ObservedNode("부산", null, clickable = true, enabled = true, area)
        val second = first.copy(bounds = ScreenBounds(0, 20, 10, 30))
        assertNull(observe(first, second).findUnique(TargetRef("부산")))
    }

    @Test
    fun `누를 수 없거나 비활성인 글자는 대상이 아니다`() {
        val plain = ObservedNode("부산", null, clickable = false, enabled = true, area)
        val disabled = ObservedNode("부산", null, clickable = true, enabled = false, area)
        assertNull(observe(plain).findUnique(TargetRef("부산")))
        assertNull(observe(disabled).findUnique(TargetRef("부산")))
    }
    @Test
    fun `전환 중 설명만 있는 비조작 노드는 완성된 화면이 아니다`() {
        val shell = ObservedNode(null, "화면 설명", false, true, area)
        org.junit.Assert.assertTrue(isTransitionPlaceholder(listOf(shell)))
        org.junit.Assert.assertFalse(isTransitionPlaceholder(listOf(shell.copy(text = "안내 문구"))))
        org.junit.Assert.assertFalse(isTransitionPlaceholder(listOf(shell.copy(clickable = true))))
        org.junit.Assert.assertFalse(isTransitionPlaceholder(listOf(shell.copy(editable = true))))
        org.junit.Assert.assertFalse(isTransitionPlaceholder(listOf(shell.copy(scrollable = true))))
        org.junit.Assert.assertFalse(isTransitionPlaceholder(listOf(shell.copy(checked = true))))
        org.junit.Assert.assertFalse(isTransitionPlaceholder(listOf(shell, shell)))
    }

}
