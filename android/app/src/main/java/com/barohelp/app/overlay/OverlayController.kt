package com.barohelp.app.overlay

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Point
import android.graphics.Rect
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
import com.barohelp.app.session.HelpMode
import com.barohelp.app.session.StepPlan
import com.barohelp.app.accessibility.ScreenBounds
import com.barohelp.app.session.HelpSessionState
import com.barohelp.app.session.HelpSessionState.Assisting
import com.barohelp.app.session.recoveryAction
import com.barohelp.app.session.recoveryBody
import com.barohelp.app.session.recoveryTitle
import com.barohelp.app.session.recoveryCanGoBack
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
    /** 복구 대기의 다시 확인·계속하기. 조작이 아니라 세션에 다시 판단을 요청한다. */
    private val onResumeTapped: () -> Unit = {},
    private val onRecoveryBackTapped: () -> Unit = {},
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
    private var cardPosition: Pair<Int, Int>? = null
    private var cardTarget: ScreenBounds? = null
    private var toast: View? = null
    private var captureHidden = false
    private var lastUserAction: String? = null
    private var hudText: String? = null

    private val removeHint = Runnable { removeHintWindow() }
    private val finishStopped = Runnable {
        removeToast()
        onResultConfirmed()
    }

    fun render(state: HelpSessionState, appForeground: Boolean, onSupportedScreen: Boolean, floatingButtonEnabled: Boolean = true) {
        val onTargetScreen = !appForeground
        val assisting = state as? Assisting
        val result = resultCard(state)
        val stopped = state is HelpSessionState.Stopped

        val userAction = state as? HelpSessionState.WaitingForUser
        val showHelp = floatingButtonEnabled && onTargetScreen && (assisting == null || userAction != null) && result == null && !stopped
        if (showHelp) showHelpButton(onSupportedScreen) else removeHelpButton()

        // 복구 대기는 다른 앱 위일 수 있으므로 어둡게 덮지 않는다.
        val recovering = state is HelpSessionState.Recovering
        if (onTargetScreen && assisting != null && userAction == null && !recovering) showSpotlight(assisting) else removeSpotlight()
        if (userAction != null && lastUserAction != userAction.title) {
            lastUserAction = userAction.title
            android.widget.Toast.makeText(context, userAction.title + "\n" + userAction.body, android.widget.Toast.LENGTH_LONG).show()
        } else if (userAction == null) lastUserAction = null

        // 단계 사이에 카드 크기가 바뀌면 멈추기 버튼이 움직이므로 확인 중에는 이전 카드를 유지한다.
        val keepCard = state is HelpSessionState.Thinking && onTargetScreen && this.card != null
        val content = if (assisting != null) assistingCard(assisting) else result
        when {
            keepCard -> Unit
            onTargetScreen && content != null -> showCard(content, targetOf(state))
            else -> removeCard()
        }

        if (onTargetScreen && stopped) {
            showStoppedToast()
        } else {
            handler.removeCallbacks(finishStopped)
            removeToast()
        }
        applyCaptureVisibility()
    }

    /** debug 현재 상태 줄만 바꾼다. 카드 제목 유지(keepCard)와 별개로 매번 최신 값을 반영한다. */
    fun renderHud(text: String?) {
        hudText = text
        card?.bindHud(text)
    }

    /** 터치를 받는 우리 창(안내 카드·B)의 화면 영역. 게이트웨이가 이 영역에 가려진 대상 앱 항목을 구분한다. */
    fun ownWindowBounds(): List<ScreenBounds> = listOfNotNull(cardFrame, helpButton).filter { it.isAttachedToWindow && it.width > 0 }.map { view ->
        val location = IntArray(2).also(view::getLocationOnScreen)
        ScreenBounds(location[0], location[1], location[0] + view.width, location[1] + view.height)
    }

    /** API 30~33의 디스플레이 캡처 동안만 우리 창을 숨기고 같은 상태로 복원한다. */
    fun setCaptureHidden(hidden: Boolean) {
        captureHidden = hidden
        applyCaptureVisibility()
    }

    private fun applyCaptureVisibility() {
        listOfNotNull(helpButton, hint, spotlight, cardFrame, toast).forEach {
            it.visibility = if (captureHidden) View.INVISIBLE else View.VISIBLE
        }
    }

    fun onConfigurationChanged() {
        cardFrame?.let { frame ->
            val params = frame.layoutParams as WindowManager.LayoutParams
            params.width = minOf(screenSize().x, dp(560))
            windowManager.updateViewLayout(frame, params)
            frame.post { positionCard(frame) }
        }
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

    private fun assistingCard(state: Assisting): CardContent? = when (state) {
        is HelpSessionState.WaitingForUser -> null
        is HelpSessionState.Guiding -> CardContent(
            label = stepLabel(state.step.plan) ?: context.getString(R.string.overlay_guide_label),
            title = state.step.title,
            body = state.step.body.takeIf { it.isNotBlank() },
            bottomAction = CardAction(context.getString(R.string.overlay_guide_stop), onStopTapped),
            bottomIsLink = true,
        )
        is HelpSessionState.Automating -> {
            val plan = state.step.plan
            val currentLabel = plan?.labels?.getOrNull(plan.currentIndex)
            CardContent(
                label = context.getString(R.string.overlay_automating_label),
                title = currentLabel?.let { context.getString(R.string.overlay_step_current, it) }
                    ?: state.step.description,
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
        is HelpSessionState.Recovering -> CardContent(
            label = context.getString(
                if (state.mode == HelpMode.GUIDE) R.string.overlay_guide_label else R.string.overlay_automating_label,
            ),
            title = recoveryTitle(state.reason),
            body = recoveryBody(state),
            trailingAction = CardAction(context.getString(R.string.stop_help), onStopTapped),
            bottomAction = CardAction(recoveryAction(state.reason), onResumeTapped),
            recoveryBackAction = if (recoveryCanGoBack(state.reason)) CardAction("뒤로 가기", onRecoveryBackTapped) else null,
        )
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

    /** 대상 화면 위에서 보여줄 결과가 없으면 null. */
    private fun resultCard(state: HelpSessionState): CardContent? {
        val (title, body) = when {
            state is HelpSessionState.Completed ->
                context.getString(R.string.result_completed_title) to state.message
            state is HelpSessionState.Failed && state.duringAssistance ->
                context.getString(R.string.result_failed_title) to
                    (state.detail ?: context.getString(failureMessage(state.reason)))
            else -> return null
        }
        return CardContent(
            label = context.getString(R.string.overlay_finished_label),
            title = title,
            body = body,
            bottomAction = CardAction(context.getString(R.string.confirm), onResultConfirmed),
        )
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
        cardTarget = target
        val params = overlayParams(
            minOf(screenSize().x, dp(560)),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }
        val existing = card
        val frame = cardFrame
        if (existing != null && frame != null) {
            existing.bind(content)
            existing.bindHud(hudText)
            val currentParams = frame.layoutParams as WindowManager.LayoutParams
            currentParams.width = params.width
            windowManager.updateViewLayout(frame, currentParams)
            frame.post { positionCard(frame) }
        } else {
            val created = OverlayCard(context).also { it.bind(content); it.bindHud(hudText) }
            val createdFrame = FrameLayout(context).apply {
                // 그림자가 창 경계에서 네모나게 잘리지 않도록 여백을 둔다.
                setPadding(dp(12), dp(CARD_SHADOW_DP), dp(12), dp(CARD_SHADOW_DP))
                clipToPadding = false
                addView(created.root)
            }
            windowManager.addView(createdFrame, params)
            card = created
            cardFrame = createdFrame
            createdFrame.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> positionCard(createdFrame) }
            bindCardMove(created.moveHandle, createdFrame)
            createdFrame.post { positionCard(createdFrame) }
        }
    }

    private fun positionCard(frame: View) {
        if (!frame.isAttachedToWindow || frame.width == 0 || frame.height == 0) return
        val visible = Rect().also(frame::getWindowVisibleDisplayFrame)
        if (visible.isEmpty) return
        val area = ScreenBounds(visible.left, visible.top, visible.right, visible.bottom)
        val placed = cardPlacement(area, frame.width, frame.height, cardTarget, cardPosition)
        val params = frame.layoutParams as WindowManager.LayoutParams
        val x = placed.left - visible.left
        val y = placed.top - visible.top
        if (params.x != x || params.y != y) {
            params.x = x; params.y = y
            windowManager.updateViewLayout(frame, params)
        }
    }

    private fun bindCardMove(handle: View, frame: View) {
        var downX = 0f; var downY = 0f
        var startX = 0; var startY = 0
        var moving = false
        val slop = ViewConfiguration.get(context).scaledTouchSlop
        handle.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX; downY = event.rawY
                    val location = IntArray(2).also(frame::getLocationOnScreen)
                    startX = location[0]; startY = location[1]; moving = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (abs(event.rawX - downX) > slop || abs(event.rawY - downY) > slop) moving = true
                    if (moving) {
                        cardPosition = (startX + event.rawX.toInt() - downX.toInt()) to
                            (startY + event.rawY.toInt() - downY.toInt())
                        positionCard(frame)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> { if (!moving) view.performClick(); true }
                MotionEvent.ACTION_CANCEL -> true
                else -> false
            }
        }
    }

    private fun removeCard() {
        cardFrame?.let(windowManager::removeView)
        cardFrame = null
        card = null
        cardPosition = null
        cardTarget = null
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
