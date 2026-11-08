package com.barohelp.app.korail

import com.barohelp.app.accessibility.ObservedNode
import com.barohelp.app.accessibility.ScreenObservation
import com.barohelp.app.accessibility.TargetRef
import com.barohelp.app.engine.CabinClass
import com.barohelp.app.engine.TrainType
import com.barohelp.app.engine.TripConditions
import com.barohelp.app.session.TripConditionPolicy
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

data class KorailTrain(
    val number: String, val type: TrainType, val departureMillis: Long,
    val cabin: CabinClass, val target: TargetRef,
)

data class KorailPage(
    val candidates: List<KorailTrain>, val unreadable: Boolean,
    val partialLastNumber: String? = null, val numbers: List<String> = emptyList(),
)

/** 원본 OCR은 보존한다. 번호·실제 역·출발 시각·판매 중 객실을 모두 읽은 카드만 후보가 된다. */
object KorailCandidates {
    private val kind = "KTX(?:[-· ]?(?:산천|이음|청룡))?|ITX[-· ]?마음|ITX[-· ]?새마을|새마을|무궁화(?:호)?|ITX[-· ]?청춘"
    private val heading = Regex("($kind)\\s*(\\d{1,5})(?!\\d)")
    private val time = Regex("(?<!\\d)([0-2]\\d:[0-5]\\d)(?!\\d)")
    private val money = Regex("[1-9][0-9,]*\\s*원")
    private val unavailable = Regex("매진|입석|예약\\s*대기|좌석\\s*없|판매\\s*종료|운행\\s*종료")

    fun read(observation: ScreenObservation, c: TripConditions, now: Long): List<KorailTrain> = page(observation, c, now).candidates

    fun page(observation: ScreenObservation, c: TripConditions, now: Long): KorailPage {
        val ocr = observation.ocr ?: return KorailPage(emptyList(), true)
        val limit = TripConditionPolicy.queryTime(c, now) ?: return KorailPage(emptyList(), true)
        val lines = ocr.nodes.distinctBy { it.text to it.bounds }
        // 엔진의 줄 분할에 따라 열차 배지와 번호가 나뉠 수 있다. 가까운 같은 행만 합성해 읽는다.
        val separate = lines.filter { it.text?.trim()?.matches(Regex(kind)) == true }.mapNotNull { badge ->
            val number = lines.filter { n -> n.bounds.left >= badge.bounds.right &&
                n.bounds.left - badge.bounds.right < badge.bounds.height * 5 &&
                kotlin.math.abs((n.bounds.top + n.bounds.bottom) - (badge.bounds.top + badge.bounds.bottom)) <= maxOf(n.bounds.height, badge.bounds.height) &&
                n.text?.trim()?.matches(Regex("\\d{1,5}(?:\\s*[·∙].*|\\s+타는.*)?")) == true
            }.singleOrNull() ?: return@mapNotNull null
            badge.copy(text = badge.text!!.trim() + " " + number.text!!.trim(), bounds = badge.bounds.copy(top = minOf(badge.bounds.top, number.bounds.top)))
        }
        val headers = (lines.filter { heading.find(it.text.orEmpty().trim())?.range?.first == 0 }.map { it.copy(text = it.text!!.trim()) } + separate)
            .distinctBy { heading.find(it.text.orEmpty())?.groupValues?.get(2) to it.bounds.top }
            .sortedBy { it.bounds.top }
        val unknown = mutableSetOf<Int>()
        val candidateIndices = mutableMapOf<KorailTrain, Int>()
        val candidates = headers.mapIndexedNotNull { index, header ->
            val match = heading.find(header.text.orEmpty()) ?: return@mapIndexedNotNull null
            val bottom = headers.getOrNull(index + 1)?.bounds?.top ?: observation.windowBounds.bottom
            val row = lines.filter { it.bounds.top >= header.bounds.top && it.bounds.bottom <= bottom }
            val timeNodes = row.filter { time.containsMatchIn(it.text.orEmpty()) }.sortedBy { it.bounds.left }
            val times = timeNodes
                .flatMap { n -> time.findAll(n.text.orEmpty()).map { it.value }.toList() }.distinct()
            if (times.size != 2 || times.any { it.substringBefore(':').toInt() > 23 }) { unknown += index; return@mapIndexedNotNull null }
            // 결과 헤더가 아니라 해당 카드 내부의 실제 역을 읽는다.
            val timeBottom = timeNodes.maxOf { it.bounds.bottom }
            val timeHeight = timeNodes.maxOf { it.bounds.height }
            val stationRow = row.filter { n ->
                n.bounds.top >= timeNodes.minOf { it.bounds.top } && n.bounds.bottom <= timeBottom + timeHeight * 3 &&
                    n.bounds.left <= timeNodes.maxOf { it.bounds.right } &&
                    stationNames(n.text).isNotEmpty()
            }.sortedBy { it.bounds.left }.flatMap { stationNames(it.text) }
            if (stationRow.size != 2) { unknown += index; return@mapIndexedNotNull null }
            if (stationRow != listOf(c.departureStation, c.arrivalStation)) return@mapIndexedNotNull null
            val type = when {
                match.groupValues[1].startsWith("KTX") -> TrainType.KTX
                match.groupValues[1].contains("청춘") -> TrainType.ITX_CHEONGCHUN
                match.groupValues[1].startsWith("무궁화") -> TrainType.MUGUNGHWA
                else -> TrainType.SAEMAEUL_ITX
            }
            val number = match.groupValues[2]
            if (c.trainType != TrainType.ALL && c.trainType != type) return@mapIndexedNotNull null
            if (c.trainNumber != null && c.trainNumber.trimStart('0') != number.trimStart('0')) return@mapIndexedNotNull null
            val departure = instant(c.travelDate!!, times[0]) ?: return@mapIndexedNotNull null
            if (!limit.allows(departure)) return@mapIndexedNotNull null
            val cabins = listOf(CabinClass.STANDARD to "일반실", CabinClass.SPECIAL to "특실", CabinClass.SUPERIOR to "우등실")
            var knownSaleState = false
            var cabinNode: ObservedNode? = null
            val cabin = cabins.firstOrNull { (kind, label) ->
                (c.cabinClass == CabinClass.ANY || c.cabinClass == kind) && row.any { n ->
                    if (!n.text.orEmpty().contains(label)) false else {
                        // 같은 줄이라도 이 객실 라벨부터 다음 객실 라벨 앞까지만 이 객실의 판매 상태·운임으로 본다(F14).
                        val together = cabinSegment(row, n, label)
                        if (unavailable.containsMatchIn(together) || money.containsMatchIn(together)) knownSaleState = true
                        val available = !unavailable.containsMatchIn(together) && money.containsMatchIn(together)
                        if (available) cabinNode = n
                        available
                    }
                }
            }?.first ?: run { if (!knownSaleState) unknown += index; return@mapIndexedNotNull null }
            val target = cabinNode ?: header
            KorailTrain(number, type, departure, cabin, TargetRef(target.text!!, target.bounds, ocrFrameId = ocr.frameId)).also { candidateIndices[it] = index }
        }.sortedBy { it.departureMillis }
        val numbers = headers.mapNotNull { heading.find(it.text.orEmpty())?.groupValues?.get(2) }
        val firstUnknown = unknown.minOrNull()
        val first = candidates.firstOrNull()
        // 출발 빠른 순 화면에서 앞 카드가 불확실하면 뒤의 편을 가장 이르다고 단정하지 않는다.
        if (first != null && (firstUnknown == null || candidateIndices.getValue(first) < firstUnknown)) {
            return KorailPage(candidates.filter { firstUnknown == null || candidateIndices.getValue(it) < firstUnknown }, false, numbers = numbers)
        }
        // 맨 아래 잘린 카드만 다음 화면에서 같은 번호가 남아 있는지 대조해 이어 읽는다.
        if (unknown == setOf(headers.lastIndex) && headers.isNotEmpty()) {
            return KorailPage(emptyList(), false, numbers.lastOrNull(), numbers)
        }
        return KorailPage(emptyList(), headers.isEmpty() || unknown.isNotEmpty(), numbers = numbers)
    }

