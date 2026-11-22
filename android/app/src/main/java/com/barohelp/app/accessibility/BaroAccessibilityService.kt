package com.barohelp.app.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import com.barohelp.app.BaroHelpApplication
import com.barohelp.app.MainActivity
import com.barohelp.app.overlay.OverlayController
import com.barohelp.app.session.HelpSessionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** 서비스 연결·이벤트·오버레이 수명을 묶는다. 해제되면 창과 진행 중인 도움을 모두 정리한다. */
class BaroAccessibilityService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private val refreshTask = Runnable { container.screenGateway.refresh() }
    private val container get() = (application as BaroHelpApplication).container

    private var scope: CoroutineScope? = null
    private var overlay: OverlayController? = null
    private var lastRenderedState: HelpSessionState = HelpSessionState.Idle

    override fun onServiceConnected() {
        val session = container.session
        val controller = OverlayController(
            context = this,
            onHelpTapped = {
                session.begin()
                startActivity(
                    Intent(this, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        .putExtra(MainActivity.EXTRA_FROM_OVERLAY, true),
                )
            },
            onStopTapped = session::stop,
            onResultConfirmed = session::reset,
            onResumeTapped = session::resumeRecovery,
            onRecoveryBackTapped = session::goBackForRecovery,
        )
        overlay = controller
        container.screenGateway.bind(this, controller::setCaptureHidden, controller::ownWindowBounds)

        val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = serviceScope
        serviceScope.launch {
            combine(
                session.state,
                container.appForeground,
                container.screenGateway.observation.map { it != null }.distinctUntilChanged(),
            ) { state, foreground, supported -> Triple(state, foreground, supported) }
                .combine(container.floatingButtonEnabled) { observation, enabled -> observation to enabled }
                .collect { (observation, floatingEnabled) ->
                    val (state, foreground, supported) = observation
                    val reopen = !foreground && state is HelpSessionState.Question && lastRenderedState is HelpSessionState.Assisting
                    lastRenderedState = state
                    if (reopen) {
                        startActivity(Intent(this@BaroAccessibilityService, MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            .putExtra(MainActivity.EXTRA_FROM_OVERLAY, true))
                    }
                    controller.render(state, foreground, supported, floatingEnabled)
                    scheduleRefresh()
                }
        }
        serviceScope.launch {
            session.state
                .map { it is HelpSessionState.Assisting }
                .distinctUntilChanged()
                .collectLatest { assisting ->
                    while (assisting) {
                        delay(ASSIST_POLL_MILLIS)
                        container.screenGateway.refresh()
                        container.diagnostics.heartbeatIfDue()
                    }
                }
        }
        container.devTools?.hud?.let { hud ->
            // 표시 갱신만 한다. 세션 상태·음성·화면 버전에 영향을 주지 않는다.
            serviceScope.launch {
                container.diagnostics.snapshot.collectLatest { snapshot ->
                    while (true) {
                        controller.renderHud(hud(snapshot, container.diagnostics.now()))
                        if (!snapshot.active) break
                        delay(HUD_TICK_MILLIS)
                    }
                }
            }
        }
        scheduleRefresh()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        scheduleRefresh()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        overlay?.onConfigurationChanged()
        scheduleRefresh()
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        release()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        release()
        super.onDestroy()
    }

    /** 이벤트 폭주 시 최신 화면만 읽도록 합친다. */
    private fun scheduleRefresh() {
        handler.removeCallbacks(refreshTask)
        handler.postDelayed(refreshTask, REFRESH_DELAY_MILLIS)
    }

    private fun release() {
        if (overlay == null) return
        handler.removeCallbacks(refreshTask)
        scope?.cancel()
        scope = null
        overlay?.removeAll()
        overlay = null
        container.screenGateway.unbind()
    }

    private companion object {
        const val REFRESH_DELAY_MILLIS = 150L

        /** 화면이 바뀌어도 대상 앱이 이벤트를 보내지 않는 경우가 있어 도움 중에는 주기적으로 다시 읽는다. */
        const val ASSIST_POLL_MILLIS = 500L
        const val HUD_TICK_MILLIS = 500L
    }
}
