package com.barohelp.app.ui

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barohelp.app.AppContainer
import com.barohelp.app.DevScenario
import com.barohelp.app.R
import com.barohelp.app.session.FailureReason
import com.barohelp.app.session.HelpSessionState

/** v2 프로토타입의 색상. 프로토타입이 밝은 화면만 정의하므로 다크 테마를 두지 않는다. */

internal object Palette {
    val Brand = Color(0xFF1B4FE0)
    val Ink = Color(0xFF121826)
    val Muted = Color(0xFF4F5968)
    val Body = Color(0xFF3F4857)
    val Surface = Color(0xFFF6F8FC)
    val Line = Color(0xFFC8D2E2)
    val Divider = Color(0xFFE8EDF5)
    val Soft = Color(0xFFE5ECF7)
    val Bubble = Color(0xFFDCE5F3)
    val Emphasis = Color(0xFFD6E8FF)
    val OnBrandMuted = Color(0xFFD6E4FF)
    val Sky = Color(0xFF8FDBFF)
    val OrbMiddle = Color(0xFF3F95FF)
    val Scrim = Color(0x800A101E)
    val Warning = Color(0xFFA3271E)
}

@Composable
fun BaroHelpApp(container: AppContainer, overTargetScreen: Boolean, onLeave: () -> Unit, onExit: () -> Unit) {
    val state by container.session.state.collectAsState()
    var showSettings by rememberSaveable { mutableStateOf(false) }

    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Palette.Brand,
            background = Palette.Surface,
            surface = Palette.Surface,
            onSurface = Palette.Ink,
        ),
    ) {
        Box(Modifier.fillMaxSize()) {
            if (!overTargetScreen) {
                if (showSettings) {
                    SettingsScreen(container, onBack = { showSettings = false })
                } else {
                    StartScreen(container, onOpenSettings = { showSettings = true }, onExit = onExit)
                }
            }
            val current = state
            if (current !is HelpSessionState.Idle) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Palette.Scrim)
                        .pointerInput(Unit) { detectTapGestures { } },
                )
                PanelFrame(container, current, onLeave)
            }
        }
    }
}

@Composable
private fun StartScreen(container: AppContainer, onOpenSettings: () -> Unit, onExit: () -> Unit) {
    val connected by container.screenGateway.connected.collectAsState()
    val context = LocalContext.current
    val floatingEnabled by container.floatingButtonEnabled.collectAsState()
    var showExitConfirmation by rememberSaveable { mutableStateOf(false) }
    ScreenColumn {
        Row(verticalAlignment = Alignment.CenterVertically) {
            HelperOrb(56.dp)
            Spacer(Modifier.width(12.dp))
            Text(
                stringResource(R.string.app_name),
                fontSize = 30.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Palette.Ink,
                modifier = Modifier.semantics { heading() },
            )
        }
        OutlineAction(
            stringResource(if (floatingEnabled && connected) R.string.floating_button_disable else R.string.floating_button_enable),
            onClick = {
                if (!connected) {
                    container.setFloatingButtonEnabled(true)
                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                } else container.setFloatingButtonEnabled(!floatingEnabled)
            },
        )
        FilledAction(stringResource(R.string.start_help), container.session::begin)
        Text(
            stringResource(if (connected) R.string.service_connected else R.string.service_disconnected),
            fontSize = 18.sp,
            color = Palette.Muted,
        )
        OutlineAction(stringResource(R.string.open_settings), onOpenSettings)
        OutlineAction(stringResource(R.string.exit_app), { showExitConfirmation = true })
        container.devTools?.let { devTools ->
            OutlineAction(stringResource(R.string.open_test_target), { devTools.openTestTarget(context) })
        }
    }
    if (showExitConfirmation) {
        AlertDialog(
            onDismissRequest = { showExitConfirmation = false },
            title = { Text(stringResource(R.string.exit_app)) },
            text = { Text(stringResource(R.string.exit_app_explanation)) },
            confirmButton = {
                TextButton(onClick = {
                    showExitConfirmation = false
                    onExit()
                }) { Text(stringResource(R.string.exit_app_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showExitConfirmation = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun SettingsScreen(container: AppContainer, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val connected by container.screenGateway.connected.collectAsState()
    ScreenColumn {
        PanelTitle(stringResource(R.string.settings_title))
        Text(
            stringResource(R.string.accessibility_explanation),
            fontSize = 18.sp,
            lineHeight = 27.sp,
            color = Palette.Body,
        )
        Text(
            stringResource(if (connected) R.string.service_connected else R.string.service_disconnected),
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            color = Palette.Ink,
        )
        AccessibilitySettingsAction()
        container.devTools?.scenario?.let { scenarioFlow ->
            val scenario by scenarioFlow.collectAsState()
            Text(
                stringResource(R.string.dev_scenario_title),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = Palette.Ink,
            )
            Column(Modifier.selectableGroup()) {
                DevScenario.entries.forEach { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .selectable(
                                selected = option == scenario,
                                role = Role.RadioButton,
                                onClick = { scenarioFlow.value = option },
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = option == scenario, onClick = null)
                        Text(
                            stringResource(option.labelRes()),
                            modifier = Modifier.padding(start = 12.dp),
                            fontSize = 18.sp,
                            color = Palette.Ink,
                        )
                    }
                }
            }
        }
        OutlineAction(stringResource(R.string.back), onBack)
    }
}

@Composable
private fun ScreenColumn(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.Surface)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        content()
    }
}

/** 프로토타입의 하단 패널. 현재 화면 위에 떠서 입력부터 모드 선택까지 담는다. */

@Composable
internal fun AccessibilitySettingsAction() {
    val context = LocalContext.current
    OutlineAction(
        stringResource(R.string.open_accessibility_settings),
        onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
    )
}

@Composable
internal fun PanelTitle(text: String) {
    Text(
        text,
        fontSize = 25.sp,
        lineHeight = 35.sp,
        fontWeight = FontWeight.Bold,
        color = Palette.Ink,
        modifier = Modifier.semantics { heading() },
    )
}

@Composable
internal fun BodyText(text: String) {
    Text(text, fontSize = 19.sp, lineHeight = 29.sp, color = Palette.Body)
}

@Composable
internal fun FilledAction(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 64.dp,
    fontSize: TextUnit = 21.sp,
) {
    Button(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = height),
        shape = RoundedCornerShape(18.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Palette.Brand, contentColor = Color.White),
    ) {
        Text(label, fontSize = fontSize, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun OutlineAction(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 64.dp,
    fontSize: TextUnit = 21.sp,
) {
    Button(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = height),
        shape = RoundedCornerShape(18.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Palette.Ink),
        border = BorderStroke(2.dp, Palette.Line),
    ) {
        Text(label, fontSize = fontSize, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    }
}

/** 프로토타입의 B 원. Instrument Serif 대신 시스템 세리프 이탤릭을 쓴다. */

@Composable
internal fun HelperOrb(size: Dp) {
    Box(
        modifier = Modifier
            .size(size)
            .background(
                Brush.radialGradient(
                    0f to Palette.Sky,
                    0.45f to Palette.OrbMiddle,
                    1f to Palette.Brand,
                    center = Offset(size.value * 0.25f * 3f, size.value * 0.15f * 3f),
                    radius = size.value * 3f * 1.2f,
                ),
                CircleShape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            stringResource(R.string.overlay_help_letter),
            color = Color.White,
            fontSize = (size.value * 0.69f).sp,
            lineHeight = (size.value * 0.69f).sp,
            fontFamily = FontFamily.Serif,
            fontStyle = FontStyle.Italic,
        )
    }
}

@Composable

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
