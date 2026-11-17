package com.barohelp.app.dev

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.barohelp.app.BaroHelpApplication
import com.barohelp.app.MainActivity
import com.barohelp.app.session.HelpSessionState
import java.io.File
import java.io.IOException

/**
 * debug 전용 adb 명령. 한글 요청은 `adb shell input text`로 입력할 수 없어, 패널의 보내기 버튼과 같은
 * 세션 경로(`submitText`)로 전달한다. 상태를 직접 바꾸지 않고 세션 명령만 호출한다.
 * 매니페스트에서 DUMP 권한을 요구하므로 셸(adb)만 보낼 수 있다. 결과 코드는 broadcast 결과 data로 돌려준다.
 *
 * ```
 * adb shell am broadcast -n com.barohelp.app/.dev.DebugCommandReceiver --es cmd begin
 * adb shell am broadcast -n com.barohelp.app/.dev.DebugCommandReceiver --es cmd submit --es text "'서울에서 부산으로 가는 12시 열차'"
 * adb shell am broadcast -n com.barohelp.app/.dev.DebugCommandReceiver --es cmd raw-text --ez enabled true
 * adb shell am broadcast -n com.barohelp.app/.dev.DebugCommandReceiver --es cmd state
 * adb shell am broadcast -n com.barohelp.app/.dev.DebugCommandReceiver --es cmd screen-dump
 * ```
 * `screen-dump`은 지금 대상 화면(코레일톡 등)을 읽어 `files/screen-dumps/`에 저장하고 파일 이름을 돌려준다.
 * 우리 앱 화면이 떠 있거나 대상 앱이 아니면 `NO_OBSERVATION:<사유>`를 돌려준다.
 */
class DebugCommandReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val container = (context.applicationContext as BaroHelpApplication).container
        val session = container.session
        val command = intent.getStringExtra(EXTRA_COMMAND)
        val result = when (command) {
            // B 버튼과 같은 순서: 세션 시작 후 패널을 연다.
            "begin" -> {
                session.begin()
                context.startActivity(
                    Intent(context, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        .putExtra(MainActivity.EXTRA_FROM_OVERLAY, true),
                )
                if (session.state.value is HelpSessionState.Input) "OK" else "IGNORED"
            }
            // 실기기 수명주기 재현: UI와 같은 명령만 호출한다. DUMP 권한으로 셸만 접근한다.
            "voice-start" -> {
                when (session.state.value) {
                    is HelpSessionState.Input, is HelpSessionState.Question -> { session.startVoice(); "OK" }
                    else -> "IGNORED"
                }
            }
            "voice-finish" -> {
                val listening = session.state.value as? HelpSessionState.Listening
                if (listening != null && !listening.isPreparing && !listening.isFinishing) {
                    session.finishVoice(); "OK"
                } else "IGNORED"
            }
            "voice-cancel-restart" -> {
                val listening = session.state.value as? HelpSessionState.Listening
                if (listening != null && listening.isFinishing) {
                    session.cancelVoice()
                    session.startVoice()
                    "OK"
                } else "IGNORED"
            }
            "submit" -> {
                val text = intent.getStringExtra(EXTRA_TEXT)?.trim()
                val state = session.state.value
                when {
                    text.isNullOrEmpty() -> "NO_TEXT"
                    state !is HelpSessionState.Input && state !is HelpSessionState.Question -> "IGNORED"
                    else -> { session.submitText(text); "OK" }
                }
            }
            "raw-text" -> {
                val enabled = intent.getBooleanExtra(EXTRA_ENABLED, false)
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_RAW_TEXT, enabled).apply()
                container.devTools?.rawTextLogging?.value = enabled
                if (enabled) "ON" else "OFF"
            }
            // 화면 추론 실험: 지금 대상 화면을 한 번 읽어 앱 내부 파일로 남긴다. 세션 상태는 바꾸지 않는다.
            "screen-dump" -> {
                val gateway = container.screenGateway
                gateway.refresh()
                val observation = gateway.observation.value
                if (observation == null) "NO_OBSERVATION:${gateway.gap.value}"
                else try {
                    "SAVED:" + ScreenDump.write(File(context.filesDir, SCREEN_DUMP_DIR), observation, gateway.truncated).name
                } catch (_: IOException) {
                    "WRITE_FAILED"
                }
            }
            "state" -> null
            else -> "UNKNOWN_COMMAND"
        }
        val state = session.state.value
        val stateName = state::class.simpleName + ((state as? HelpSessionState.Question)?.let { ":" + it.question.field } ?: "")
        container.diagnostics.event("debug.command", "cmd" to command, "result" to result, "state" to stateName)
        setResultData(listOfNotNull(result, stateName).joinToString(" "))
    }

    companion object {
        const val PREFS = "debug_tools"
        const val KEY_RAW_TEXT = "raw_text_logging"
        const val SCREEN_DUMP_DIR = "screen-dumps"
        private const val EXTRA_COMMAND = "cmd"
        private const val EXTRA_TEXT = "text"
        private const val EXTRA_ENABLED = "enabled"
    }
}
