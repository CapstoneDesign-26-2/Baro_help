package com.barohelp.app.ui

import androidx.activity.compose.BackHandler
import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barohelp.app.AppContainer
import com.barohelp.app.R
import com.barohelp.app.diagnostics.DiagnosticSnapshot
import com.barohelp.app.diagnostics.SessionDiagnostics
import com.barohelp.app.engine.TripTask
import com.barohelp.app.korail.KorailFlowRules
import com.barohelp.app.session.PlanRow
import com.barohelp.app.session.ConfirmedPlan
import com.barohelp.app.session.ConditionQuestion
import com.barohelp.app.session.QuestionOption
import com.barohelp.app.session.HelpMode
import com.barohelp.app.session.FailureReason
import com.barohelp.app.session.HelpSessionController
import com.barohelp.app.session.HelpSessionState
import com.barohelp.app.session.recoveryAction
import com.barohelp.app.session.recoveryBody
import com.barohelp.app.session.recoveryTitle
import com.barohelp.app.session.recoveryCanGoBack

@Composable
internal fun PanelFrame(container: AppContainer, state: HelpSessionState, onLeave: () -> Unit) {
    val session = container.session
    val close = {
        session.stop()
        session.reset()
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
                container.devTools?.hud?.let { DiagnosticHudLine(container.diagnostics, it) }
                Spacer(Modifier.height(16.dp))
                PanelContent(container, state, onLeave)
            }
        }
    }
}

