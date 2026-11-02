package com.barohelp.app.ui

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barohelp.app.DevScenario
import com.barohelp.app.R
import com.barohelp.app.model.ClarifyOption
import com.barohelp.app.model.HelpMode
import com.barohelp.app.session.FailureReason
import com.barohelp.app.session.HelpSessionState

/** v2 프로토타입의 색상. 프로토타입이 밝은 화면만 정의하므로 다크 테마를 두지 않는다. */
private object Palette {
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
fun BaroHelpApp(viewModel: HelpViewModel, overTargetScreen: Boolean, onLeave: () -> Unit) {
    val state by viewModel.sessionState.collectAsState()
    val showSettings by viewModel.showSettings.collectAsState()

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
                if (showSettings) SettingsScreen(viewModel) else StartScreen(viewModel)
            }
            val current = state
            if (current !is HelpSessionState.Idle) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Palette.Scrim)
                        .pointerInput(Unit) { detectTapGestures { } },
                )
                PanelFrame(viewModel, current, onLeave)
            }
        }
    }
}

@Composable
private fun StartScreen(viewModel: HelpViewModel) {
    val connected by viewModel.serviceConnected.collectAsState()
    val context = LocalContext.current
    ScreenColumn {
        DevNotice(viewModel)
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
        Text(
            stringResource(R.string.welcome_message),
            fontSize = 23.sp,
            lineHeight = 33.sp,
            fontWeight = FontWeight.SemiBold,
            color = Palette.Ink,
        )
        FilledAction(stringResource(R.string.start_help), viewModel::begin)
        Text(
            stringResource(if (connected) R.string.service_connected else R.string.service_disconnected),
            fontSize = 18.sp,
            color = Palette.Muted,
        )
        OutlineAction(stringResource(R.string.open_settings), { viewModel.setShowSettings(true) })
        if (viewModel.isDevBuild) {
            OutlineAction(stringResource(R.string.open_test_target), { viewModel.openTestTarget(context) })
        }
    }
}

