package com.barohelp.app.overlay

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextPaint
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.barohelp.app.accessibility.ScreenBounds

/** v2 프로토타입의 색상. Compose 화면과 달리 서비스 창은 View로 그린다. */
private object OverlayColors {
    const val BRAND = 0xFF1B4FE0.toInt()
    const val INK = 0xFF121826.toInt()
    const val BODY = 0xFF3F4857.toInt()
    const val MUTED = 0xFF4F5968.toInt()
    const val FAINT = 0xFF7A8494.toInt()
    const val SURFACE = 0xFFF6F8FC.toInt()
    const val LINE = 0xFFC8D2E2.toInt()
    const val SKY = 0xFF8FDBFF.toInt()
    const val ORB_MIDDLE = 0xFF3F95FF.toInt()
    const val SPOT = 0xFF5CC8FF.toInt()
    const val SCRIM = 0xFF0A101E.toInt()
    const val SUPPORTED = 0xFF3DDC97.toInt()
    const val DANGER = 0xFFA3271E.toInt()
    const val DANGER_LINE = 0xFFE3B7B0.toInt()
}

private fun Context.dp(value: Float): Float = value * resources.displayMetrics.density
private fun Context.dpInt(value: Int): Int = dp(value.toFloat()).toInt()

private fun orbShader(size: Float, offset: Float = 0f): Shader = RadialGradient(
    offset + size * 0.25f,
    offset + size * 0.15f,
    size * 1.2f,
    intArrayOf(OverlayColors.SKY, OverlayColors.ORB_MIDDLE, OverlayColors.BRAND),
    floatArrayOf(0f, 0.45f, 1f),
    Shader.TileMode.CLAMP,
)

private fun Canvas.drawOrbLetter(context: Context, cx: Float, cy: Float, textSize: Float) {
    val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create(Typeface.SERIF, Typeface.ITALIC)
        this.textSize = textSize
        textAlign = Paint.Align.CENTER
    }
    val letter = context.getString(com.barohelp.app.R.string.overlay_help_letter)
    drawText(letter, cx, cy - (paint.descent() + paint.ascent()) / 2, paint)
}

/** 플로팅 B. 지원 화면에서는 테두리와 점이 초록색이 된다. */
class HelpButtonView(context: Context) : View(context) {
    private val orbSize = context.dp(64f)
    private val margin = context.dp(8f)
    val windowSizePx: Int = (orbSize + margin * 2).toInt()

    private val orbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = orbShader(orbSize, margin)
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = context.dp(3f)
    }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x40143CA0
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    var supported: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(windowSizePx, windowSizePx)
    }

    override fun onDraw(canvas: Canvas) {
        val radius = orbSize / 2
        val center = margin + radius
        canvas.drawCircle(center, center + context.dp(3f), radius, shadowPaint)
        canvas.drawCircle(center, center, radius, orbPaint)
        ringPaint.color = if (supported) OverlayColors.SUPPORTED else Color.WHITE
        canvas.drawCircle(center, center, radius - ringPaint.strokeWidth / 2, ringPaint)
        canvas.drawOrbLetter(context, center, center, orbSize * 0.72f)
        if (supported) {
            val dotRadius = context.dp(10f)
            val dotX = margin + orbSize - dotRadius + context.dp(3f)
            val dotY = margin + dotRadius - context.dp(3f)
            dotPaint.color = OverlayColors.SUPPORTED
            canvas.drawCircle(dotX, dotY, dotRadius, dotPaint)
            ringPaint.color = Color.WHITE
            canvas.drawCircle(dotX, dotY, dotRadius - ringPaint.strokeWidth / 2, ringPaint)
        }
    }
}

