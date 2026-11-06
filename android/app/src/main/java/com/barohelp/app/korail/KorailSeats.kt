package com.barohelp.app.korail

import com.barohelp.app.accessibility.ObservedNode
import com.barohelp.app.accessibility.ScreenObservation
import com.barohelp.app.engine.SeatDirection
import com.barohelp.app.engine.SeatPosition
import com.barohelp.app.engine.TripConditions

data class KorailSeat(val number: String, val position: SeatPosition, val direction: SeatDirection, val node: ObservedNode) {
    fun satisfies(c: TripConditions) = (c.seatPosition == SeatPosition.ANY || c.seatPosition == position) &&
        (c.seatDirection == SeatDirection.ANY || c.seatDirection == direction)
}

data class KorailCar(val number: String, val normal: Boolean, val remaining: Int, val node: ObservedNode)

/** 글자 자식의 selected 대신 부모의 checked/enabled와 화면의 선택 수를 함께 사용한다. */
object KorailSeats {
    fun seats(o: ScreenObservation): List<KorailSeat> = o.nodes.mapNotNull { n ->
        val m = Regex("^(창측|내측)\\s+(순방향|역방향)\\s+(\\d+[A-Z]?)$").matchEntire(n.description?.takeIf { it.isNotBlank() } ?: value(n)) ?: return@mapNotNull null
        KorailSeat(m.groupValues[3], if (m.groupValues[1] == "창측") SeatPosition.WINDOW else SeatPosition.AISLE,
            if (m.groupValues[2] == "순방향") SeatDirection.FORWARD else SeatDirection.BACKWARD, n)
    }.distinctBy { it.node.bounds }.sortedWith(compareBy({ it.node.bounds.top }, { it.node.bounds.left }))

    fun count(o: ScreenObservation): Pair<Int, Int>? = o.nodes.mapNotNull { n ->
        Regex("^(\\d+)석 중 (\\d+)석 선택됨$").matchEntire(value(n))?.let {
            it.groupValues[1].toInt() to it.groupValues[2].toInt()
        }
    }.distinct().singleOrNull()

    fun cars(o: ScreenObservation): List<KorailCar> = o.nodes.groupBy { it.bounds }.values.mapNotNull { group ->
        val n = group.firstOrNull { Regex("^\\d+호차$").matches(value(it)) } ?: return@mapNotNull null
        val remaining = group.mapNotNull { Regex("잔여 (\\d+)석").find(value(it))?.groupValues?.get(1)?.toInt() }.distinct().singleOrNull()
            ?: return@mapNotNull null
        KorailCar(value(n).removeSuffix("호차"), group.any { value(it) == "일반 좌석" }, remaining, n)
    }
    private fun value(n: ObservedNode) = n.text?.takeIf { it.isNotBlank() } ?: n.description.orEmpty()
}
