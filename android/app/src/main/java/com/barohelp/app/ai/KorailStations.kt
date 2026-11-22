package com.barohelp.app.ai

/**
 * 역 이름 확인([checkStations])에 쓰는 코레일 역 이름 목록.
 * 같은 패키지의 Java 리소스 `korail-stations.txt`에서 처음 쓸 때 한 번 읽는다. 앱과 JVM 단위 테스트가 같은 파일을 읽는다.
 * 파일은 `tools/korail-stations.mjs`가 공공데이터포털 CSV로 만든다. 출처와 거르는 규칙은 그 스크립트에 있다.
 * 발화에서 역 이름을 찾는 데만 쓴다. 예매 가능 여부나 앱의 실제 역 대조를 대신하지 않는다.
 * 파일을 읽지 못하면 빈 목록이 되어 역 확인이 해석을 바꾸지 않는다.
 */
internal object KorailStations {
    private const val RESOURCE = "korail-stations.txt"

    val names: Set<String> by lazy {
        KorailStations::class.java.getResourceAsStream(RESOURCE)?.bufferedReader(Charsets.UTF_8)?.useLines { lines ->
            lines.map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.toSet()
        } ?: emptySet()
    }
}
