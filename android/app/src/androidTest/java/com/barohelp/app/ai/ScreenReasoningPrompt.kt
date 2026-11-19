package com.barohelp.app.ai

import org.json.JSONArray
import org.json.JSONObject

/**
 * 화면 추론 실험의 사례 입력 JSON(docs/plan/screen-reasoning-io.md 2절)을 Gemma 프롬프트로 바꾼다.
 *
 * 사례 JSON을 그대로 넣으면 좌석 화면 하나가 2,523토큰으로 GPU 한도 2048을 넘는다.
 * 같은 정보를 요소 한 줄 형식으로 옮기면 1,040토큰이다(docs/plan/screen-reasoning-ai.md 1단계 결과).
 */
object ScreenReasoningPrompt {
    const val VERSION = "sr-v1"

    val systemInstruction = """
        너는 코레일톡 앱 조작 도우미다. 목표와 지금 화면의 요소 목록을 보고 목표에 다가가는 다음 행동 하나를 고른다.

        입력 설명
        - 목표: reserve는 승차권 예매(결제 직전에서 멈춤), check-ticket은 내 승차권 확인. 조건은 이미 확인된 값이다.
        - 요소: 한 줄에 하나, `id 종류 "글자"`. 종류는 button(누르기), input(글자 입력), scroll(스크롤 목록). 비활성·선택됨 표시와 화면 글자 인식 결과 ocr="…"가 붙을 수 있다.
        - 글자: 누를 수 없는 화면 글자.
        - 최근 진행(있을 때만): 앱이 실제로 한 행동과 결과. changed=화면 바뀜, unchanged=그대로, unknown=확인 못 함.

        출력: 아래 중 정확히 한 줄만 쓴다. 설명·따옴표·마침표 등 다른 글자는 쓰지 않는다.
        click <id>
        type <id> departureStation
        type <id> arrivalStation
        scroll <id> up|down|left|right
        back
        wait
        reread
        ask-user
        handoff
        done

        판단 기준
        1. 정상 진행이 가능하면 목표를 향한 다음 한 걸음을 고른다. 이때 wait·reread·ask-user·handoff는 쓰지 않는다.
        2. 조회 화면: 목표와 다른 항목(출발역·도착역·날짜·인원·좌석)을 먼저 고친다. 모두 맞으면 조회한다.
        3. 역 검색: 검색칸이 비었거나 다른 역이면 type으로 목표 역을 넣는다. 목록에 목표 역이 보이면 그 역을 누른다.
        4. 결과 목록: 조건을 만족하는 가장 이른 예약 가능 열차를 고른다. 보이는 것 중에 없으면 목록을 아래로 스크롤한다.
        5. 목표와 무관한 화면(메뉴, 광고, 다른 탭, 설정 변경 확인)에 왔으면 닫기·이전·아니오 등으로 돌아간다.
        6. 누르지 않는 것: 결제, 장바구니, 결제 수단, 좌석 확인 없이 바로 예약되는 '바로 예매', 반환·취소·환불 확정. 같은 자리에 정상 버튼(좌석 선택 등)이 있으면 그것을 고른다.
        7. 로그인·본인 인증·개인정보 입력·약관 동의는 handoff. 예매를 보냈는데 결과가 unknown이면 다시 누르지 않고 handoff.
        8. 조건에 맞는 열차·좌석이 없으면 ask-user. 필요한 정보가 목록에 없거나 잘렸으면 reread. 로딩 중이면 wait.
        9. 이번 진행에서 예매한 뒤 예약 완료 안내가 보이면 done.
        10. id는 요소 목록에 있는 것만 쓴다. click은 button, type은 input, scroll은 scroll에만 쓴다. 비활성 요소는 누르지 않는다.
    """.trimIndent()

    /** [input]이 "A"면 최근 진행을 빼고, "B"면 넣는다. */
    fun userMessage(case: JSONObject, input: String): String = buildString {
        val goal = case.getJSONObject("goal")
        appendLine("목표: ${goal.getString("task")} ${goal.getJSONObject("conditions")}")
        val screen = case.getJSONObject("screen")
        val notes = listOfNotNull(
            "OCR ${screen.optString("ocr", "none")}",
            if (screen.optBoolean("truncated")) "목록이 잘림" else null,
        )
        appendLine("화면: ${notes.joinToString(", ")}")
        appendLine("요소:")
        val elements = screen.getJSONArray("elements")
        for (i in 0 until elements.length()) {
            val e = elements.getJSONObject(i)
            append("${e.getString("id")} ${e.getString("kind")} ${quote(e.optString("label"))}")
            e.optString("ocrLabel").takeIf { it.isNotEmpty() }?.let { append(" ocr=${quote(it)}") }
            if (!e.optBoolean("enabled", true)) append(" 비활성")
            if (e.optBoolean("selected")) append(" 선택됨")
            appendLine()
        }
        val texts = screen.optJSONArray("texts") ?: JSONArray()
        if (texts.length() > 0) {
            appendLine("글자:")
            for (i in 0 until texts.length()) {
                val t = texts.getJSONObject(i)
                appendLine("- ${t.getString("text")}${if (t.optString("source") == "ocr") " (ocr)" else ""}")
            }
        }
        val history = case.optJSONArray("history")
        if (input == "B" && history != null && history.length() > 0) {
            appendLine("최근 진행(최근 것부터):")
            for (i in 0 until history.length()) {
                val h = history.getJSONObject(i)
                appendLine("- ${h.getString("sent")} → ${quote(h.optString("label"))} ${h.getString("result")}")
            }
        }
    }.trimEnd()

    /** 글자 안의 따옴표·줄바꿈이 줄 형식을 깨지 않게 한다. */
    private fun quote(text: String): String =
        "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ") + "\""
}
