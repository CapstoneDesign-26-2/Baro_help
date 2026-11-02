package com.barohelp.app.ui

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.barohelp.app.DevScenario
import com.barohelp.app.R
import com.barohelp.app.model.HelpMode
import com.barohelp.app.session.FailureReason
import com.barohelp.app.session.HelpSessionState

@Composable
fun BaroHelpApp(viewModel: HelpViewModel) {
    val colors = if (isSystemInDarkTheme()) {
        darkColorScheme(primary = Color(0xFF8FD3F4))
    } else {
        lightColorScheme(primary = Color(0xFF1B4FE0))
    }
    val state by viewModel.sessionState.collectAsState()
    val showSettings by viewModel.showSettings.collectAsState()

    MaterialTheme(colorScheme = colors) {
        Scaffold { contentPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(contentPadding)
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (viewModel.isDevBuild) {
                    Text(
                        text = stringResource(R.string.dev_notice),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                val current = state
                when {
                    current is HelpSessionState.Idle && showSettings -> SettingsScreen(viewModel)
                    current is HelpSessionState.Idle -> StartScreen(viewModel)
                    else -> SessionScreen(current, viewModel)
                }
            }
        }
    }
}

@Composable
private fun StartScreen(viewModel: HelpViewModel) {
    val connected by viewModel.serviceConnected.collectAsState()
    val context = LocalContext.current
    Title(stringResource(R.string.app_name))
    Text(stringResource(R.string.welcome_message), style = MaterialTheme.typography.titleLarge)
    PrimaryAction(stringResource(R.string.start_help), viewModel::begin)
    Text(
        stringResource(if (connected) R.string.service_connected else R.string.service_disconnected),
        style = MaterialTheme.typography.bodyLarge,
    )
    SecondaryAction(stringResource(R.string.open_settings)) { viewModel.setShowSettings(true) }
    if (viewModel.isDevBuild) {
        SecondaryAction(stringResource(R.string.open_test_target)) { viewModel.openTestTarget(context) }
    }
}

@Composable
private fun SettingsScreen(viewModel: HelpViewModel) {
    BackHandler { viewModel.setShowSettings(false) }
    val connected by viewModel.serviceConnected.collectAsState()
    Title(stringResource(R.string.settings_title))
    Text(stringResource(R.string.accessibility_explanation), style = MaterialTheme.typography.bodyLarge)
    Text(
        stringResource(if (connected) R.string.service_connected else R.string.service_disconnected),
        style = MaterialTheme.typography.titleMedium,
    )
    AccessibilitySettingsAction()
    viewModel.devScenario?.let { scenarioFlow ->
        val scenario by scenarioFlow.collectAsState()
        Text(stringResource(R.string.dev_scenario_title), style = MaterialTheme.typography.titleMedium)
        Column(Modifier.selectableGroup()) {
            DevScenario.entries.forEach { option ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .selectable(
                            selected = option == scenario,
                            role = Role.RadioButton,
                            onClick = { viewModel.setDevScenario(option) },
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = option == scenario, onClick = null)
                    Text(
                        stringResource(option.labelRes()),
                        modifier = Modifier.padding(start = 12.dp),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
        }
    }
    SecondaryAction(stringResource(R.string.back)) { viewModel.setShowSettings(false) }
}

@Composable
private fun SessionScreen(state: HelpSessionState, viewModel: HelpViewModel) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    if (state !is HelpSessionState.Finished) BackHandler(onBack = viewModel::stop)
    when (state) {
        HelpSessionState.Idle -> Unit
        is HelpSessionState.Input -> InputScreen(state, viewModel)
        is HelpSessionState.Listening -> {
            Title(stringResource(R.string.listening_title))
            Text(state.partialText, style = MaterialTheme.typography.headlineSmall)
            PrimaryAction(stringResource(R.string.finish_speaking), viewModel::finishVoice)
            SecondaryAction(stringResource(R.string.cancel), viewModel::cancelVoice)
        }
        is HelpSessionState.Understanding -> {
            Title(stringResource(R.string.understanding_title))
            Text("“${state.userRequest}”", style = MaterialTheme.typography.titleLarge)
            CircularProgressIndicator()
            StopAction(viewModel)
        }
        is HelpSessionState.Question -> {
            Title(state.question)
            state.options.forEach { option ->
                SecondaryAction(option) { viewModel.answerQuestion(option) }
            }
            StopAction(viewModel)
        }
        is HelpSessionState.ConfirmGoal -> {
            Text("“${state.userRequest}”", style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.understood_label), style = MaterialTheme.typography.bodyLarge)
            Title(state.summary)
            PrimaryAction(stringResource(R.string.confirm_yes)) { viewModel.confirmGoal(true) }
            SecondaryAction(stringResource(R.string.confirm_no)) { viewModel.confirmGoal(false) }
            StopAction(viewModel)
        }
        is HelpSessionState.ChooseMode -> {
            Title(stringResource(R.string.choose_mode_title))
            Text(state.summary, style = MaterialTheme.typography.titleMedium)
            ModeAction(R.string.mode_guide, R.string.mode_guide_detail) {
                viewModel.chooseMode(HelpMode.GUIDE, context) { activity?.moveTaskToBack(true) }
            }
            ModeAction(R.string.mode_automate, R.string.mode_automate_detail) {
                viewModel.chooseMode(HelpMode.AUTOMATE, context) { activity?.moveTaskToBack(true) }
            }
            StopAction(viewModel)
        }
        is HelpSessionState.Assisting -> {
            Title(stringResource(R.string.assisting_title))
            Text(stringResource(R.string.assisting_body), style = MaterialTheme.typography.bodyLarge)
            StopAction(viewModel)
        }
        is HelpSessionState.Completed -> ResultScreen(
            stringResource(R.string.result_completed_title),
            state.message,
            viewModel,
        )
        is HelpSessionState.Stopped -> ResultScreen(
            stringResource(R.string.result_stopped_title),
            stringResource(R.string.result_stopped_body),
            viewModel,
        )
        is HelpSessionState.Failed -> {
            ResultScreen(
                stringResource(R.string.result_failed_title),
                state.detail ?: stringResource(failureMessage(state.reason)),
                viewModel,
            )
            if (state.reason == FailureReason.ACCESSIBILITY_OFF) AccessibilitySettingsAction()
        }
    }
}

@Composable
private fun InputScreen(state: HelpSessionState.Input, viewModel: HelpViewModel) {
    val draft by viewModel.draft.collectAsState()
    Title(stringResource(if (state.isRetry) R.string.input_retry_title else R.string.input_title))
    PrimaryAction(stringResource(R.string.speak_request), viewModel::startVoice)
    OutlinedTextField(
        value = draft,
        onValueChange = viewModel::setDraft,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.write_request)) },
        textStyle = MaterialTheme.typography.titleLarge,
    )
    SecondaryAction(stringResource(R.string.send_request), viewModel::submitDraft)
    StopAction(viewModel)
}

