package com.barohelp.app.engine

/** 안내 문장과 재생 수명만 연결한다. 엔진·음성·속도 선정은 담당 구현이 맡는다. */
interface SpeechOutputEngine {
    /**
     * 실제 재생이 끝나야 성공이다. 요청 수락은 완료가 아니다.
     * 호출 코루틴 취소는 현재 발화 중단과 대기 발화 폐기를 뜻한다.
     * 앱은 새 안내·사용자 중단·세션 종료·음성 입력 시작 시 이전 호출을 취소한다.
     */
    suspend fun speak(text: String): EngineResult<Unit>
}
