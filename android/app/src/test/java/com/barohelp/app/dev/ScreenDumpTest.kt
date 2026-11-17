package com.barohelp.app.dev

import com.barohelp.app.accessibility.ObservedNode
import com.barohelp.app.accessibility.ScreenBounds
import com.barohelp.app.accessibility.ScreenObservation
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ScreenDumpTest {
    @get:Rule val temp = TemporaryFolder()

    private val observation = ScreenObservation(
        version = 7,
        packageName = "com.korail.talk",
        nodes = listOf(
            ObservedNode("출발 \"서울\"", null, clickable = true, enabled = true, bounds = ScreenBounds(0, 100, 540, 200), resourceId = "com.korail.talk:id/dep"),
            ObservedNode(null, "조회\\하기\n", clickable = true, enabled = false, bounds = ScreenBounds(0, 900, 1080, 1000), checked = true),
        ),
        windowId = 3,
        windowBounds = ScreenBounds(0, 0, 1080, 2400),
    )

    @Test fun `관찰값을 가공 없이 한 파일에 남기고 특수문자를 이스케이프한다`() {
        val dir = temp.newFolder("screen-dumps")
        val file = ScreenDump.write(dir, observation, truncated = true, wallMillis = 0)
        assertTrue(file.name.startsWith("screen-") && file.name.endsWith("-v7.json"))
        val text = file.readText()
        assertTrue(text.contains("\"observationVersion\": 7,"))
        assertTrue(text.contains("\"packageName\": \"com.korail.talk\","))
        assertTrue(text.contains("\"windowBounds\": [0, 0, 1080, 2400],"))
        assertTrue(text.contains("\"truncated\": true,"))
        assertTrue(text.contains("\"nodeCount\": 2,"))
        assertTrue(text.contains("{\"i\": 0, \"text\": \"출발 \\\"서울\\\"\", \"clickable\": true, \"enabled\": true, \"checked\": false, \"editable\": false, \"scrollable\": false, \"resourceId\": \"com.korail.talk:id/dep\", \"bounds\": [0, 100, 540, 200]}"))
        assertTrue(text.contains("{\"i\": 1, \"description\": \"조회\\\\하기\\u000a\", \"clickable\": true, \"enabled\": false, \"checked\": true,"))
        assertFalse(text.contains("\"resourceId\": null"))
        val input = java.io.File(dir, file.name.removeSuffix(".json") + "-input.json").readText()
        assertTrue(input.contains("\"observationId\": \"v7\","))
        assertTrue(input.contains("{\"id\": \"e1\", \"kind\": \"button\", \"label\": \"출발 \\\"서울\\\"\"}"))
        assertTrue(input.contains("\"label\": \"조회\\\\하기\", \"enabled\": false, \"selected\": true}"))
    }

    @Test fun `노드가 없으면 빈 배열로 남긴다`() {
        val text = ScreenDump.json(observation.copy(nodes = emptyList()), truncated = false, wallMillis = 0)
        assertTrue(text.contains("\"nodes\": []"))
        assertTrue(text.contains("\"truncated\": false,"))
    }
}