@Composable
private fun ResultScreen(title: String, body: String, viewModel: HelpViewModel) {
    Title(title)
    Text(body, style = MaterialTheme.typography.titleMedium)
    PrimaryAction(stringResource(R.string.confirm), viewModel::reset)
}

@Composable
private fun AccessibilitySettingsAction() {
    val context = LocalContext.current
    SecondaryAction(stringResource(R.string.open_accessibility_settings)) {
        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }
}

@Composable
private fun Title(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.headlineMedium,
        modifier = Modifier.semantics { heading() },
    )
}

@Composable
private fun PrimaryAction(label: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp),
    ) {
        Text(label, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
    }
}

@Composable
private fun SecondaryAction(label: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp),
    ) {
        Text(label, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
    }
}

@Composable
private fun ModeAction(titleRes: Int, detailRes: Int, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 88.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
            Text(stringResource(titleRes), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(detailRes), style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun StopAction(viewModel: HelpViewModel) {
    TextButton(
        onClick = viewModel::stop,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp),
    ) {
        Text(stringResource(R.string.stop_help), style = MaterialTheme.typography.titleMedium)
    }
}

private fun DevScenario.labelRes(): Int = when (this) {
    DevScenario.SUCCESS -> R.string.dev_scenario_success
    DevScenario.DELAY -> R.string.dev_scenario_delay
    DevScenario.TIMEOUT -> R.string.dev_scenario_timeout
    DevScenario.FAILURE -> R.string.dev_scenario_failure
    DevScenario.UNSUPPORTED -> R.string.dev_scenario_unsupported
}

fun failureMessage(reason: FailureReason): Int = when (reason) {
    FailureReason.ENGINE_NOT_AVAILABLE -> R.string.failure_engine_not_available
    FailureReason.ENGINE_TIMEOUT -> R.string.failure_engine_timeout
    FailureReason.ENGINE_FAILED -> R.string.failure_engine_failed
    FailureReason.UNSUPPORTED_REQUEST -> R.string.failure_unsupported
    FailureReason.INVALID_PROPOSAL -> R.string.failure_invalid_proposal
    FailureReason.ACCESSIBILITY_OFF -> R.string.failure_accessibility_off
    FailureReason.SERVICE_LOST -> R.string.failure_service_lost
    FailureReason.TARGET_NOT_AVAILABLE -> R.string.failure_target_not_available
    FailureReason.TARGET_LEFT -> R.string.failure_target_left
    FailureReason.ACTION_REJECTED -> R.string.failure_action_rejected
    FailureReason.NO_PROGRESS -> R.string.failure_no_progress
    FailureReason.STEP_LIMIT -> R.string.failure_step_limit
}