/** 대상 주변을 어둡게 하고 테두리와 맥동을 그린다. 대신 하기에서는 손가락 표시를 더한다. */
class SpotlightView(context: Context) : View(context) {
    private val inset = context.dp(4f)
    private val corner = context.dp(14f)
    private val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = OverlayColors.SCRIM
        style = Paint.Style.FILL
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = OverlayColors.SPOT
        style = Paint.Style.STROKE
        strokeWidth = context.dp(4f)
    }
    private val pulsePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = OverlayColors.SPOT
        style = Paint.Style.STROKE
        strokeWidth = context.dp(3f)
    }
    private val fingerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x8C5CC8FF.toInt() }
    private val fingerRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = context.dp(3f)
    }

    private val hole = RectF()
    private val localHole = RectF()
    private val startHole = RectF()
    private val endHole = RectF()
    private val path = Path()
    private val location = IntArray(2)
    private var hasTarget = false
    private var automating = false
    private var pulse = 0f
    private var moveAnimator: ValueAnimator? = null
    private val pulseAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1600
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            pulse = it.animatedValue as Float
            invalidate()
        }
    }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun setTarget(bounds: ScreenBounds?, automating: Boolean) {
        this.automating = automating
        if (bounds == null) {
            moveAnimator?.cancel()
            hasTarget = false
            invalidate()
            return
        }
        endHole.set(
            bounds.left - inset,
            bounds.top - inset,
            bounds.right + inset,
            bounds.bottom + inset,
        )
        if (!hasTarget) {
            hole.set(endHole)
            hasTarget = true
            invalidate()
            return
        }
        if (hole == endHole) return
        startHole.set(hole)
        moveAnimator?.cancel()
        moveAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 450
            addUpdateListener {
                val t = it.animatedValue as Float
                hole.set(
                    startHole.left + (endHole.left - startHole.left) * t,
                    startHole.top + (endHole.top - startHole.top) * t,
                    startHole.right + (endHole.right - startHole.right) * t,
                    startHole.bottom + (endHole.bottom - startHole.bottom) * t,
                )
                invalidate()
            }
            start()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        pulseAnimator.start()
    }

    override fun onDetachedFromWindow() {
        pulseAnimator.cancel()
        moveAnimator?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        if (!hasTarget) return
        // 관찰 좌표는 화면 기준이므로 창의 실제 위치만큼 옮긴다.
        getLocationOnScreen(location)
        localHole.set(hole)
        localHole.offset(-location[0].toFloat(), -location[1].toFloat())

        path.reset()
        path.fillType = Path.FillType.EVEN_ODD
        path.addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
        path.addRoundRect(localHole, corner, corner, Path.Direction.CW)
        scrimPaint.alpha = if (automating) DIM_AUTOMATE else DIM_GUIDE
        canvas.drawPath(path, scrimPaint)

        canvas.drawRoundRect(localHole, corner, corner, strokePaint)

        val grow = context.dp(14f) * pulse
        val halfWidth = localHole.width() / 2 + grow
        val halfHeight = localHole.height() / 2 + grow
        pulsePaint.alpha = (204 * (1f - pulse)).toInt()
        canvas.drawRoundRect(
            localHole.centerX() - halfWidth,
            localHole.centerY() - halfHeight,
            localHole.centerX() + halfWidth,
            localHole.centerY() + halfHeight,
            corner,
            corner,
            pulsePaint,
        )

        if (automating) {
            val radius = context.dp(22f) * (1.15f - 0.15f * pulse)
            canvas.drawCircle(localHole.centerX(), localHole.centerY(), radius, fingerPaint)
            canvas.drawCircle(localHole.centerX(), localHole.centerY(), radius, fingerRingPaint)
        }
    }

    private companion object {
        const val DIM_GUIDE = 153 // 0.6
        const val DIM_AUTOMATE = 89 // 0.35
    }
}

private class CardOrbView(context: Context) : View(context) {
    private val size = context.dp(38f)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = orbShader(size) }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(size.toInt(), size.toInt())
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawCircle(size / 2, size / 2, size / 2, paint)
        canvas.drawOrbLetter(context, size / 2, size / 2, size * 0.68f)
    }
}

enum class StepStatus { DONE, CURRENT, TODO }

data class ChecklistRow(val text: String, val status: StepStatus)

data class CardAction(val label: String, val onClick: () -> Unit)

data class CardContent(
    val label: String,
    val title: String,
    val body: String? = null,
    val checklist: List<ChecklistRow>? = null,
    val trailingAction: CardAction? = null,
    val bottomAction: CardAction? = null,
    val bottomIsLink: Boolean = false,
    val recoveryBackAction: CardAction? = null,
)

private class StepIconView(context: Context) : View(context) {
    var status: StepStatus = StepStatus.TODO
        set(value) {
            field = value
            invalidate()
        }
    private val size = context.dp(24f)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(size.toInt(), size.toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val center = size / 2
        when (status) {
            StepStatus.DONE -> {
                paint.style = Paint.Style.FILL
                paint.color = OverlayColors.BRAND
                canvas.drawCircle(center, center, center, paint)
                paint.style = Paint.Style.STROKE
                paint.color = Color.WHITE
                paint.strokeWidth = context.dp(2f)
                canvas.drawLine(size * 0.28f, size * 0.52f, size * 0.44f, size * 0.68f, paint)
                canvas.drawLine(size * 0.44f, size * 0.68f, size * 0.72f, size * 0.36f, paint)
            }
            StepStatus.CURRENT -> {
                paint.style = Paint.Style.STROKE
                paint.color = OverlayColors.BRAND
                paint.strokeWidth = context.dp(3f)
                canvas.drawCircle(center, center, center - paint.strokeWidth / 2, paint)
                paint.style = Paint.Style.FILL
                canvas.drawCircle(center, center, context.dp(4f), paint)
            }
            StepStatus.TODO -> {
                paint.style = Paint.Style.STROKE
                paint.color = OverlayColors.LINE
                paint.strokeWidth = context.dp(2f)
                canvas.drawCircle(center, center, center - paint.strokeWidth / 2, paint)
            }
        }
    }
}