@Composable
private fun SettingsScreen(viewModel: HelpViewModel) {
    BackHandler { viewModel.setShowSettings(false) }
    val connected by viewModel.serviceConnected.collectAsState()
    ScreenColumn {
        DevNotice(viewModel)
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
        viewModel.devScenario?.let { scenarioFlow ->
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
                                onClick = { viewModel.setDevScenario(option) },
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
        OutlineAction(stringResource(R.string.back), { viewModel.setShowSettings(false) })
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
private fun PanelFrame(viewModel: HelpViewModel, state: HelpSessionState, onLeave: () -> Unit) {
    val close = {
        viewModel.close()
        onLeave()
    }
    if (state !is HelpSessionState.Finished) BackHandler(onBack = close)
    val visible = remember { MutableTransitionState(false).apply { targetState = true } }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .imePadding()
            .padding(start = 10.dp, end = 10.dp, bottom = 12.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        AnimatedVisibility(
            visibleState = visible,
            enter = fadeIn(tween(300)) + slideInVertically(tween(300)) { it / 12 },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .shadow(16.dp, RoundedCornerShape(30.dp))
                    .clip(RoundedCornerShape(30.dp))
                    .background(Palette.Surface)
                    .verticalScroll(rememberScrollState())
                    .padding(start = 20.dp, top = 20.dp, end = 20.dp, bottom = 22.dp),
            ) {
                PanelHeader(canClose = state !is HelpSessionState.Finished, onClose = close)
                DevNotice(viewModel)
                Spacer(Modifier.height(16.dp))
                PanelContent(state, viewModel, onLeave)
            }
        }
    }
}

@Composable
private fun PanelHeader(canClose: Boolean, onClose: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        HelperOrb(42.dp)
        Spacer(Modifier.width(10.dp))
        Text(
            stringResource(R.string.panel_title),
            modifier = Modifier.weight(1f),
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            color = Palette.Brand,
        )
        if (canClose) {
            Button(
                onClick = onClose,
                modifier = Modifier.height(46.dp),
                shape = RoundedCornerShape(23.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Palette.Ink),
                border = BorderStroke(2.dp, Palette.Line),
                contentPadding = PaddingValues(horizontal = 18.dp),
            ) {
                Text(stringResource(R.string.panel_close), fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun PanelContent(state: HelpSessionState, viewModel: HelpViewModel, onLeave: () -> Unit) {
    val context = LocalContext.current
    when (state) {
        HelpSessionState.Idle -> Unit
        is HelpSessionState.Input -> InputContent(state, viewModel)
        is HelpSessionState.Listening -> ListeningContent(state, viewModel)
        is HelpSessionState.Understanding -> ThinkingContent()
        is HelpSessionState.Question -> QuestionContent(state, viewModel)
        is HelpSessionState.ConfirmGoal -> GoalContent(state, viewModel)
        is HelpSessionState.ConfirmPlan -> PlanContent(state, viewModel)
        is HelpSessionState.ChooseMode -> ModeContent { mode ->
            if (viewModel.chooseMode(mode, context)) onLeave()
        }
        is HelpSessionState.Assisting -> {
            PanelTitle(stringResource(R.string.assisting_title))
            Spacer(Modifier.height(8.dp))
            BodyText(stringResource(R.string.assisting_body))
            Spacer(Modifier.height(16.dp))
            OutlineAction(stringResource(R.string.stop_help), viewModel::stop)
        }
        is HelpSessionState.Completed -> ResultContent(
            stringResource(R.string.result_completed_title),
            state.message,
            viewModel,
            onLeave,
        )
        is HelpSessionState.Stopped -> ResultContent(
            stringResource(R.string.result_stopped_title),
            stringResource(R.string.result_stopped_body),
            viewModel,
            onLeave,
        )
        is HelpSessionState.Failed -> {
            ResultContent(
                stringResource(R.string.result_failed_title),
                state.detail ?: stringResource(failureMessage(state.reason)),
                viewModel,
                onLeave,
            )
            if (state.reason == FailureReason.ACCESSIBILITY_OFF) {
                Spacer(Modifier.height(10.dp))
                AccessibilitySettingsAction()
            }
        }
    }
}

@Composable
private fun InputContent(state: HelpSessionState.Input, viewModel: HelpViewModel) {
    val draft by viewModel.draft.collectAsState()
    val example = stringResource(R.string.request_example)
    val speakLabel = stringResource(R.string.speak_request)

    Text(
        stringResource(if (state.isRetry) R.string.input_retry_title else R.string.input_title),
        fontSize = 26.sp,
        lineHeight = 35.sp,
        fontWeight = FontWeight.Bold,
        color = Palette.Ink,
        modifier = Modifier.semantics { heading() },
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 24.dp, bottom = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Button(
            onClick = viewModel::startVoice,
            modifier = Modifier
                .size(112.dp)
                .semantics { contentDescription = speakLabel },
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(containerColor = Palette.Brand),
            elevation = ButtonDefaults.buttonElevation(defaultElevation = 8.dp),
            contentPadding = PaddingValues(0.dp),
        ) {
            MicIcon()
        }
        Spacer(Modifier.height(10.dp))
        Text(speakLabel, fontSize = 21.sp, fontWeight = FontWeight.Bold, color = Palette.Ink)
    }
    Text(stringResource(R.string.write_request), fontSize = 16.sp, color = Palette.Muted)
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        RequestField(
            value = draft,
            onValueChange = viewModel::setDraft,
            modifier = Modifier.weight(1f),
        )
        Button(
            onClick = viewModel::submitDraft,
            modifier = Modifier.size(width = 84.dp, height = 60.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Palette.Brand),
            contentPadding = PaddingValues(0.dp),
        ) {
            Text(stringResource(R.string.send_request), fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
    }
    Spacer(Modifier.height(12.dp))
    Button(
        onClick = { viewModel.submitExample(example) },
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Palette.Soft, contentColor = Palette.Body),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Text(
            stringResource(R.string.request_example_label, example),
            modifier = Modifier.fillMaxWidth(),
            fontSize = 17.sp,
            fontWeight = FontWeight.Normal,
        )
    }
}

@Composable
private fun RequestField(value: String, onValueChange: (String) -> Unit, modifier: Modifier) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .height(60.dp)
            .background(Color.White, RoundedCornerShape(16.dp))
            .border(2.dp, Palette.Line, RoundedCornerShape(16.dp)),
        singleLine = true,
        textStyle = TextStyle(fontSize = 19.sp, color = Palette.Ink),
        cursorBrush = SolidColor(Palette.Brand),
        decorationBox = { inner ->
            Box(Modifier.padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) {
                    Text(stringResource(R.string.write_placeholder), fontSize = 19.sp, color = Palette.Muted)
                }
                inner()
            }
        },
    )
}

@Composable
private fun ListeningContent(state: HelpSessionState.Listening, viewModel: HelpViewModel) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ListeningIndicator()
        Spacer(Modifier.height(22.dp))
        Text(
            stringResource(R.string.listening_title),
            fontSize = 24.sp,
            lineHeight = 32.sp,
            fontWeight = FontWeight.Bold,
            color = Palette.Ink,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(14.dp))
        Text(
            if (state.partialText.isEmpty()) "" else "“${state.partialText}”",
            modifier = Modifier.heightIn(min = 66.dp),
            fontSize = 23.sp,
            lineHeight = 32.sp,
            fontWeight = FontWeight.SemiBold,
            color = Palette.Brand,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(10.dp))
        FilledAction(stringResource(R.string.finish_speaking), viewModel::finishVoice)
        OutlineAction(stringResource(R.string.cancel), viewModel::cancelVoice, Modifier.padding(top = 10.dp))
    }
}

@Composable
private fun ListeningIndicator() {
    val transition = rememberInfiniteTransition(label = "listening")
    val ring by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1600), RepeatMode.Restart),
        label = "ring",
    )
    Box(Modifier.size(112.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(112.dp)
                .graphicsLayer {
                    val scale = 1f + 0.7f * ring
                    scaleX = scale
                    scaleY = scale
                    alpha = 0.5f * (1f - ring)
                }
                .background(Palette.Sky, CircleShape),
        )
        Row(
            modifier = Modifier
                .size(112.dp)
                .background(Palette.Brand, CircleShape),
            horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(4) { index ->
                val height by transition.animateFloat(
                    initialValue = 0.3f,
                    targetValue = 0.3f,
                    animationSpec = infiniteRepeatable(
                        keyframes {
                            durationMillis = 900
                            1f at 450
                        },
                        initialStartOffset = StartOffset(index * 150),
                    ),
                    label = "bar$index",
                )
                Box(
                    Modifier
                        .size(width = 6.dp, height = 36.dp)
                        .graphicsLayer { scaleY = height }
                        .background(Color.White, RoundedCornerShape(3.dp)),
                )
            }
        }
    }
}

