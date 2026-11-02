package com.barohelp.app.dev

import com.barohelp.app.DevScenario
import com.barohelp.app.engine.EngineError
import com.barohelp.app.engine.EngineResult
import com.barohelp.app.model.AllowedAction
import com.barohelp.app.model.AssistantEngine
import com.barohelp.app.model.AssistantReply
import com.barohelp.app.model.AssistantRequest
import com.barohelp.app.model.ClarifyOption
import com.barohelp.app.model.ExpectedChange
import com.barohelp.app.model.HelpMode
import com.barohelp.app.model.PlanRow
import com.barohelp.app.model.StepPlan
import com.barohelp.app.perception.OcrEngine
import com.barohelp.app.perception.OcrImage
import com.barohelp.app.perception.OcrResult
import com.barohelp.app.perception.OcrTextBlock
import com.barohelp.app.perception.ScreenBounds
import com.barohelp.app.perception.ScreenObservation
import com.barohelp.app.perception.TargetRef
import com.barohelp.app.speech.SpeechEvent
import com.barohelp.app.speech.SpeechRecognition
import com.barohelp.app.speech.SpeechRecognitionEngine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeoutOrNull

/** 실제 인식·추론이 아니다. 시나리오에 따른 성공·실패·지연 재현만 담당한다. */
private const val BASE_DELAY_MILLIS = 400L
private const val SCENARIO_DELAY_MILLIS = 3_000L

private suspend fun applyScenarioDelay(scenario: DevScenario) {
    when (scenario) {
        DevScenario.DELAY -> delay(SCENARIO_DELAY_MILLIS)
        // 세션의 시간 제한이 끝낼 때까지 응답하지 않는다.
        DevScenario.TIMEOUT -> awaitCancellation()
        else -> delay(BASE_DELAY_MILLIS)
    }
}

class FakeSpeechRecognitionEngine(
    private val scenario: StateFlow<DevScenario>,
) : SpeechRecognitionEngine {
    override fun start(languageTag: String): SpeechRecognition = object : SpeechRecognition {
        private val finished = CompletableDeferred<Unit>()

        override val events: Flow<SpeechEvent> = flow {
            val current = scenario.value
            if (current == DevScenario.FAILURE) {
                delay(BASE_DELAY_MILLIS)
                emit(SpeechEvent.Failed(EngineError.FAILED))
                return@flow
            }
            if (current == DevScenario.TIMEOUT) awaitCancellation()
            val words = FIXED_SENTENCE.split(' ')
            for (index in words.indices) {
                if (withTimeoutOrNull(WORD_DELAY_MILLIS) { finished.await() } != null) break
                emit(SpeechEvent.Partial(words.take(index + 1).joinToString(" ")))
            }
            emit(SpeechEvent.Final(FIXED_SENTENCE))
        }

        override fun finishSpeaking() {
            finished.complete(Unit)
        }
    }

    companion object {
        const val FIXED_SENTENCE = "부산 가는 표 찾아 줘"
        private const val WORD_DELAY_MILLIS = 450L
    }
}

class FakeOcrEngine(private val scenario: StateFlow<DevScenario>) : OcrEngine {
    override suspend fun recognize(image: OcrImage): EngineResult<OcrResult> {
        val current = scenario.value
        applyScenarioDelay(current)
        if (current == DevScenario.FAILURE) return EngineResult.Failure(EngineError.FAILED)
        return EngineResult.Success(
            OcrResult(
                screenVersion = image.screenVersion,
                blocks = listOf(
                    OcrTextBlock(
                        text = "대체 OCR 결과",
                        confidence = null,
                        bounds = ScreenBounds(
                            image.screenLeft,
                            image.screenTop,
                            image.screenLeft + image.width,
                            image.screenTop + image.height,
                        ),
                    ),
                ),
            ),
        )
    }
}

/** 입력 문장을 해석하지 않고, 테스트 화면의 관찰값만 보고 고정 절차의 다음 단계를 고른다. */
class FakeAssistantEngine(private val scenario: StateFlow<DevScenario>) : AssistantEngine {
    override suspend fun respond(request: AssistantRequest): EngineResult<AssistantReply> {
        val current = scenario.value
        applyScenarioDelay(current)
        if (current == DevScenario.FAILURE) return EngineResult.Failure(EngineError.FAILED)
        if (current == DevScenario.UNSUPPORTED) {
            return EngineResult.Success(AssistantReply.Unsupported("대체 응답: 아직 지원하지 않는 요청이에요."))
        }
        val mode = request.mode
        return EngineResult.Success(
            if (mode == null) interpret(request) else nextStep(request, mode),
        )
    }

    private fun interpret(request: AssistantRequest): AssistantReply {
        if (!request.goalConfirmed) {
            return AssistantReply.ConfirmGoal(
                "$DESTINATION 가는 표를 찾고 싶으신 거죠?",
                emphasized = listOf(DESTINATION, "표"),
            )
        }
        val departure = answerTo(request, DEPARTURE_QUESTION)
            ?: return AssistantReply.Clarify(DEPARTURE_QUESTION, DEPARTURE_OPTIONS, position = 1, total = 2)
        val passengers = answerTo(request, PASSENGER_QUESTION)
            ?: return AssistantReply.Clarify(PASSENGER_QUESTION, PASSENGER_OPTIONS, position = 2, total = 2)
        return AssistantReply.ConfirmPlan(
            listOf(
                PlanRow("언제", "${departureName(departure)} 출발"),
                PlanRow("어디로", "${DESTINATION}까지"),
                PlanRow("누가", "${passengerCount(passengers)}명"),
            ),
        )
    }