/** debug 빌드만 구성하는 현재 상태 줄. 표시만 하며 세션 상태·음성에 영향을 주지 않는다. */
@Composable
private fun DiagnosticHudLine(diagnostics: SessionDiagnostics, hud: (DiagnosticSnapshot, Long) -> String?) {
    val snapshot by diagnostics.snapshot.collectAsState()
    val now by produceState(diagnostics.now(), snapshot) {
        while (true) {
            value = diagnostics.now()
            if (!snapshot.active) break
            kotlinx.coroutines.delay(500)
        }
    }
    val text = hud(snapshot, now) ?: return
    Spacer(Modifier.height(8.dp))
    Text(
        text,
        modifier = Modifier.fillMaxWidth().clearAndSetSemantics { },
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontFamily = FontFamily.Monospace,
        color = Palette.Muted,
    )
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
private fun PanelContent(container: AppContainer, state: HelpSessionState, onLeave: () -> Unit) {
    val session = container.session
    val context = LocalContext.current
    val startVoice = rememberVoiceStart(session, container.speechRequiresMicrophone)
    when (state) {
        HelpSessionState.Idle -> Unit
        is HelpSessionState.Input -> InputContent(state, session, startVoice)
        is HelpSessionState.Listening -> ListeningContent(state, session)
        HelpSessionState.Understanding -> ThinkingContent()
        is HelpSessionState.ConfirmGoal -> GoalContent(state, session)
        is HelpSessionState.Question -> QuestionContent(state.question, session, startVoice)
        is HelpSessionState.ConfirmPlan -> PlanContent(state.plan, session)
        HelpSessionState.ChooseMode -> ModeContent(session.task) { mode ->
            session.chooseMode(mode, requestedPackage = KorailFlowRules.PACKAGE)
            if (session.state.value is HelpSessionState.Assisting) {
                context.packageManager.getLaunchIntentForPackage(KorailFlowRules.PACKAGE)?.let {
                    context.startActivity(it)
                }
                onLeave()
            }
        }
        is HelpSessionState.Recovering -> {
            PanelTitle(recoveryTitle(state.reason))
            Spacer(Modifier.height(8.dp))
            BodyText(recoveryBody(state))
            Spacer(Modifier.height(16.dp))
            if (recoveryCanGoBack(state.reason)) {
                FilledAction("뒤로 가기", { onLeave(); session.goBackForRecovery() })
                Spacer(Modifier.height(10.dp))
            }
            FilledAction(recoveryAction(state.reason), session::resumeRecovery)
            Spacer(Modifier.height(10.dp))
            OutlineAction(stringResource(R.string.stop_help), session::stop)
        }
        is HelpSessionState.Assisting -> {
            PanelTitle(if (state is HelpSessionState.WaitingForUser) state.title else stringResource(R.string.assisting_title))
            Spacer(Modifier.height(8.dp))
            BodyText(if (state is HelpSessionState.WaitingForUser) state.body else stringResource(R.string.assisting_body))
            Spacer(Modifier.height(16.dp))
            OutlineAction(stringResource(R.string.stop_help), session::stop)
        }
        is HelpSessionState.Completed -> ResultContent(
            stringResource(R.string.result_completed_title),
            state.message,
            session,
            onLeave,
        )
        HelpSessionState.Stopped -> ResultContent(
            stringResource(R.string.result_stopped_title),
            stringResource(R.string.result_stopped_body),
            session,
            onLeave,
        )
        is HelpSessionState.Failed -> {
            ResultContent(
                stringResource(R.string.result_failed_title),
                state.detail ?: stringResource(failureMessage(state.reason)),
                session,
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
private fun InputContent(state: HelpSessionState.Input, session: HelpSessionController, startVoice: () -> Unit) {
    var draft by rememberSaveable { mutableStateOf("") }
    val example = stringResource(R.string.request_example)
    val speakLabel = stringResource(R.string.speak_request)

    Text(
        stringResource(if (state.editing) R.string.condition_edit_title else if (state.isRetry) R.string.input_retry_title else R.string.input_title),
        fontSize = 26.sp,
        lineHeight = 35.sp,
        fontWeight = FontWeight.Bold,
        color = Palette.Ink,
        modifier = Modifier.semantics { heading() },
    )
    if (state.editing) BodyText(stringResource(R.string.condition_edit_note))
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 24.dp, bottom = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Button(
            onClick = startVoice,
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
            onValueChange = { draft = it },
            modifier = Modifier.weight(1f),
        )
        Button(
            onClick = { session.submitText(draft) },
            modifier = Modifier.size(width = 84.dp, height = 60.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Palette.Brand),
            contentPadding = PaddingValues(0.dp),
        ) {
            Text(stringResource(R.string.send_request), fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
    }
    if (!state.editing) {
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = { session.submitText(example) },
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
private fun ListeningContent(state: HelpSessionState.Listening, session: HelpSessionController) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (!state.isPreparing && !state.isFinishing) ListeningIndicator()
        Spacer(Modifier.height(22.dp))
        Text(
            stringResource(when {
                state.isPreparing -> R.string.speech_preparing
                state.isFinishing -> R.string.speech_processing
                else -> R.string.listening_title
            }),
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
        if (!state.isPreparing && !state.isFinishing) {
            FilledAction(stringResource(R.string.finish_speaking), session::finishVoice)
        }
        OutlineAction(stringResource(R.string.cancel), session::cancelVoice, Modifier.padding(top = 10.dp))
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
private fun GoalContent(state: HelpSessionState.ConfirmGoal, session: HelpSessionController) {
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
            append(state.summary.summary)
            state.summary.emphasized.forEach { word ->
                val start = state.summary.summary.indexOf(word)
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
        onSecondary = { session.confirmGoal(false) },
        primary = stringResource(R.string.confirm_yes),
        onPrimary = { session.confirmGoal(true) },
    )
}

@Composable
private fun QuestionContent(state: ConditionQuestion, session: HelpSessionController, startVoice: () -> Unit) {
    if (state.field == "passengers") {
        PassengerContent(session)
        return
    }
    var draft by rememberSaveable(state.field) { mutableStateOf("") }
    PanelTitle(state.question)
    state.note?.let {
        Spacer(Modifier.height(8.dp))
        BodyText(it)
    }
    Spacer(Modifier.height(18.dp))
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        state.options.forEach { option -> OptionButton(option) { session.answerQuestion(option.label) } }
    }
    Spacer(Modifier.height(12.dp))
    RequestField(draft, { draft = it }, Modifier.fillMaxWidth())
    Spacer(Modifier.height(8.dp))
    FilledAction(stringResource(R.string.condition_answer_send), { session.submitText(draft) })
    Spacer(Modifier.height(8.dp))
    OutlineAction(stringResource(R.string.speak_request), startVoice)
    if (state.field == "unresolved") {
        Spacer(Modifier.height(8.dp))
        OutlineAction(stringResource(R.string.condition_drop_unresolved), session::dropUnresolved)
    }
}

@Composable
private fun PassengerContent(session: HelpSessionController) {
    val initial = session.passengers
    val validInitial = initial?.let { it.adult in 0..9 && it.senior in 0..9 && it.adult + it.senior <= 9 } == true
    var adult by rememberSaveable { mutableStateOf(if (validInitial) initial!!.adult else 0) }
    var senior by rememberSaveable { mutableStateOf(if (validInitial) initial!!.senior else 0) }
    val total = adult + senior
    PanelTitle("승객 수를 선택해 주세요")
    Spacer(Modifier.height(18.dp))
    PassengerCounter("어른", adult, total) { adult = it }
    Spacer(Modifier.height(12.dp))
    PassengerCounter("경로", senior, total) { senior = it }
    Spacer(Modifier.height(16.dp))
    BodyText(stringResource(R.string.passenger_total, total))
    Spacer(Modifier.height(16.dp))
    Button(
        onClick = { session.submitPassengers(adult, senior) },
        enabled = total in 1..9,
        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
        shape = RoundedCornerShape(18.dp),
    ) { Text(stringResource(R.string.passenger_confirm), fontSize = 21.sp, fontWeight = FontWeight.Bold) }
}

@Composable
private fun PassengerCounter(label: String, count: Int, total: Int, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f), fontSize = 23.sp, color = Palette.Ink)
        val removeLabel = stringResource(R.string.passenger_remove, label)
        Button(onClick = { onChange(count - 1) }, enabled = count > 0,
            modifier = Modifier.size(64.dp).semantics { contentDescription = removeLabel },
            contentPadding = PaddingValues(0.dp)) { Text("−", fontSize = 28.sp) }
        Text("${count}명", fontSize = 23.sp, fontWeight = FontWeight.Bold, color = Palette.Ink)
        val addLabel = stringResource(R.string.passenger_add, label)
        Button(onClick = { onChange(count + 1) }, enabled = total < 9,
            modifier = Modifier.size(64.dp).semantics { contentDescription = addLabel },
            contentPadding = PaddingValues(0.dp)) { Text("+", fontSize = 28.sp) }
    }
}

@Composable
private fun rememberVoiceStart(session: HelpSessionController, requiresMicrophone: Boolean): () -> Unit {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<HelpSessionState?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (session.state.value === pending) {
            if (granted) session.startVoice()
            else Toast.makeText(context, R.string.microphone_permission_needed, Toast.LENGTH_LONG).show()
        }
        pending = null
    }
    return {
        if (!requiresMicrophone || context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            session.startVoice()
        } else {
            pending = session.state.value
            launcher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
}

@Composable
private fun OptionButton(option: QuestionOption, onClick: () -> Unit) {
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
private fun PlanContent(state: ConfirmedPlan, session: HelpSessionController) {
    PanelTitle(stringResource(R.string.plan_title))
    Spacer(Modifier.height(16.dp))
    PlanRows(state.rows)
    Spacer(Modifier.height(18.dp))
    TwoChoices(
        secondary = stringResource(R.string.plan_fix),
        onSecondary = { session.confirmPlan(false) },
        primary = stringResource(R.string.confirm_yes),
        onPrimary = { session.confirmPlan(true) },
    )
}

@Composable
private fun PlanRows(rows: List<PlanRow>) {
    Column(Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(20.dp))
        .padding(horizontal = 18.dp, vertical = 6.dp)) {
        rows.forEachIndexed { index, row ->
            if (index > 0) HorizontalDivider(color = Palette.Divider)
            Row(Modifier.padding(vertical = 14.dp)) {
                Text(row.label, modifier = Modifier.width(78.dp), fontSize = 19.sp, color = Palette.Muted)
                Text(row.value, fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Palette.Ink)
            }
        }
    }
}

@Composable
private fun ModeContent(task: TripTask?, onChoose: (HelpMode) -> Unit) {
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
            // 예약 취소는 대신 해주세요에서도 앱이 목록까지만 연다. 취소 대상과 최종 확인은 사용자가 누른다.
            detail = stringResource(
                if (task == TripTask.CANCEL_RESERVATION) R.string.mode_automate_detail_cancel else R.string.mode_automate_detail,
            ),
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
private fun ResultContent(title: String, body: String, session: HelpSessionController, onLeave: () -> Unit) {
    Text(title, fontSize = 27.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold, color = Palette.Ink)
    Spacer(Modifier.height(8.dp))
    BodyText(body)
    Spacer(Modifier.height(20.dp))
    FilledAction(
        stringResource(R.string.confirm),
        onClick = {
            session.reset()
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
