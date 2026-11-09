package com.barohelp.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import android.app.UiAutomation
import android.content.Intent
import androidx.test.filters.SdkSuppress
import com.barohelp.app.dev.TestTargetActivity
import androidx.test.platform.app.InstrumentationRegistry
import com.barohelp.app.korail.KorailFlowRules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** -e korailProbe true 로만 실행한다. 화면 내용/이미지를 로그나 파일로 내보내지 않는다. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 30)
class KorailDeviceProbeTest {
    @Test fun 본_앱_접근성의_허용_창_관찰과_오버레이_제외_캡처를_확인한다() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("korailProbe") == "true")
        InstrumentationRegistry.getInstrumentation().getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as BaroHelpApplication
        val ownScreen = InstrumentationRegistry.getArguments().getString("ownScreenProbe") == "true"
        if (ownScreen) {
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                app.startActivity(Intent(app, TestTargetActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
        val screen = app.container.screenGateway
        withTimeout(8_000) { screen.connected.first { it } }
        if (ownScreen) withTimeout(8_000) { screen.observation.first { it?.hasText("개발용 테스트 화면") == true } }
        withContext(Dispatchers.Main) {
            app.container.appForeground.value = false
            screen.refresh()
            val base = screen.observation.value
            assertNotNull("코레일톡 전면 창이 필요함", base)
            assertEquals(if (ownScreen) app.packageName else KorailFlowRules.PACKAGE, base!!.packageName)
            assertTrue(base.windowBounds.width > 0 && base.windowBounds.height > 0)
            assertTrue(base.nodes.any { it.clickable && it.enabled })
            // 대체 OCR은 성공+빈 줄을 반환한다. 캡처와 이미지 수명만 검증하며 인식 성능 증거가 아니다.
            val captured = screen.readOcr(base)
            assertNotNull("창 캡처/프레임 연결 실패", captured.ocr)
            assertEquals(base.version, captured.version)
            assertTrue(captured.ocr!!.nodes.isEmpty())
            assertTrue("현재 창의 지문 재확인 실패", screen.refreshVisual(base))
            assertEquals("정지 화면은 버전이 바뀌지 않아야 함", base.version, screen.observation.value?.version)
        }
    }
}