@Composable
private fun ThinkingContent() {
    val transition = rememberInfiniteTransition(label = "thinking")
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 20.dp, bottom = 30.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            repeat(3) { index ->
                val phase by transition.animateFloat(
                    initialValue = 0f,
                    targetValue = 0f,
                    animationSpec = infiniteRepeatable(
                        keyframes {
                            durationMillis = 1200
                            1f at 480
                            0f at 960
                        },
                        initialStartOffset = StartOffset(index * 200),
                    ),
                    label = "dot$index",
                )
                Box(
                    Modifier
                        .size(14.dp)
                        .graphicsLayer {
                            translationY = -6.dp.toPx() * phase
                            alpha = 0.25f + 0.75f * phase
                        }
                        .background(Palette.Brand, CircleShape),
                )
            }
        }
        Spacer(Modifier.height(20.dp))
        Text(
            stringResource(R.string.understanding_title),
            fontSize = 22.sp,
            fontWeight = FontWeight.SemiBold,
            color = Palette.Ink,
        )
    }
}

@Composable
private fun GoalContent(state: HelpSessionState.ConfirmGoal, viewModel: HelpViewModel) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 40.dp, bottom = 16.dp)
            .background(
                Palette.Bubble,
                RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomEnd = 6.dp, bottomStart = 20.dp),
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text("“${state.userRequest}”", fontSize = 19.sp, lineHeight = 27.sp, color = Palette.Ink)
    }
    Text(
        stringResource(R.string.understood_label),
        fontSize = 16.sp,
        fontWeight = FontWeight.SemiBold,
        color = Palette.Muted,
    )
    Spacer(Modifier.height(6.dp))
    Text(
        text = buildAnnotatedString {
            append(state.summary)
            state.emphasized.forEach { word ->
                val start = state.summary.indexOf(word)
                if (start >= 0) {
                    addStyle(SpanStyle(background = Palette.Emphasis), start, start + word.length)
                }
            }
        },
        fontSize = 27.sp,
        lineHeight = 39.sp,
        fontWeight = FontWeight.Bold,
        color = Palette.Ink,
    )
    Spacer(Modifier.height(22.dp))
    TwoChoices(
        secondary = stringResource(R.string.confirm_no),
        onSecondary = { viewModel.confirmGoal(false) },
        primary = stringResource(R.string.confirm_yes),
        onPrimary = { viewModel.confirmGoal(true) },
    )
}