    private fun nextStep(request: AssistantRequest, mode: HelpMode): AssistantReply {
        val observation = request.observation
            ?: return AssistantReply.Unsupported("대체 응답: 화면 정보가 없어요.")
        if (observation.hasText(TestTargetLabels.RESULT)) {
            return AssistantReply.Finished("테스트 화면의 조회 결과까지 왔어요.")
        }
        val count = observedPassengers(observation)
            ?: return AssistantReply.Unsupported("대체 응답: 테스트 화면이 아니에요.")
        val departure = departureName(answerTo(request, DEPARTURE_QUESTION).orEmpty())
        val wanted = passengerCount(answerTo(request, PASSENGER_QUESTION).orEmpty())
        val labels = listOf(
            "도착역 $DESTINATION(으)로 정하기",
            "출발 시간 $departure(으)로 정하기",
            "인원 ${wanted}명으로 맞추기",
            "표 조회하기",
        )
        if (!observation.hasText(TestTargetLabels.destination(DESTINATION))) {
            return step(
                mode,
                DESTINATION,
                "‘$DESTINATION’을 눌러 주세요",
                "내리실 역을 정하는 버튼이에요.",
                TestTargetLabels.destination(DESTINATION),
                StepPlan(labels, 0),
            )
        }
        if (!observation.hasText(TestTargetLabels.departure(departure))) {
            return step(
                mode,
                departure,
                "‘$departure’을 눌러 주세요",
                "출발할 시간대를 정하는 버튼이에요.",
                TestTargetLabels.departure(departure),
                StepPlan(labels, 1),
            )
        }
        if (count < wanted) {
            return step(
                mode,
                TestTargetLabels.ADD_PASSENGER,
                "‘${TestTargetLabels.ADD_PASSENGER}’를 눌러 주세요",
                "지금 ${count}명이에요. ${wanted}명으로 맞춰요.",
                TestTargetLabels.passengers(count + 1),
                StepPlan(labels, 2),
            )
        }
        return step(
            mode,
            TestTargetLabels.SEARCH,
            "‘${TestTargetLabels.SEARCH}’를 눌러 주세요",
            "고른 조건으로 표를 찾아요.",
            TestTargetLabels.RESULT,
            StepPlan(labels, 3),
        )
    }

    private fun step(
        mode: HelpMode,
        label: String,
        title: String,
        body: String,
        expectedText: String,
        plan: StepPlan,
    ): AssistantReply {
        val target = TargetRef(label)
        val expected = ExpectedChange(expectedText)
        return when (mode) {
            HelpMode.GUIDE -> AssistantReply.GuideStep(target, title, body, expected, plan)
            HelpMode.AUTOMATE ->
                AssistantReply.ActionStep(AllowedAction.TAP, target, "‘$label’ 누르는 중이에요.", expected, plan)
        }
    }

    private fun answerTo(request: AssistantRequest, question: String): String? =
        request.answers.lastOrNull { it.question == question }?.answer

    private fun departureName(answer: String): String =
        answer.takeIf { it in TestTargetLabels.DEPARTURES } ?: TestTargetLabels.DEPARTURES.first()

    private fun passengerCount(answer: String): Int =
        (PASSENGER_OPTIONS.indexOfFirst { it.label == answer } + 1).coerceAtLeast(1)

    private fun observedPassengers(observation: ScreenObservation): Int? =
        (1..MAX_PASSENGERS).firstOrNull { observation.hasText(TestTargetLabels.passengers(it)) }

    private companion object {
        const val DEPARTURE_QUESTION = "몇 시쯤 출발하실 건가요?"
        const val PASSENGER_QUESTION = "몇 분이 가세요?"
        const val DESTINATION = "부산"
        const val MAX_PASSENGERS = 4
        val DEPARTURE_OPTIONS = listOf(
            ClarifyOption(TestTargetLabels.DEPARTURES[0], "오전 6시 ~ 9시"),
            ClarifyOption(TestTargetLabels.DEPARTURES[1], "오전 9시 ~ 12시"),
            ClarifyOption(TestTargetLabels.DEPARTURES[2], "낮 12시 ~ 저녁 6시"),
            ClarifyOption("잘 모르겠어요 (아침 일찍으로)", isFallback = true),
        )
        val PASSENGER_OPTIONS = listOf(
            ClarifyOption("혼자 가요", "1명"),
            ClarifyOption("둘이 가요", "2명"),
            ClarifyOption("셋이 가요", "3명"),
        )
    }
}

object TestTargetLabels {
    const val ADD_PASSENGER = "인원 늘리기"
    const val SEARCH = "조회하기"
    const val RESULT = "조회 결과"
    const val RESET = "처음으로"

    val DEPARTURES = listOf("아침 일찍", "오전", "오후")

    fun destination(name: String?): String = "도착역: ${name ?: "선택 안 함"}"
    fun departure(name: String?): String = "출발: ${name ?: "선택 안 함"}"
    fun passengers(count: Int): String = "인원: ${count}명"
}