    private val cabinLabels = listOf("일반실", "특실", "우등실")

    /** [node]의 [label]에서 시작해 같은 줄 오른쪽 다음 객실 라벨 전까지의 글자. 다른 객실 운임을 섞지 않는다. */
    private fun cabinSegment(row: List<ObservedNode>, node: ObservedNode, label: String): String {
        val line = row.filter { other ->
            kotlin.math.abs((other.bounds.top + other.bounds.bottom) - (node.bounds.top + node.bounds.bottom)) <=
                maxOf(node.bounds.height, other.bounds.height)
        }
        val nextCabinLeft = line.filter { it !== node && it.bounds.left > node.bounds.left && cabinLabels.any { l -> it.text.orEmpty().contains(l) } }
            .minOfOrNull { it.bounds.left } ?: Int.MAX_VALUE
        val joined = line.filter { it === node || (it.bounds.left > node.bounds.left && it.bounds.left < nextCabinLeft) }
            .sortedBy { it.bounds.left }.joinToString(" ") { it.text.orEmpty() }
        val start = joined.indexOf(label).coerceAtLeast(0)
        val rest = joined.substring(start + label.length)
        val end = cabinLabels.mapNotNull { l -> rest.indexOf(l).takeIf { it >= 0 } }.minOrNull() ?: rest.length
        return label + rest.substring(0, end)
    }

    // 줄 분할 차이는 소비부에서 해석하고 원본 OCR과 클릭 영역은 유지한다.
    private fun stationNames(text: String?): List<String> {
        val names = time.replace(text.orEmpty(), " ").trim()
        return if (names.matches(Regex("[가-힣]+(?:\\s+[가-힣]+)?"))) names.split(Regex("\\s+")) else emptyList()
    }

    private fun instant(date: String, time: String): Long? = runCatching {
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).apply {
            timeZone = TimeZone.getTimeZone("Asia/Seoul"); isLenient = false
        }.parse("$date $time")!!.time
    }.getOrNull()
}
