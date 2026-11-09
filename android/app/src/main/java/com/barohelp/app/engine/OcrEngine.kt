package com.barohelp.app.engine

import android.graphics.Bitmap
import com.barohelp.app.accessibility.ScreenBounds

/** 글자·좌표만 반환한다. 캡처·화면 연결·검증·강조·실행은 앱이 맡는다. */
interface OcrEngine {
    /**
     * 인식 결과 없음은 성공+빈 목록, 처리 실패는 Failure, 취소는 코루틴 취소다.
     * 앱은 완료/취소 반환까지 이미지를 유지한다. 엔진은 입력을 recycle하지 않고
     * 완료/취소 반환 뒤 입력에 접근하지 않는다.
     */
    suspend fun recognize(request: OcrRequest): EngineResult<OcrResult>
}

data class OcrRequest(
    val frameId: Long,
    /** 앱이 회전을 적용한 정방향 이미지. */
    val image: Bitmap,
)

data class OcrResult(
    /** 입력 식별자를 그대로 반환한다. 최신 화면에 적용할지는 앱이 검사한다. */
    val frameId: Long,
    val lines: List<OcrLine>,
)

data class OcrLine(
    val text: String,
    /**
     * 입력 이미지 왼쪽 위 원점의 픽셀 영역. 축소/자르기 후에는 원래 입력 좌표로 복원한다.
     * 0 <= left < right <= width, 0 <= top < bottom <= height. 좌표 없는 결과는 제외한다.
     * 실제 화면 좌표로 변환하는 것은 앱의 책임이다.
     */
    val bounds: ScreenBounds,
)
