package com.barohelp.app.speech

/** androidTest에서만 호출하는 개발용 JNI. 원문은 메모리에서만 비교한다. */
internal object SttContentProbe {
    external fun decode(path: String, samples: FloatArray, beam: Boolean): ByteArray?

    fun normalized(text: String): String = text.replace(Regex("\\s+"), "")
        .trimEnd('.', '!', '?', '。', '！', '？')

    fun matches(text: String, accepted: List<String>): Boolean {
        require(accepted.isNotEmpty() && accepted.none { it.isBlank() })
        val candidate = normalized(text)
        return candidate.isNotEmpty() && accepted.any { normalized(it) == candidate }
    }
}