@Composable
private fun QuestionContent(state: HelpSessionState.Question, viewModel: HelpViewModel) {
    if (state.total > 1) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(state.total) { index ->
                Box(
                    Modifier
                        .size(width = 28.dp, height = 6.dp)
                        .background(
                            if (index < state.position) Palette.Brand else Palette.Line,
                            RoundedCornerShape(3.dp),
                        ),
                )
            }
            Text(
                stringResource(R.string.question_progress, state.total, state.position),
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = Palette.Muted,
            )
        }
        Spacer(Modifier.height(12.dp))
    }
    Text(
        state.question,
        fontSize = 25.sp,
        lineHeight = 35.sp,
        fontWeight = FontWeight.Bold,
        color = Palette.Ink,
        modifier = Modifier.semantics { heading() },
    )
    state.note?.let {
        Spacer(Modifier.height(6.dp))
        Text(it, fontSize = 18.sp, lineHeight = 27.sp, color = Palette.Muted)
    }
    Spacer(Modifier.height(18.dp))
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        state.options.forEach { option -> OptionButton(option) { viewModel.answerQuestion(option.label) } }
    }
}

@Composable
private fun OptionButton(option: ClarifyOption, onClick: () -> Unit) {
    if (option.isFallback) {
        Button(
            onClick = onClick,
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp),
            shape = RoundedCornerShape(18.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Palette.Soft, contentColor = Palette.Body),
        ) {
            Text(option.label, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        }
        return
    }
    Button(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp),
        shape = RoundedCornerShape(20.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Palette.Ink),
        border = BorderStroke(2.dp, Palette.Line),
        contentPadding = PaddingValues(horizontal = 20.dp),
    ) {
        Text(option.label, modifier = Modifier.weight(1f), fontSize = 23.sp, fontWeight = FontWeight.Bold)
        option.detail?.let { Text(it, fontSize = 17.sp, color = Palette.Muted) }
    }
}

@Composable
private fun PlanContent(state: HelpSessionState.ConfirmPlan, viewModel: HelpViewModel) {
    PanelTitle(stringResource(R.string.plan_title))
    Spacer(Modifier.height(16.dp))
    Column(
        Modifier
            .fillMaxWidth()
            .background(Color.White, RoundedCornerShape(20.dp))
            .padding(horizontal = 18.dp, vertical = 6.dp),
    ) {
        state.rows.forEachIndexed { index, row ->
            if (index > 0) HorizontalDivider(color = Palette.Divider)
            Row(Modifier.padding(vertical = 14.dp)) {
                Text(row.label, modifier = Modifier.width(78.dp), fontSize = 19.sp, color = Palette.Muted)
                Text(row.value, fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Palette.Ink)
            }
        }
    }
    Spacer(Modifier.height(18.dp))
    TwoChoices(
        secondary = stringResource(R.string.plan_fix),
        onSecondary = { viewModel.confirmPlan(false) },
        primary = stringResource(R.string.confirm_yes),
        onPrimary = { viewModel.confirmPlan(true) },
    )
}

