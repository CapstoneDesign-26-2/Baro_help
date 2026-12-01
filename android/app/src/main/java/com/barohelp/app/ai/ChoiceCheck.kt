package com.barohelp.app.ai

import com.barohelp.app.engine.CabinClass
import com.barohelp.app.engine.SeatDirection
import com.barohelp.app.engine.SeatPosition
import com.barohelp.app.engine.TrainType
import com.barohelp.app.engine.TripConditions
import com.barohelp.app.engine.TripInterpretation

/** 열차 종류별 근거 낱말. ALL은 [checkDontCare]가 다룬다. 'ITX'만으로는 새마을(ITX-마음)인지 ITX-청춘인지 알 수 없어 근거로 보지 않는다. */
private val TRAIN_TYPE_WORDS = mapOf(
    TrainType.KTX to Regex("""KTX|케이티엑스""", RegexOption.IGNORE_CASE),
    TrainType.MUGUNGHWA to Regex("""무궁화"""),
    TrainType.SAEMAEUL_ITX to Regex("""새마을|마음"""),
    TrainType.ITX_CHEONGCHUN to Regex("""청춘"""),
)

private val CABIN_WORDS = mapOf(
    CabinClass.STANDARD to Regex("""일반실|일반석"""),
    CabinClass.SPECIAL to Regex("""특실"""),
    CabinClass.SUPERIOR to Regex("""우등"""),
)

private val WINDOW_WORD = Regex("""창가|창측|창문""")
private val AISLE_WORD = Regex("""통로|내측|복도""")
private val FORWARD_WORD = Regex("""순방향|정방향""")
private val BACKWARD_WORD = Regex("""역방향""")

/** 모델이 '번'까지 붙여 낸 열차 번호('15번')에서 숫자만 남긴다. */
private val NUMBER_WITH_SUFFIX = Regex("""^(\d+)\s*번$""")

/**
 * 열차 종류·열차 번호·객실·좌석 위치·좌석 방향의 구체 값을 발화 근거로 확인한다. 이번 요청에서 새로 나온 값만 본다.
 * 근거 낱말이 없으면 이전 값(단일 요청이면 null)으로 되돌린다. 틀린 값을 확정하는 대신 빠진 값으로 남겨 앱이 다시 묻게 한다.
 * - 열차 번호: 발화에 'N번'이 있어야 한다. 'N호차'는 열차 번호가 아니다.
 * - 좌석 위치: 창가와 통로 낱말을 함께 말했으면 어느 한쪽으로 확정하지 않는다('창측 내측 아무거나').
 * 무관 값(ALL·ANY)은 [checkDontCare]가 다룬다. org.json을 쓰지 않아 JVM 단위 테스트에서 검사한다.
 */
internal fun checkChoices(userText: String, previous: TripConditions?, interpretation: TripInterpretation): TripInterpretation {
    val c = interpretation.conditions
    fun <T> keep(value: T?, before: T?, grounded: (T) -> Boolean): T? =
        if (value == null || value == before || grounded(value)) value else before

    val number = c.trainNumber?.trim()?.let { NUMBER_WITH_SUFFIX.find(it)?.groupValues?.get(1) ?: it }
    val bothSides = WINDOW_WORD.containsMatchIn(userText) && AISLE_WORD.containsMatchIn(userText)
    val checked = c.copy(
        trainType = keep(c.trainType, previous?.trainType) { t -> t == TrainType.ALL || TRAIN_TYPE_WORDS[t]?.containsMatchIn(userText) == true },
        trainNumber = keep(number, previous?.trainNumber) { n ->
            Regex("""(?<!\d)${Regex.escape(n)}\s*번(?!\s*\d)""").containsMatchIn(userText) &&
                !Regex("""(?<!\d)${Regex.escape(n)}\s*호\s*차""").containsMatchIn(userText)
        },
        cabinClass = keep(c.cabinClass, previous?.cabinClass) { k -> k == CabinClass.ANY || CABIN_WORDS[k]?.containsMatchIn(userText) == true },
        seatPosition = keep(c.seatPosition, previous?.seatPosition) { p ->
            when (p) {
                SeatPosition.ANY -> true
                SeatPosition.WINDOW -> WINDOW_WORD.containsMatchIn(userText) && !bothSides
                SeatPosition.AISLE -> AISLE_WORD.containsMatchIn(userText) && !bothSides
            }
        },
        seatDirection = keep(c.seatDirection, previous?.seatDirection) { d ->
            when (d) {
                SeatDirection.ANY -> true
                SeatDirection.FORWARD -> FORWARD_WORD.containsMatchIn(userText)
                SeatDirection.BACKWARD -> BACKWARD_WORD.containsMatchIn(userText)
            }
        },
    )
    return if (checked == c) interpretation else interpretation.copy(conditions = checked)
}
