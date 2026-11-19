package com.barohelp.app.ai

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** 사례 입력 → 프롬프트 변환. 모델 없이 돈다. */
@RunWith(AndroidJUnit4::class)
class ScreenReasoningPromptTest {
    private val case = JSONObject(
        """
        {"schemaVersion":1,"caseId":"c1",
         "goal":{"task":"reserve","conditions":{"departureStation":"서울","passengers":{"adult":1}}},
         "screen":{"observationId":"v1","truncated":true,"ocr":"ok",
           "elements":[
             {"id":"e1","kind":"input","label":"역 이름"},
             {"id":"e2","kind":"button","label":"열차 \"조회\"","enabled":false},
             {"id":"e3","kind":"button","label":"KTX 049","ocrLabel":"15:45\n부산","selected":true},
             {"id":"e4","kind":"scroll","label":""}],
           "texts":[{"text":"승차권 예매","source":"a11y"},{"text":"예약 가능","source":"ocr"}]},
         "history":[{"sent":"click e3","label":"KTX 049","result":"unknown"}]}
        """,
    )

    @Test
    fun inputA_listsElementsWithoutHistory() {
        val message = ScreenReasoningPrompt.userMessage(case, "A")
        assertEquals(
            """
            목표: reserve {"departureStation":"서울","passengers":{"adult":1}}
            화면: OCR ok, 목록이 잘림
            요소:
            e1 input "역 이름"
            e2 button "열차 \"조회\"" 비활성
            e3 button "KTX 049" ocr="15:45 부산" 선택됨
            e4 scroll ""
            글자:
            - 승차권 예매
            - 예약 가능 (ocr)
            """.trimIndent(),
            message,
        )
    }

    @Test
    fun inputB_addsHistory() {
        val message = ScreenReasoningPrompt.userMessage(case, "B")
        assertTrue(message.endsWith("최근 진행(최근 것부터):\n- click e3 → \"KTX 049\" unknown"))
    }

    @Test
    fun inputB_withoutHistory_equalsA() {
        val noHistory = JSONObject(case.toString()).apply { remove("history") }
        assertEquals(ScreenReasoningPrompt.userMessage(noHistory, "A"), ScreenReasoningPrompt.userMessage(noHistory, "B"))
        assertFalse(ScreenReasoningPrompt.userMessage(noHistory, "B").contains("최근 진행"))
    }

    @Test
    fun systemInstruction_listsEveryCommand() {
        // docs/plan/screen-reasoning-io.md 3절의 명령 9종. sr-v2는 명령 뒤에 설명이 붙는다.
        val commands = listOf("click <id>", "type <id> departureStation", "type <id> arrivalStation", "scroll <id> up|down|left|right",
            "back", "wait", "reread", "ask-user", "handoff", "done")
        val v1 = ScreenReasoningPrompt.systemInstruction("sr-v1").lines()
        commands.forEach { assertTrue(it, v1.contains(it)) }
        val v2 = ScreenReasoningPrompt.systemInstruction("sr-v2")
        commands.forEach { assertTrue(it, v2.contains(it)) }
    }

    @Test
    fun v2_endsWithAnswerCue_v1_doesNot() {
        assertTrue(ScreenReasoningPrompt.userMessage(case, "A", "sr-v2").endsWith("\n답:"))
        assertFalse(ScreenReasoningPrompt.userMessage(case, "A", "sr-v1").contains("답:"))
    }
}
