package com.barohelp.app.speech

/** androidTest에서만 호출하는 개발용 JNI. 원문은 메모리에서만 비교한다. */
internal object SttContentProbe {
    const val NO_FALLBACK_ID = "greedy-no-fallback-v1"
    const val RAIL_PROMPT_ID = "rail-vocab-v1"
    const val RAIL_PROMPT = "열차, 기차표, 출발역, 도착역, 서울, 부산, 용산, 광주송정, 서대전, 동대구, 대전, 수원, 오전, 오후, 이전, 이후, 내일, 모레"
    const val TICKET_PROMPT_ID = "ticket-vocab-v1"
    private const val TICKET_PROMPT = "승차권, 기차표, 예약, 결제, 취소, 환불, 반환, 티켓"

    external fun decode(path: String, samples: FloatArray, beam: Boolean, prompt: String? = null,
        noFallback: Boolean = false): ByteArray?

    fun comparisonModes(comparison: String, candidateFirst: Boolean): List<String> {
        require(comparison == "beam5" || comparison == RAIL_PROMPT_ID ||
            comparison == TICKET_PROMPT_ID || comparison == NO_FALLBACK_ID)
        return if (candidateFirst) listOf(comparison, "greedy") else listOf("greedy", comparison)
    }

    fun promptFor(mode: String): String? = when (mode) {
        "greedy", "beam5", NO_FALLBACK_ID -> null
        RAIL_PROMPT_ID -> RAIL_PROMPT
        TICKET_PROMPT_ID -> TICKET_PROMPT
        else -> throw IllegalArgumentException("알 수 없는 평가 모드")
    }

    fun validateInput(inputKind: String, accepted: List<String>) {
        require(inputKind == "speech" || inputKind == "silence")
        if (inputKind == "silence") require(accepted.isEmpty())
        else require(accepted.isNotEmpty() && accepted.none { it.isBlank() })
    }

    fun normalized(text: String): String = text.replace(Regex("\\s+"), "")
        .trimEnd('.', '!', '?', '。', '！', '？')

    fun matches(text: String, accepted: List<String>): Boolean {
        require(accepted.isNotEmpty() && accepted.none { it.isBlank() })
        val candidate = normalized(text)
        return candidate.isNotEmpty() && accepted.any { normalized(it) == candidate }
    }
}
