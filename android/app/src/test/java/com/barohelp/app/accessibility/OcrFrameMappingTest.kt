package com.barohelp.app.accessibility

import com.barohelp.app.engine.OcrLine
import com.barohelp.app.engine.OcrResult
import org.junit.Assert.*
import org.junit.Test

class OcrFrameMappingTest {
    private val base = ScreenObservation(3, "com.korail.talk", emptyList(), 7, ScreenBounds(100, 200, 1100, 2200))
    private val result = OcrResult(42, listOf(OcrLine("KTX 024", ScreenBounds(10, 20, 100, 40))))

    @Test fun `입력 이미지 좌표를 창의 실제 위치와 배율로 변환한다`() {
        val mapped = OcrFrameMapping.map(result, 42, 500, 1000, base, base)!!
        assertEquals(ScreenBounds(120, 240, 300, 280), mapped.nodes.single().bounds)
        assertEquals(ScreenBounds(10, 20, 100, 40), result.lines.single().bounds)
    }
    @Test fun `식별자나 창 버전 회전 패키지가 다르면 전체 결과를 버린다`() {
        for (current in listOf(null, base.copy(version = 4), base.copy(windowId = 8), base.copy(packageName = "other"),
            base.copy(windowBounds = ScreenBounds(0, 0, 2000, 1000)))) {
            assertNull(OcrFrameMapping.map(result, 42, 500, 1000, base, current))
        }
        assertNull(OcrFrameMapping.map(result, 43, 500, 1000, base, base))
    }
    @Test fun `범위 밖 및 뒤집힌 영역과 크기 없는 이미지를 클릭 후보로 만들지 않는다`() {
        for (bounds in listOf(ScreenBounds(-1, 0, 20, 20), ScreenBounds(20, 0, 10, 20), ScreenBounds(0, 0, 501, 20))) {
            assertNull(OcrFrameMapping.map(OcrResult(42, listOf(OcrLine("열차", bounds))), 42, 500, 1000, base, base))
        }
        assertNull(OcrFrameMapping.map(result, 42, 0, 1000, base, base))
    }
}
