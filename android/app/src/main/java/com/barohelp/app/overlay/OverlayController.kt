package com.barohelp.app.overlay

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.barohelp.app.R
import com.barohelp.app.model.HelpMode
import com.barohelp.app.perception.ScreenBounds
import com.barohelp.app.session.HelpSessionState
import com.barohelp.app.session.HelpSessionState.Assisting
import com.barohelp.app.session.HelpSessionState.Finished
import com.barohelp.app.ui.failureMessage

/**
 * B 버튼·대상 강조·안내 카드 창을 만들고 지운다. 다음 동작을 결정하지 않고 입력을 세션에 전달한다.
 * Activity와 별도 수명이므로 접근성 서비스 컨텍스트에 붙인다.
 */
class OverlayController(
    private val context: AccessibilityService,
    private val onHelpTapped: () -> Unit,
    private val onStopTapped: () -> Unit,
    private val onResultConfirmed: () -> Unit,
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var helpButton: View? = null
    private var highlight: View? = null
    private var card: OverlayCard? = null

    fun render(state: HelpSessionState, appForeground: Boolean) {
        val onTargetScreen = !appForeground
        val assisting = state as? Assisting
        val result = (state as? Finished)?.takeIf { it.duringAssistance }

        val showHelp = onTargetScreen && assisting == null && result == null
        if (showHelp) showHelpButton() else removeHelpButton()

        val bounds = when (state) {
            is HelpSessionState.Guiding -> state.targetBounds
            is HelpSessionState.Automating -> state.targetBounds
            else -> null
        }
        if (onTargetScreen && bounds != null) showHighlight(bounds, state is HelpSessionState.Automating) else removeHighlight()

        val content = when {
            !onTargetScreen -> null
            assisting != null -> assistingCard(assisting)
            result != null -> resultCard(result)
            else -> null
        }
        if (content != null) showCard(content, bounds) else removeCard()
    }

    fun removeAll() {
        removeHelpButton()
        removeHighlight()
        removeCard()
    }

    private fun assistingCard(state: Assisting): CardContent {
        val stop = context.getString(R.string.stop_help)
        return when (state) {
            is HelpSessionState.Guiding -> CardContent(state.title, state.body, stop, onStopTapped)
            is HelpSessionState.Automating -> CardContent(
                context.getString(R.string.overlay_automating_title),
                state.description,
                stop,
                onStopTapped,
            )
            is HelpSessionState.Thinking -> CardContent(
                context.getString(
                    if (state.mode == HelpMode.GUIDE) R.string.overlay_guide_title else R.string.overlay_automating_title,
                ),
                context.getString(R.string.overlay_checking_screen),
                stop,
                onStopTapped,
            )
            is HelpSessionState.WaitingForTarget -> CardContent(
                context.getString(R.string.overlay_waiting_title),
                context.getString(R.string.overlay_waiting_body),
                stop,
                onStopTapped,
            )
        }
    }

    private fun resultCard(state: Finished): CardContent {
        val confirm = context.getString(R.string.confirm)
        return when (state) {
            is HelpSessionState.Completed -> CardContent(
                context.getString(R.string.result_completed_title),
                state.message,
                confirm,
                onResultConfirmed,
            )
            is HelpSessionState.Stopped -> CardContent(
                context.getString(R.string.result_stopped_title),
                context.getString(R.string.result_stopped_body),
                confirm,
                onResultConfirmed,
            )
            is HelpSessionState.Failed -> CardContent(
                context.getString(R.string.result_failed_title),
                state.detail ?: context.getString(failureMessage(state.reason)),
                confirm,
                onResultConfirmed,
            )
        }
    }

    private fun showHelpButton() {
        if (helpButton != null) return
        val size = dp(72)
        val button = TextView(context).apply {
            text = context.getString(R.string.overlay_help_letter)
            contentDescription = context.getString(R.string.overlay_help_description)
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 36f)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(BRAND_COLOR)
                setStroke(dp(3), Color.WHITE)
            }
            elevation = dp(6).toFloat()
            setOnClickListener { onHelpTapped() }
        }
        val params = overlayParams(size, size, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            x = dp(12)
        }
        windowManager.addView(button, params)
        helpButton = button
    }

    private fun removeHelpButton() {
        helpButton?.let(windowManager::removeView)
        helpButton = null
    }

    /** 대상 크기만 덮는 비터치 창이므로 대상 앱의 입력을 막지 않는다. */
    private fun showHighlight(bounds: ScreenBounds, automating: Boolean) {
        val inset = dp(6)
        val params = overlayParams(
            bounds.right - bounds.left + inset * 2,
            bounds.bottom - bounds.top + inset * 2,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = bounds.left - inset
            y = bounds.top - inset
        }
        val color = if (automating) AUTOMATE_COLOR else GUIDE_COLOR
        val existing = highlight as? HighlightView
        if (existing != null) {
            existing.setStroke(dp(4).toFloat(), color)
            windowManager.updateViewLayout(existing, params)
        } else {
            val view = HighlightView(context).apply {
                setStroke(dp(4).toFloat(), color)
            }
            windowManager.addView(view, params)
            highlight = view
        }
    }

    private fun removeHighlight() {
        highlight?.let(windowManager::removeView)
        highlight = null
    }

    private fun showCard(content: CardContent, target: ScreenBounds?) {
        val screenHeight = context.resources.displayMetrics.heightPixels
        val atTop = target != null && (target.top + target.bottom) / 2 > screenHeight / 2
        val params = overlayParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
        ).apply {
            gravity = if (atTop) Gravity.TOP else Gravity.BOTTOM
            y = dp(16)
        }
        val existing = card
        if (existing != null) {
            existing.bind(content)
            windowManager.updateViewLayout(existing.root, params)
        } else {
            val created = OverlayCard(context, ::dp).also { it.bind(content) }
            windowManager.addView(created.root, params)
            card = created
        }
    }

    private fun removeCard() {
        card?.let { windowManager.removeView(it.root) }
        card = null
    }

    private fun overlayParams(width: Int, height: Int, flags: Int) = WindowManager.LayoutParams(
        width,
        height,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        flags,
        PixelFormat.TRANSLUCENT,
    )

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        context.resources.displayMetrics,
    ).toInt()

    private companion object {
        const val BRAND_COLOR = 0xFF1B4FE0.toInt()
        const val GUIDE_COLOR = 0xFF0B7BC0.toInt()
        const val AUTOMATE_COLOR = 0xFFD9480F.toInt()
    }
}

