package com.barohelp.app.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.barohelp.app.AppContainer
import com.barohelp.app.DevScenario
import com.barohelp.app.model.HelpMode
import com.barohelp.app.session.HelpSessionState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 화면 전용 상태(입력 중인 글, 설정 화면 여부)만 보관한다. 세션 상태는 컨트롤러가 소유한다. */
class HelpViewModel(container: AppContainer) : ViewModel() {
    private val session = container.session
    private val devTools = container.devTools

    val sessionState: StateFlow<HelpSessionState> = session.state
    val serviceConnected: StateFlow<Boolean> = container.screenGateway.connected
    val devScenario: StateFlow<DevScenario>? = devTools?.scenario
    val isDevBuild: Boolean = devTools != null

    private val _draft = MutableStateFlow("")
    val draft: StateFlow<String> = _draft.asStateFlow()

    private val _showSettings = MutableStateFlow(false)
    val showSettings: StateFlow<Boolean> = _showSettings.asStateFlow()

    init {
        // 세션이 어느 경로로 끝나든 지난 요청 글을 다음 세션에 남기지 않는다.
        viewModelScope.launch {
            session.state.collect { state ->
                if (state is HelpSessionState.Idle || state is HelpSessionState.Finished) _draft.value = ""
            }
        }
    }

    fun setDraft(text: String) {
        _draft.value = text
    }

    fun setShowSettings(show: Boolean) {
        _showSettings.value = show
    }

    fun begin() = session.begin()
    fun submitDraft() = session.submitText(_draft.value)
    fun submitExample(text: String) = session.submitText(text)
    fun startVoice() = session.startVoice()
    fun finishVoice() = session.finishVoice()
    fun cancelVoice() = session.cancelVoice()
    fun answerQuestion(option: String) = session.answerQuestion(option)
    fun confirmGoal(confirmed: Boolean) = session.confirmGoal(confirmed)
    fun confirmPlan(confirmed: Boolean) = session.confirmPlan(confirmed)
    fun stop() = session.stop()
    fun reset() = session.reset()

    /** 패널을 닫아 진행 중인 요청을 조용히 버린다. */
    fun close() {
        session.stop()
        session.reset()
    }

    /** 도움을 시작했으면 참을 돌려준다. 개발 빌드는 테스트 화면을 연다. */
    fun chooseMode(mode: HelpMode, context: Context): Boolean {
        session.chooseMode(mode)
        if (session.state.value !is HelpSessionState.Assisting) return false
        devTools?.openTestTarget?.invoke(context)
        return true
    }

    fun openTestTarget(context: Context) {
        devTools?.openTestTarget?.invoke(context)
    }

    fun setDevScenario(scenario: DevScenario) {
        devTools?.scenario?.value = scenario
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer { HelpViewModel(container) }
        }
    }
}