/** 프로토타입의 안내 카드와 대신 하기 카드. 내용만 바꿔 같은 창을 재사용한다. */
class OverlayCard(private val context: Context) {
    private val label = text(16f, OverlayColors.BRAND, bold = true).apply {
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = context.dpInt(10)
        }
    }
    private val trailing = TextView(context).apply {
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(OverlayColors.DANGER)
        setPadding(context.dpInt(16), 0, context.dpInt(16), 0)
        minHeight = context.dpInt(48)
        background = GradientDrawable().apply {
            setColor(Color.WHITE)
            setStroke(context.dpInt(2), OverlayColors.DANGER_LINE)
            cornerRadius = context.dp(24f)
        }
    }
    /** debug에서만 채우는 현재 상태 한두 줄. 1초마다 바뀌므로 TalkBack이 읽지 않게 한다. */
    private val hud = text(13f, OverlayColors.MUTED).apply {
        typeface = Typeface.MONOSPACE
        setPadding(0, context.dpInt(6), 0, 0)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        visibility = View.GONE
    }
    private val title = text(23f, OverlayColors.INK, bold = true).apply {
        setPadding(0, context.dpInt(12), 0, 0)
    }
    private val body = text(18f, OverlayColors.BODY).apply {
        setPadding(0, context.dpInt(8), 0, 0)
        setLineSpacing(0f, 1.3f)
    }
    private val checklist = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, context.dpInt(6), 0, 0)
    }
    private val bottomButton = TextView(context).apply {
        gravity = Gravity.CENTER
        minHeight = context.dpInt(48)
    }
    private val recoveryBackButton = TextView(context).apply {
        gravity = Gravity.CENTER
        minHeight = context.dpInt(60)
    }
    /**
     * 카드가 코레일톡 화면을 가릴 때 사용자가 접는다. 접으면 B 그림·펼치기·멈추기만 남는 작은 알약이 된다(debug 상태 줄도 숨김).
     * 안내 제목이 바뀌면(다음 단계) 다시 펼쳐 새 안내를 놓치지 않게 한다(2026-11-22 팀장 결정: 카드 끌기 대신 접기).
     * 창 크기·위치는 [onCollapsedChanged]를 받은 [OverlayController]가 바꾼다.
     */
    var onCollapsedChanged: ((Boolean) -> Unit)? = null
    private var notifiedCollapsed = false
    private var hudShown = false
    private var collapsed = false
    private var shownTitle: String? = null
    private val collapseButton = TextView(context).apply {
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(OverlayColors.BRAND)
        setPadding(context.dpInt(14), 0, context.dpInt(14), 0)
        minHeight = context.dpInt(48)
        setOnClickListener { collapsed = !collapsed; applyCollapsed() }
    }
    private var expandedViews: List<Pair<View, Int>> = emptyList()

    val root: LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(context.dpInt(20), context.dpInt(18), context.dpInt(20), context.dpInt(18))
        // 그림자는 창 경계에서 잘리므로 쓰지 않고 테두리로 대상 앱과 구분한다(창에 그림자용 투명 여백을 두지 않기 위해서).
        background = GradientDrawable().apply {
            setColor(OverlayColors.SURFACE)
            cornerRadius = context.dp(26f)
            setStroke(context.dpInt(2), OverlayColors.LINE)
        }
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(CardOrbView(context))
            addView(label)
            addView(collapseButton)
            addView(trailing)
        }
        addView(header)
        addView(hud)
        addView(title)
        addView(body)
        addView(checklist)
        addView(recoveryBackButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = context.dpInt(14)
        })
        addView(
            bottomButton,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = context.dpInt(14)
            },
        )
    }

    fun bind(content: CardContent) {
        label.text = content.label
        if (content.title != shownTitle) {
            shownTitle = content.title
            collapsed = false
        }
        title.text = content.title
        // 접혔던 카드는 제목도 숨겨 두었으므로 펼친 상태의 표시 여부를 여기서 다시 정한다(2026-11-22 갤탭: 펼친 뒤 안내 글자가 사라짐).
        title.visibility = View.VISIBLE
        body.text = content.body
        body.visibility = if (content.body == null) View.GONE else View.VISIBLE

        trailing.visibility = if (content.trailingAction == null) View.GONE else View.VISIBLE
        trailing.text = content.trailingAction?.label
        trailing.setOnClickListener { content.trailingAction?.onClick?.invoke() }

        bindChecklist(content.checklist)
        bindBottom(content)
        bindBottomButton(recoveryBackButton, content.recoveryBackAction, false)
        // 방금 정한 펼친 상태의 표시 여부를 기억해 두고 접기 상태를 그 위에 적용한다.
        expandedViews = listOf(title, body, checklist, recoveryBackButton, bottomButton).map { it to it.visibility }
        applyCollapsed()
    }

    /** 접으면 머리 줄 아래 칸을 모두 숨기고, 펼치면 마지막 [bind]의 표시 여부로 되돌린다. */
    private fun applyCollapsed() {
        expandedViews.forEach { (view, visibility) -> view.visibility = if (collapsed) View.GONE else visibility }
        hud.visibility = if (!hudShown || collapsed) View.GONE else View.VISIBLE
        label.visibility = if (collapsed) View.GONE else View.VISIBLE
        val vertical = context.dpInt(if (collapsed) 6 else 18)
        root.setPadding(context.dpInt(if (collapsed) 10 else 20), vertical, context.dpInt(if (collapsed) 10 else 20), vertical)
        if (notifiedCollapsed != collapsed) {
            notifiedCollapsed = collapsed
            onCollapsedChanged?.invoke(collapsed)
        }
        collapseButton.text = if (collapsed) "펼치기" else "접기"
        collapseButton.contentDescription = if (collapsed) "안내 펼치기" else "안내 접기"
    }

    fun bindHud(text: String?) {
        hud.text = text
        hudShown = text != null
        hud.visibility = if (!hudShown || collapsed) View.GONE else View.VISIBLE
    }

    private fun bindChecklist(rows: List<ChecklistRow>?) {
        checklist.removeAllViews()
        checklist.visibility = if (rows == null) View.GONE else View.VISIBLE
        rows?.forEach { row ->
            val icon = StepIconView(context).apply { status = row.status }
            val rowText = text(
                17f,
                when (row.status) {
                    StepStatus.DONE -> OverlayColors.MUTED
                    StepStatus.CURRENT -> OverlayColors.INK
                    StepStatus.TODO -> OverlayColors.FAINT
                },
                bold = row.status == StepStatus.CURRENT,
            ).apply {
                text = row.text
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { marginStart = context.dpInt(10) }
            }
            checklist.addView(
                LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, context.dpInt(3), 0, context.dpInt(3))
                    addView(icon)
                    addView(rowText)
                },
            )
        }
    }

    private fun bindBottom(content: CardContent) {
        bindBottomButton(bottomButton, content.bottomAction, content.bottomIsLink)
    }

    private fun bindBottomButton(bottomButton: TextView, action: CardAction?, isLink: Boolean) {
        bottomButton.visibility = if (action == null) View.GONE else View.VISIBLE
        bottomButton.text = action?.label
        bottomButton.setOnClickListener { action?.onClick?.invoke() }
        if (action == null) return
        if (isLink) {
            bottomButton.gravity = Gravity.CENTER_VERTICAL or Gravity.START
            bottomButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            bottomButton.typeface = Typeface.DEFAULT_BOLD
            bottomButton.setTextColor(OverlayColors.MUTED)
            bottomButton.paintFlags = bottomButton.paintFlags or Paint.UNDERLINE_TEXT_FLAG
            bottomButton.background = null
            bottomButton.minHeight = context.dpInt(48)
        } else {
            bottomButton.gravity = Gravity.CENTER
            bottomButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            bottomButton.typeface = Typeface.DEFAULT_BOLD
            bottomButton.setTextColor(Color.WHITE)
            bottomButton.paintFlags = bottomButton.paintFlags and Paint.UNDERLINE_TEXT_FLAG.inv()
            bottomButton.minHeight = context.dpInt(60)
            bottomButton.background = GradientDrawable().apply {
                setColor(OverlayColors.BRAND)
                cornerRadius = context.dp(18f)
            }
        }
    }

    private fun text(sizeSp: Float, color: Int, bold: Boolean = false) = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }
}

object OverlayViews {
    /** B 옆에 잠시 나오는 안내 말풍선. */
    fun hint(context: Context, message: String): View = TextView(context).apply {
        text = message
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        typeface = Typeface.DEFAULT_BOLD
        setPadding(context.dpInt(16), context.dpInt(11), context.dpInt(16), context.dpInt(11))
        background = GradientDrawable().apply {
            setColor(OverlayColors.BRAND)
            cornerRadius = context.dp(22f)
        }
    }

    fun toast(context: Context, message: String): View = FrameLayout(context).apply {
        setPadding(context.dpInt(24), 0, context.dpInt(24), 0)
        addView(
            TextView(context).apply {
                text = message
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                typeface = Typeface.DEFAULT_BOLD
                setPadding(context.dpInt(18), context.dpInt(16), context.dpInt(18), context.dpInt(16))
                background = GradientDrawable().apply {
                    setColor(OverlayColors.INK)
                    cornerRadius = context.dp(18f)
                }
            },
        )
    }
}
