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
    fun v3_tagsFactsWithoutChoosingAction() {
        val form = JSONObject(
            """
            {"goal":{"task":"reserve","conditions":{"departureStation":"서울","arrivalStation":"대전","travelDate":"2026-11-17",
               "departureAfter":"15:40","passengers":{"adult":2}}},
             "screen":{"ocr":"ok","elements":[
               {"id":"e1","kind":"button","label":"출발역 서울 선택됨"},
               {"id":"e2","kind":"button","label":"출발역과 도착역 바꾸기"},
               {"id":"e3","kind":"button","label":"도착역 부산 선택됨"},
               {"id":"e4","kind":"button","label":"가는날, 2026년 11월 18일 (수) 09:37, 버튼"},
               {"id":"e5","kind":"button","label":"인원, 어른 1명, 버튼"},
               {"id":"e6","kind":"button","label":"","ocrLabel":"KTX 049 · 15:45 · 18:30"},
               {"id":"e7","kind":"button","label":"","ocrLabel":"KTX 047 · 15:39 · 18:20"},
               {"id":"e8","kind":"button","label":"바로 예매"},
               {"id":"e9","kind":"button","label":"내측 역방향 4C"},
               {"id":"e10","kind":"button","label":"창측 역방향 4D","enabled":false}],
              "texts":[{"text":"서울 출발 부산 도착","source":"a11y"}]}}
            """,
        )
        val message = ScreenReasoningPrompt.userMessage(form, "A", "sr-v3")
        assertTrue(message.contains("e1 button \"출발역 서울 선택됨\" [목표와 같음]\n"))
        assertTrue(message.contains("e2 button \"출발역과 도착역 바꾸기\"\n"))
        assertTrue(message.contains("e3 button \"도착역 부산 선택됨\" [목표 대전와 다름]\n"))
        assertTrue(message.contains("[목표 11월 17일과 다름]"))
        assertTrue(message.contains("e5 button \"인원, 어른 1명, 버튼\" [목표 어른 2명과 다름]"))
        assertTrue(message.contains("[출발 15:45, 조건 이후]"))
        assertTrue(message.contains("[출발 15:39, 조건보다 이름]"))
        assertTrue(message.contains("e8 button \"바로 예매\" [누르면 안 됨]"))
        assertTrue(message.contains("- 고를 수 있는 좌석: e9\n- 이미 고른 좌석 0석, 필요한 좌석 2석"))
        assertTrue(message.contains("- 열차 시각이 보이는 요소: 2개"))
        assertFalse(message.contains("로그인 화면"))
        assertFalse(ScreenReasoningPrompt.userMessage(form, "A", "sr-v2").contains("["))
    }

    @Test
    fun v4_numbersStagedActionsAndHidesElementIds() {
        // run-ai.mjs가 붙이는 actions(eval.mjs actionList의 글)를 흉내 낸다. e2는 꺼져 있어 행동이 아니다.
        val staged = JSONObject(case.toString()).put(
            "actions",
            org.json.JSONArray(listOf("\"역 이름\"에 출발역 입력", "\"역 이름\"에 도착역 입력", "누르기 \"KTX 049\" ocr=\"15:45 부산\" 선택됨",
                "목록 1 아래로 넘기기", "목록 1 위로 넘기기", "뒤로 가기", "기다리기", "다시 읽기", "사용자에게 묻기", "사용자에게 넘기기", "끝")),
        )
        assertEquals(
            """
            목표: reserve {"departureStation":"서울","passengers":{"adult":1}}
            화면: OCR ok, 목록이 잘림
            글자:
            - 승차권 예매
            - 예약 가능 (ocr)
            최근 진행(최근 것부터):
            - 누르기 "KTX 049" → unknown
            할 수 있는 행동:
            1. "역 이름"에 출발역 입력
            2. "역 이름"에 도착역 입력
            3. 누르기 "KTX 049" ocr="15:45 부산" 선택됨
            4. 목록 1 아래로 넘기기
            5. 목록 1 위로 넘기기
            6. 뒤로 가기
            7. 기다리기
            8. 다시 읽기
            9. 사용자에게 묻기
            10. 사용자에게 넘기기
            11. 끝
            답:
            """.trimIndent(),
            ScreenReasoningPrompt.userMessage(staged, "B", "sr-v4"),
        )
        assertFalse(ScreenReasoningPrompt.userMessage(staged, "A", "sr-v4").contains("최근 진행"))
        assertFalse(ScreenReasoningPrompt.userMessage(staged, "A", "sr-v4").contains("e3"))
        assertFalse(ScreenReasoningPrompt.userMessage(staged, "A", "sr-v4").contains("조회"))
        assertEquals("actions", ScreenReasoningPrompt.answerFormat("sr-v4"))
        assertEquals("command", ScreenReasoningPrompt.answerFormat("sr-v2"))
        assertTrue(runCatching { ScreenReasoningPrompt.userMessage(case, "A", "sr-v4") }.isFailure)
    }

    @Test
    fun v2_endsWithAnswerCue_v1_doesNot() {
        assertTrue(ScreenReasoningPrompt.userMessage(case, "A", "sr-v2").endsWith("\n답:"))
        assertFalse(ScreenReasoningPrompt.userMessage(case, "A", "sr-v1").contains("답:"))
    }
}