private data class CardContent(
    val title: String,
    val body: String,
    val actionLabel: String,
    val onAction: () -> Unit,
)

private class OverlayCard(context: Context, dp: (Int) -> Int) {
    private val title = TextView(context).apply {
        setTextColor(0xFF121826.toInt())
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 23f)
        setTypeface(typeface, android.graphics.Typeface.BOLD)
    }
    private val body = TextView(context).apply {
        setTextColor(0xFF3F4857.toInt())
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        setPadding(0, dp(8), 0, dp(12))
    }
    private val action = Button(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        minHeight = dp(56)
    }

    val root = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(16), dp(20), dp(16))
        background = GradientDrawable().apply {
            setColor(0xFFF6F8FC.toInt())
            cornerRadius = dp(24).toFloat()
        }
        elevation = dp(8).toFloat()
        addView(title)
        addView(body)
        addView(action)
    }

    fun bind(content: CardContent) {
        title.text = content.title
        body.text = content.body
        action.text = content.actionLabel
        action.setOnClickListener { content.onAction() }
    }
}

private class HighlightView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun setStroke(width: Float, color: Int) {
        paint.strokeWidth = width
        paint.color = color
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val half = paint.strokeWidth / 2
        canvas.drawRoundRect(half, half, width - half, height - half, half * 4, half * 4, paint)
    }
}