@Composable
private fun ModeContent(onChoose: (HelpMode) -> Unit) {
    PanelTitle(stringResource(R.string.choose_mode_title))
    Spacer(Modifier.height(18.dp))
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ModeButton(
            title = stringResource(R.string.mode_guide),
            detail = stringResource(R.string.mode_guide_detail),
            filled = false,
        ) { onChoose(HelpMode.GUIDE) }
        ModeButton(
            title = stringResource(R.string.mode_automate),
            detail = stringResource(R.string.mode_automate_detail),
            filled = true,
        ) { onChoose(HelpMode.AUTOMATE) }
    }
}

@Composable
private fun ModeButton(title: String, detail: String, filled: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (filled) Palette.Brand else Color.White,
            contentColor = if (filled) Color.White else Palette.Ink,
        ),
        border = if (filled) null else BorderStroke(2.dp, Palette.Line),
        contentPadding = PaddingValues(20.dp),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Text(title, fontSize = 23.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(
                detail,
                fontSize = 18.sp,
                lineHeight = 26.sp,
                fontWeight = FontWeight.Normal,
                color = if (filled) Palette.OnBrandMuted else Palette.Muted,
            )
        }
    }
}

@Composable
private fun ResultContent(title: String, body: String, viewModel: HelpViewModel, onLeave: () -> Unit) {
    Text(title, fontSize = 27.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold, color = Palette.Ink)
    Spacer(Modifier.height(8.dp))
    BodyText(body)
    Spacer(Modifier.height(20.dp))
    FilledAction(
        stringResource(R.string.confirm),
        onClick = {
            viewModel.reset()
            onLeave()
        },
    )
}

@Composable
private fun TwoChoices(secondary: String, onSecondary: () -> Unit, primary: String, onPrimary: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlineAction(secondary, onSecondary, Modifier.weight(1f), 66.dp, 21.sp)
        FilledAction(primary, onPrimary, Modifier.weight(1f), 66.dp, 21.sp)
    }
}

@Composable
private fun AccessibilitySettingsAction() {
    val context = LocalContext.current
    OutlineAction(
        stringResource(R.string.open_accessibility_settings),
        onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
    )
}

@Composable
private fun DevNotice(viewModel: HelpViewModel) {
    if (!viewModel.isDevBuild) return
    Text(
        stringResource(R.string.dev_notice),
        modifier = Modifier.padding(top = 8.dp),
        fontSize = 14.sp,
        color = Palette.Warning,
    )
}

@Composable
private fun PanelTitle(text: String) {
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
private fun BodyText(text: String) {
    Text(text, fontSize = 19.sp, lineHeight = 29.sp, color = Palette.Body)
}

@Composable
private fun FilledAction(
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
private fun OutlineAction(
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
private fun HelperOrb(size: Dp) {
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
private fun MicIcon() {
    Canvas(Modifier.size(44.dp)) {
        val unit = size.width / 24f
        val stroke = Stroke(width = 2f * unit, cap = StrokeCap.Round)
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(9f * unit, 3f * unit),
            size = Size(6f * unit, 11f * unit),
            cornerRadius = CornerRadius(3f * unit),
            style = stroke,
        )
        drawArc(
            color = Color.White,
            startAngle = 0f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(5f * unit, 4f * unit),
            size = Size(14f * unit, 14f * unit),
            style = stroke,
        )
        drawLine(
            color = Color.White,
            start = Offset(12f * unit, 18f * unit),
            end = Offset(12f * unit, 21f * unit),
            strokeWidth = 2f * unit,
            cap = StrokeCap.Round,
        )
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
