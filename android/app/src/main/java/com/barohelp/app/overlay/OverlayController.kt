package com.barohelp.app.overlay

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Point
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.animation.ValueAnimator
import com.barohelp.app.R
import com.barohelp.app.model.HelpMode
import com.barohelp.app.model.StepPlan
import com.barohelp.app.perception.ScreenBounds
import com.barohelp.app.session.HelpSessionState
import com.barohelp.app.session.HelpSessionState.Assisting
import com.barohelp.app.session.HelpSessionState.Finished
import com.barohelp.app.ui.failureMessage
import kotlin.math.abs

/**
 * B 버튼·강조·안내 카드·토스트 창을 만들고 지운다. 다음 동작을 결정하지 않고 입력을 세션에 전달한다.
 * Activity와 별도 수명이므로 접근성 서비스 컨텍스트에 붙인다.
 */
class OverlayController(
    private val context: AccessibilityService,
    private val onHelpTapped: () -> Unit,
    private val onStopTapped: () -> Unit,
    private val onResultConfirmed: () -> Unit,
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private val density get() = context.resources.displayMetrics.density

    private var helpButton: HelpButtonView? = null
    private var helpParams: WindowManager.LayoutParams? = null
    private var helpX: Int? = null
    private var helpY: Int? = null
    private var snapAnimator: ValueAnimator? = null
    private var hint: View? = null
    private var hintShown = false
    private var spotlight: SpotlightView? = null
    private var card: OverlayCard? = null
    private var cardFrame: FrameLayout? = null
    private var toast: View? = null

    private val removeHint = Runnable { removeHintWindow() }
    private val finishStopped = Runnable {
        removeToast()
        onResultConfirmed()
    }

    fun render(state: HelpSessionState, appForeground: Boolean, onSupportedScreen: Boolean) {
        val onTargetScreen = !appForeground
        val assisting = state as? Assisting
        val stopped = (state as? HelpSessionState.Stopped)?.takeIf { it.duringAssistance }
        val result = (state as? Finished)?.takeIf { it.duringAssistance && it !is HelpSessionState.Stopped }

        val showHelp = onTargetScreen && assisting == null && stopped == null && result == null
        if (showHelp) showHelpButton(onSupportedScreen) else removeHelpButton()

        if (onTargetScreen && assisting != null) showSpotlight(assisting) else removeSpotlight()

        val content = when {
            !onTargetScreen -> null
            assisting != null -> assistingCard(assisting)
            result != null -> resultCard(result)
            else -> null
        }
        if (content != null) showCard(content, targetOf(state)) else removeCard()

        if (onTargetScreen && stopped != null) {
            showStoppedToast()
        } else {
            handler.removeCallbacks(finishStopped)
            removeToast()
        }
    }

    fun onConfigurationChanged() {
        val params = helpParams ?: return
        val view = helpButton ?: return
        snapToEdge(view, params, animate = false)
    }

    fun removeAll() {
        handler.removeCallbacks(removeHint)
        handler.removeCallbacks(finishStopped)
        removeHelpButton()
        removeSpotlight()
        removeCard()
        removeToast()
    }

    private fun targetOf(state: HelpSessionState): ScreenBounds? = when (state) {
        is HelpSessionState.Guiding -> state.targetBounds
        is HelpSessionState.Automating -> state.targetBounds
        else -> null
    }

    private fun assistingCard(state: Assisting): CardContent = when (state) {
        is HelpSessionState.Guiding -> CardContent(
            label = stepLabel(state.plan) ?: context.getString(R.string.overlay_guide_label),
            title = state.title,
            body = state.body,
            bottomAction = CardAction(context.getString(R.string.overlay_guide_stop), onStopTapped),
            bottomIsLink = true,
        )
        is HelpSessionState.Automating -> {
            val plan = state.plan
            val currentLabel = plan?.labels?.getOrNull(plan.currentIndex)
            CardContent(
                label = context.getString(R.string.overlay_automating_label),
                title = currentLabel?.let { context.getString(R.string.overlay_step_current, it) }
                    ?: state.description,
                checklist = plan?.let { p ->
                    p.labels.mapIndexed { index, text ->
                        ChecklistRow(
                            text,
                            when {
                                index < p.currentIndex -> StepStatus.DONE
                                index == p.currentIndex -> StepStatus.CURRENT
                                else -> StepStatus.TODO
                            },
                        )
                    }
                },
                trailingAction = CardAction(context.getString(R.string.overlay_automating_stop), onStopTapped),
            )
        }
        is HelpSessionState.Thinking -> if (state.mode == HelpMode.GUIDE) {
            CardContent(
                label = context.getString(R.string.overlay_guide_label),
                title = context.getString(R.string.overlay_checking_screen),
                bottomAction = CardAction(context.getString(R.string.overlay_guide_stop), onStopTapped),
                bottomIsLink = true,
            )
        } else {
            CardContent(
                label = context.getString(R.string.overlay_automating_label),
                title = context.getString(R.string.overlay_checking_screen),
                trailingAction = CardAction(context.getString(R.string.overlay_automating_stop), onStopTapped),
            )
        }
        is HelpSessionState.WaitingForTarget -> CardContent(
            label = context.getString(
                if (state.mode == HelpMode.GUIDE) R.string.overlay_guide_label else R.string.overlay_automating_label,
            ),
            title = context.getString(R.string.overlay_waiting_title),
            body = context.getString(R.string.overlay_waiting_body),
            bottomAction = CardAction(context.getString(R.string.stop_help), onStopTapped),
            bottomIsLink = true,
        )
    }

    private fun stepLabel(plan: StepPlan?): String? = plan?.let {
        context.getString(R.string.overlay_step_label, it.currentIndex + 1, it.labels.size)
    }

    private fun resultCard(state: Finished): CardContent {
        val confirm = CardAction(context.getString(R.string.confirm), onResultConfirmed)
        val label = context.getString(R.string.overlay_finished_label)
        return when (state) {
            is HelpSessionState.Completed -> CardContent(
                label = label,
                title = context.getString(R.string.result_completed_title),
                body = state.message,
                bottomAction = confirm,
            )
            is HelpSessionState.Stopped -> CardContent(
                label = label,
                title = context.getString(R.string.result_stopped_title),
                body = context.getString(R.string.result_stopped_body),
                bottomAction = confirm,
            )
            is HelpSessionState.Failed -> CardContent(
                label = label,
                title = context.getString(R.string.result_failed_title),
                body = state.detail ?: context.getString(failureMessage(state.reason)),
                bottomAction = confirm,
            )
        }
    }

    private fun showHelpButton(onSupportedScreen: Boolean) {
        val view = helpButton ?: createHelpButton()
        view.supported = onSupportedScreen
        if (onSupportedScreen && !hintShown) {
            hintShown = true
            showHint(view)
        } else if (!onSupportedScreen) {
            hintShown = false
            removeHintWindow()
        }
    }

    private fun createHelpButton(): HelpButtonView {
        val view = HelpButtonView(context).apply {
            contentDescription = context.getString(R.string.overlay_help_description)
            setOnClickListener { onHelpTapped() }
        }
        val screen = screenSize()
        val size = view.windowSizePx
        val params = overlayParams(size, size, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE).apply {
            gravity = Gravity.TOP or Gravity.START
            x = helpX ?: (screen.x - size - dp(8))
            y = helpY ?: (screen.y * 0.66f).toInt()
        }
        attachDrag(view, params)
        windowManager.addView(view, params)
        helpButton = view
        helpParams = params
        return view
    }

    /** 끌면 옮기고, 놓으면 가까운 가장자리에 붙는다. 움직이지 않은 터치는 클릭으로 처리한다. */
    private fun attachDrag(view: View, params: WindowManager.LayoutParams) {
        val slop = ViewConfiguration.get(context).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var dragging = false
        view.setOnTouchListener { touched, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    snapAnimator?.cancel()
                    downX = event.rawX
                    downY = event.rawY
                    startX = params.x
                    startY = params.y
                    dragging = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!dragging && (abs(dx) > slop || abs(dy) > slop)) {
                        dragging = true
                        removeHintWindow()
                    }
                    if (dragging) {
                        val screen = screenSize()
                        params.x = (startX + dx).toInt().coerceIn(0, screen.x - touched.width)
                        params.y = (startY + dy).toInt().coerceIn(0, screen.y - touched.height)
                        windowManager.updateViewLayout(touched, params)
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (dragging) snapToEdge(touched, params, animate = true) else touched.performClick()
                }
                MotionEvent.ACTION_CANCEL -> if (dragging) snapToEdge(touched, params, animate = true)
            }
            true
        }
    }

    private fun snapToEdge(view: View, params: WindowManager.LayoutParams, animate: Boolean) {
        val screen = screenSize()
        val width = if (view.width > 0) view.width else params.width
        val target = if (params.x + width / 2 < screen.x / 2) dp(8) else screen.x - width - dp(8)
        params.y = params.y.coerceIn(0, (screen.y - width).coerceAtLeast(0))
        helpY = params.y
        helpX = target
        snapAnimator?.cancel()
        if (!animate) {
            params.x = target
            windowManager.updateViewLayout(view, params)
            return
        }
        snapAnimator = ValueAnimator.ofInt(params.x, target).apply {
            duration = 350
            addUpdateListener {
                if (view.isAttachedToWindow) {
                    params.x = it.animatedValue as Int
                    windowManager.updateViewLayout(view, params)
                }
            }
            start()
        }
    }

    private fun removeHelpButton() {
        snapAnimator?.cancel()
        snapAnimator = null
        helpParams?.let {
            helpX = it.x
            helpY = it.y
        }
        helpButton?.let(windowManager::removeView)
        helpButton = null
        helpParams = null
        removeHintWindow()
    }

    private fun showHint(button: HelpButtonView) {
        removeHintWindow()
        val params = helpParams ?: return
        val onRight = params.x + button.windowSizePx / 2 > screenSize().x / 2
        val view = OverlayViews.hint(context, context.getString(R.string.overlay_supported_hint))
        val hintParams = overlayParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
        ).apply {
            gravity = Gravity.TOP or if (onRight) Gravity.END else Gravity.START
            x = if (onRight) screenSize().x - params.x + dp(4) else params.x + button.windowSizePx + dp(4)
            y = params.y + button.windowSizePx / 2 - dp(24)
        }
        windowManager.addView(view, hintParams)
        hint = view
        handler.postDelayed(removeHint, HINT_MILLIS)
    }

    private fun removeHintWindow() {
        handler.removeCallbacks(removeHint)
        hint?.let(windowManager::removeView)
        hint = null
    }

    /** 터치를 받지 않는 전체 화면 창이라 어두운 영역 아래의 대상 앱 입력을 막지 않는다. */
    private fun showSpotlight(state: Assisting) {
        val view = spotlight ?: SpotlightView(context).also { created ->
            val params = overlayParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                }
            }
            windowManager.addView(created, params)
            spotlight = created
            // 카드가 강조의 어두운 막 아래로 들어가지 않게 위로 다시 올린다.
            cardFrame?.let { frame ->
                val cardParams = frame.layoutParams
                windowManager.removeView(frame)
                windowManager.addView(frame, cardParams)
            }
        }
        view.setTarget(targetOf(state), automating = state.mode == HelpMode.AUTOMATE)
    }

    private fun removeSpotlight() {
        spotlight?.let(windowManager::removeView)
        spotlight = null
    }

    private fun showCard(content: CardContent, target: ScreenBounds?) {
        val atTop = target != null && (target.top + target.bottom) / 2 > screenSize().y / 2
        val params = overlayParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
        ).apply {
            gravity = if (atTop) Gravity.TOP else Gravity.BOTTOM
            y = if (atTop) dp(48 - CARD_SHADOW_DP) else dp(24 - CARD_SHADOW_DP)
        }
        val existing = card
        val frame = cardFrame
        if (existing != null && frame != null) {
            existing.bind(content)
            windowManager.updateViewLayout(frame, params)
        } else {
            val created = OverlayCard(context).also { it.bind(content) }
            val createdFrame = FrameLayout(context).apply {
                // 그림자가 창 경계에서 네모나게 잘리지 않도록 여백을 둔다.
                setPadding(dp(12), dp(CARD_SHADOW_DP), dp(12), dp(CARD_SHADOW_DP))
                clipToPadding = false
                addView(created.root)
            }
            windowManager.addView(createdFrame, params)
            card = created
            cardFrame = createdFrame
        }
    }

    private fun removeCard() {
        cardFrame?.let(windowManager::removeView)
        cardFrame = null
        card = null
    }

    private fun showStoppedToast() {
        if (toast != null) return
        val view = OverlayViews.toast(context, context.getString(R.string.overlay_stopped_toast))
        val params = overlayParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
        ).apply {
            gravity = Gravity.BOTTOM
            y = dp(110)
        }
        windowManager.addView(view, params)
        toast = view
        handler.postDelayed(finishStopped, TOAST_MILLIS)
    }

    private fun removeToast() {
        toast?.let(windowManager::removeView)
        toast = null
    }

    private fun overlayParams(width: Int, height: Int, flags: Int) = WindowManager.LayoutParams(
        width,
        height,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        flags,
        PixelFormat.TRANSLUCENT,
    )

    private fun screenSize(): Point {
        val metrics = context.resources.displayMetrics
        return Point(metrics.widthPixels, metrics.heightPixels)
    }

    private fun dp(value: Int): Int = (value * density).toInt()

    private companion object {
        const val HINT_MILLIS = 4_200L
        const val TOAST_MILLIS = 2_800L
        const val CARD_SHADOW_DP = 20
    }
}
