package com.barohelp.app.engine

/** 교체 가능한 엔진의 공통 결과. 취소는 값이 아니라 코루틴 취소로 전달한다. */
sealed interface EngineResult<out T> {
    data class Success<T>(val value: T) : EngineResult<T>
    data class Failure(val error: EngineError) : EngineResult<Nothing>
}

enum class EngineError {
    /** 이 빌드나 기기에서 엔진을 쓸 수 없다. */
    NOT_AVAILABLE,

    /** 엔진이 정해진 시간 안에 응답하지 않았다. */
    TIMEOUT,

    /** 엔진이 처리에 실패했다. */
    FAILED,
}
