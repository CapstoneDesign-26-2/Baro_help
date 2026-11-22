package com.barohelp.app.accessibility

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.graphics.Bitmap
import android.graphics.Path
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.content.pm.ApplicationInfo
import android.accessibilityservice.GestureDescription
import android.view.Display
import androidx.annotation.RequiresApi
import com.barohelp.app.engine.OcrEngine
import com.barohelp.app.engine.OcrRequest
import com.barohelp.app.engine.EngineError
import com.barohelp.app.engine.EngineResult
import com.barohelp.app.diagnostics.DiagnosticPhase
import com.barohelp.app.diagnostics.SessionDiagnostics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import java.nio.ByteBuffer
import java.security.MessageDigest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 허용된 화면 하나를 접근성 정보로 읽고 조작한다.
 * 대상이 아닌 앱은 패키지 이름만 비교하며 트리를 복사하지 않는다. 노드 객체는 이 클래스 밖으로 나가지 않는다.
 * 호출은 메인 스레드에서 한다.
 */
class AccessibilityScreenGateway(
    private val targetPackages: Set<String>,
    private val ownUiVisible: StateFlow<Boolean>,
    private val ocrEngine: OcrEngine? = null,
    private val ocrTiming: OcrTiming = OcrTiming(),
    /** 개수·버전·원인 코드만 기록한다. 노드 글자·패키지 이름·이미지는 넘기지 않는다. */
    private val diagnostics: SessionDiagnostics? = null,
) : ScreenGateway {
    private val _connected = MutableStateFlow(false)
    override val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _observation = MutableStateFlow<ScreenObservation?>(null)
    override val observation: StateFlow<ScreenObservation?> = _observation.asStateFlow()

    private val _gap = MutableStateFlow(ScreenGap.NO_SERVICE)
    override val gap: StateFlow<ScreenGap> = _gap.asStateFlow()

    private var service: AccessibilityService? = null
    private var version = 0L
    private var frameId = 0L
    private var cachedOcr: ScreenObservation? = null
    private var capturedAt = 0L
    private var lastDiagnostic: String? = null
    private var setCaptureHidden: (Boolean) -> Unit = {}
    /** 우리 오버레이(안내 카드·B)의 화면 영역. 이 영역에 가려져 ‘안 보임’으로 보고된 대상 앱 항목을 구분한다. */
    private var ownOverlayBounds: () -> List<ScreenBounds> = { emptyList() }
    private var visualVersion = -1L
    private var visualDigest: ByteArray? = null
    private val captureMutex = Mutex()
    private var lastCaptureAt = 0L
    private var unavailableReason = "NO_SERVICE"
    private var recordedUnavailable: String? = null
    private var lastTruncated = false
    /** 마지막 관찰 읽기가 [MAX_NODES] 상한에서 멈췄는지. 읽기 전용이며 판단·실행에 쓰지 않는다. */
    val truncated: Boolean get() = lastTruncated
    /** 마지막 캡처 실패의 오류 코드. 반복해도 해결되지 않는 거부(보안 창·권한 없음)를 구분한다. */
    private var lastCaptureError: Int? = null

    fun bind(
        service: AccessibilityService,
        setCaptureHidden: (Boolean) -> Unit = {},
        ownOverlayBounds: () -> List<ScreenBounds> = { emptyList() },
    ) {
        this.service = service
        this.setCaptureHidden = setCaptureHidden
        this.ownOverlayBounds = ownOverlayBounds
        _connected.value = true
        diagnostics?.event("service.bind")
    }

    fun unbind() {
        service = null
        setCaptureHidden = {}
        ownOverlayBounds = { emptyList() }
        _observation.value = null
        cachedOcr = null
        _connected.value = false
        _gap.value = ScreenGap.NO_SERVICE
        diagnostics?.event("service.unbind")
    }

    /** 접근성 서비스가 연결된 경우 OS 설정에서도 서비스를 끈다. */
    fun disableService() {
        service?.disableSelf()
    }

    // shortcut: 메인 스레드 동기 호출이고 노드마다 refresh로 IPC가 생긴다. 큰 화면·느린 앱에서는 B와 중단이 늦을 수 있어 외부 앱 연결 전에 측정한다.
    override fun refresh() {
        val startedAt = SystemClock.uptimeMillis()
        val root = activeTargetRoot()
        if (root == null) {
            _observation.value = null
            cachedOcr = null
            unavailable(unavailableReason)
            return
        }
        val nodes = copyNodes(root)
        // 창 전환 중에는 노드가 없거나 설명만 있는 비조작 노드 하나만 남는다. 완성된 화면으로 쓰지 않는다.
        if (nodes.isEmpty() || isTransitionPlaceholder(nodes)) {
            diagnose("incomplete-nodes window=${root.windowId} nodes=${nodes.size}")
            _observation.value = null
            unavailable("INCOMPLETE_NODES", nodes.size)
            return
        }
        val packageName = root.packageName.toString()
        val window = service?.windows?.firstOrNull { it.id == root.windowId } ?: return
        val rect = Rect().also(window::getBoundsInScreen)
        val area = ScreenBounds(rect.left, rect.top, rect.right, rect.bottom)
        val current = _observation.value
        if (current != null && current.packageName == packageName && current.nodes == nodes &&
            current.windowId == root.windowId && current.windowBounds == area) return
        cachedOcr = null
        diagnose("ready window=${root.windowId} nodes=${nodes.size} labels=${nodes.count { !it.text.isNullOrBlank() || !it.description.isNullOrBlank() }}")
        _observation.value = ScreenObservation(++version, packageName, nodes, root.windowId, area)
        _gap.value = ScreenGap.NONE
        recordedUnavailable = null
        diagnostics?.event("observation.changed", "observationVersion" to version, "windowId" to root.windowId,
            "nodeCount" to nodes.size, "truncated" to lastTruncated, "durationMs" to SystemClock.uptimeMillis() - startedAt,
            "nodeCountChanged" to (current != null && current.nodes.size != nodes.size),
            "labelsChanged" to (current != null && current.nodes.map { it.text to it.description } != nodes.map { it.text to it.description }),
            "geometryChanged" to (current != null && current.nodes.map { it.bounds } != nodes.map { it.bounds }),
            "interactionChanged" to (current != null && current.nodes.map { listOf(it.checked, it.clickable, it.enabled) } != nodes.map { listOf(it.checked, it.clickable, it.enabled) }))
    }

    /** 같은 사유가 500ms마다 반복돼도 바뀔 때만 남긴다. 대상 밖 앱의 이름·내용은 기록하지 않는다. */
    private fun unavailable(reason: String, nodeCount: Int? = null) {
        _gap.value = when (reason) {
            "OWN_UI" -> ScreenGap.OWN_UI
            "EXTERNAL_APP" -> ScreenGap.OTHER_APP
            "NO_SERVICE" -> ScreenGap.NO_SERVICE
            else -> ScreenGap.TRANSITION
        }
        if (recordedUnavailable == reason) return
        recordedUnavailable = reason
        diagnostics?.event("observation.unavailable", "reasonCode" to reason, "nodeCount" to nodeCount)
    }

    override fun tap(target: TargetRef, observationVersion: Long): TapResult =
        if (target.ocrFrameId == null) performDirect(ScreenAction.Click, target, observationVersion) else TapResult.FAILED

    override fun goBack(observationVersion: Long): TapResult {
        refresh()
        val base = _observation.value?.takeIf { it.version == observationVersion } ?: return TapResult.SCREEN_CHANGED
        val root = activeTargetRoot() ?: return TapResult.SCREEN_CHANGED
        if (root.windowId != base.windowId || root.packageName?.toString() != base.packageName) return TapResult.SCREEN_CHANGED
        return if (service?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK) == true) TapResult.SENT else TapResult.FAILED
    }

    override suspend fun perform(action: ScreenAction, target: TargetRef, observationVersion: Long): TapResult {
        val base = _observation.value?.takeIf { it.version == observationVersion } ?: return actionGateway("STALE_BEFORE_ACTION", TapResult.SCREEN_CHANGED)
        if (target.ocrFrameId != null || action is ScreenAction.Scroll) {
            if (!refreshVisual(base)) return actionGateway("VISUAL_CHECK_FAILED", TapResult.FAILED)
            if (_observation.value?.version != observationVersion) return actionGateway("VISUAL_CHANGED", TapResult.SCREEN_CHANGED)
            if (target.ocrFrameId != null && (visualVersion != observationVersion || cachedOcr?.ocr?.frameId != target.ocrFrameId)) return actionGateway("OCR_FRAME_MISMATCH", TapResult.FAILED)
        }
        val result = performDirect(action, target, observationVersion)
        if (result == TapResult.SENT && action is ScreenAction.Scroll) awaitStill(base)
        return result
    }

    private fun performDirect(action: ScreenAction, target: TargetRef, observationVersion: Long): TapResult {
        refresh()
        if (_observation.value?.version != observationVersion) return TapResult.SCREEN_CHANGED
        if (target.ocrFrameId != null) return gestureTap(target, observationVersion, action)
        val root = activeTargetRoot() ?: return TapResult.SCREEN_CHANGED
        val matches = mutableListOf<AccessibilityNodeInfo>()
        walk(root) { node, clickableOwner, _ ->
            val owner = when (action) {
                ScreenAction.Click -> clickableOwner
                is ScreenAction.SetText -> node.takeIf { it.isEditable }
                is ScreenAction.Scroll -> node.takeIf { it.isScrollable }
            }
            if (owner != null && owner.isEnabled && target.matches(copyNode(node, owner))) {
                matches += owner
            }
        }
        val node = matches.distinct().singleOrNull() ?: return actionGateway("TARGET_NOT_UNIQUE_AT_ACTION", TapResult.FAILED)
        if (action is ScreenAction.Scroll && Build.VERSION.SDK_INT >= 24) {
            val b = Rect().also(node::getBoundsInScreen)
            val start = if (action.forward) 0.8f else 0.3f
            val end = if (action.forward) 0.3f else 0.8f
            val path = Path().apply {
                if (action.horizontal) {
                    moveTo(b.left + b.width() * start, b.exactCenterY())
                    lineTo(b.left + b.width() * end, b.exactCenterY())
                } else {
                    moveTo(b.exactCenterX(), b.top + b.height() * start)
                    lineTo(b.exactCenterX(), b.top + b.height() * end)
                }
            }
            val gesture = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 400)).build()
            return if (service?.dispatchGesture(gesture, null, null) == true) TapResult.SENT else actionGateway("DISPATCH_REJECTED", TapResult.FAILED)
        }
        val sent = when (action) {
            ScreenAction.Click -> node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            is ScreenAction.SetText -> node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, action.value)
            })
            is ScreenAction.Scroll -> node.performAction(if (action.forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
        }
        return if (sent) TapResult.SENT else actionGateway("DISPATCH_REJECTED", TapResult.FAILED)
    }

    private fun gestureTap(target: TargetRef, version: Long, action: ScreenAction): TapResult {
        if (Build.VERSION.SDK_INT < 24 || action != ScreenAction.Click) return TapResult.FAILED
        val cached = cachedOcr?.takeIf { it.version == version } ?: return actionGateway("OCR_CACHE_STALE", TapResult.SCREEN_CHANGED)
        if (!ocrTiming.isFresh(capturedAt, SystemClock.elapsedRealtime())) return actionGateway("OCR_EXPIRED", TapResult.SCREEN_CHANGED)
        val node = cached.findUnique(target) ?: return actionGateway("TARGET_NOT_UNIQUE_AT_ACTION", TapResult.FAILED)
        if (!cached.windowBounds.contains(node.bounds)) return actionGateway("TARGET_OUTSIDE_WINDOW", TapResult.FAILED)
        val path = Path().apply { moveTo((node.bounds.left + node.bounds.right) / 2f, (node.bounds.top + node.bounds.bottom) / 2f) }
        val gesture = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 80)).build()
        return if (service?.dispatchGesture(gesture, null, null) == true) TapResult.SENT else actionGateway("DISPATCH_REJECTED", TapResult.FAILED)
    }

    override suspend fun readOcr(base: ScreenObservation): ScreenObservation {
        val engine = ocrEngine ?: return base.copy(ocrFailure = EngineError.NOT_AVAILABLE).also { readDiscarded("OCR_NOT_CONFIGURED") }
        service ?: return base.also { readDiscarded("NO_SERVICE") }
        if (Build.VERSION.SDK_INT < 30) return base.copy(ocrFailure = EngineError.NOT_AVAILABLE).also { readDiscarded("CAPTURE_UNSUPPORTED_API") }
        refresh()
        if (_observation.value?.version != base.version) return base.also { readDiscarded("STALE_BEFORE_CAPTURE") }
        // API 34 이상은 창만 캡처한다. API 30~33은 안내를 잠시 숨기고 대상 창 영역만 잘라 사용한다.
        val image = captureFrame(base, "OCR") ?: return if (lastCaptureError in PERMANENT_CAPTURE_ERRORS) {
            readDiscarded("CAPTURE_DENIED")
            base.copy(ocrFailure = EngineError.NOT_AVAILABLE)
        } else base
        capturedAt = SystemClock.elapsedRealtime()
        val id = ++frameId
        try {
            refresh()
            if (_observation.value?.version != base.version) return base.also { readDiscarded("STALE_AFTER_CAPTURE", id) }
            val digest = fingerprint(image)
            diagnostics?.readStage(DiagnosticPhase.ENGINE)
            diagnostics?.engineStarted(id)
            val engineStartedAt = diagnostics?.now() ?: 0
            val result = try {
                withTimeoutOrNull(ocrTiming.recognitionTimeoutMillis) { engine.recognize(OcrRequest(id, image)) }
            } catch (cancelled: CancellationException) {
                diagnostics?.engineFinished(id, "CANCELLED", engineStartedAt, null)
                throw cancelled
            }
            currentCoroutineContext().ensureActive()
            diagnostics?.engineFinished(id, when (result) {
                null -> "TIMEOUT"
                is EngineResult.Failure -> "FAILURE_${result.error}"
                is EngineResult.Success -> "SUCCESS"
            }, engineStartedAt, (result as? EngineResult.Success)?.value?.lines?.size)
            diagnostics?.readStage(DiagnosticPhase.READ)
            refresh()
            if (result == null) return base.copy(ocrFailure = EngineError.TIMEOUT)
            if (result is EngineResult.Failure) return base.copy(ocrFailure = result.error)
            val ocr = (result as? EngineResult.Success)?.let {
                OcrFrameMapping.map(it.value, id, image.width, image.height, base, _observation.value)
            } ?: return base.also { readDiscarded("MAPPING_REJECTED", id) }
            if (!ocrTiming.isFresh(capturedAt, SystemClock.elapsedRealtime())) return base.also { readDiscarded("OCR_EXPIRED", id) }
            visualVersion = base.version
            visualDigest = digest
            return base.copy(ocr = ocr).also { cachedOcr = it }
        } finally {
            image.recycle()
        }
    }

    override suspend fun refreshVisual(base: ScreenObservation): Boolean {
        if (Build.VERSION.SDK_INT < 30) return false
        if (_observation.value?.version != base.version) return true
        val image = captureFrame(base, "VISUAL") ?: run { cachedOcr = null; visualDigest = null; return false }
        try {
            val digest = fingerprint(image)
            refresh()
            val current = _observation.value?.takeIf { it.version == base.version } ?: return true
            if (visualVersion == base.version && visualDigest?.contentEquals(digest) == false) {
                cachedOcr = null
                _observation.value = current.copy(version = ++version)
                diagnostics?.event("visual.changed", "observationVersion" to version, "previousVersion" to base.version)
            }
            visualVersion = _observation.value?.version ?: -1
            visualDigest = digest
            return true
        } finally { image.recycle() }
    }

    private suspend fun captureFrame(base: ScreenObservation, purpose: String): Bitmap? = captureMutex.withLock {
        diagnostics?.readStage(DiagnosticPhase.CAPTURE)
        diagnostics?.captureRequested(purpose, base.version)
        val startedAt = diagnostics?.now() ?: 0
        val connectedService = service ?: return@withLock captureFailed("NO_SERVICE", startedAt)
        if (Build.VERSION.SDK_INT < 30) return@withLock captureFailed("CAPTURE_UNSUPPORTED_API", startedAt)
        val hide = setCaptureHidden
        try {
            val remaining = ocrTiming.captureIntervalMillis - (SystemClock.elapsedRealtime() - lastCaptureAt)
            if (remaining > 0) delay(remaining)
            if (Build.VERSION.SDK_INT < 34) { hide(true); delay(120) }
            refresh()
            if (_observation.value?.version != base.version) captureFailed("CAPTURE_STALE", startedAt)
            else {
                lastCaptureAt = SystemClock.elapsedRealtime()
                val outcome = try {
                    withTimeoutOrNull(ocrTiming.captureTimeoutMillis) { capture(connectedService, base) }
                } catch (cancelled: CancellationException) {
                    // 세션 마감·중단으로 취소돼도 요청만 남고 원인이 비지 않게 한다.
                    captureFailed("CAPTURE_CANCELLED", startedAt)
                    throw cancelled
                }
                val image = outcome?.image
                when {
                    outcome == null -> captureFailed("CAPTURE_TIMEOUT", startedAt)
                    image == null -> captureFailed(outcome.failure ?: "CAPTURE_FAILED", startedAt, outcome.errorCode)
                    else -> image.also {
                        lastCaptureError = null
                        diagnostics?.captureFinished("OK", startedAt, width = it.width, height = it.height)
                    }
                }
            }
        } finally { hide(false) }
    }

    /** 스크롤 뒤 픽셀 지문이 두 번 연속 같을 때까지 최대 [STILL_SAMPLES]회 본다. 바뀌면 관찰 버전을 올린다. */
    override suspend fun awaitStill(base: ScreenObservation) {
        if (Build.VERSION.SDK_INT < 30) { delay(500); return }
        var previous: ByteArray? = null
        repeat(STILL_SAMPLES) {
            delay(STILL_INTERVAL_MILLIS)
            val current = _observation.value ?: return
            val image = captureFrame(current, "STILL") ?: return
            val digest = try { fingerprint(image) } finally { image.recycle() }
            refresh()
            val latest = _observation.value?.takeIf { it.version == current.version } ?: return
            if (visualVersion == latest.version && visualDigest?.contentEquals(digest) == false) {
                cachedOcr = null
                _observation.value = latest.copy(version = ++version)
                diagnostics?.event("visual.changed", "observationVersion" to version, "previousVersion" to latest.version)
            }
            visualVersion = _observation.value?.version ?: -1
            visualDigest = digest
            if (previous?.contentEquals(digest) == true) {
                diagnostics?.event("visual.still", "samples" to it + 1)
                return
            }
            previous = digest
        }
        diagnostics?.event("visual.unsettled", "samples" to STILL_SAMPLES)
    }

    private fun captureFailed(result: String, startedAt: Long, errorCode: Int? = null): Bitmap? {
        lastCaptureError = errorCode
        diagnostics?.captureFinished(result, startedAt, errorCode)
        return null
    }

    private fun readDiscarded(reason: String, frameId: Long? = null) {
        diagnostics?.event("ocr.discarded", "reasonCode" to reason, "frameId" to frameId)
    }

    private fun actionGateway(reason: String, result: TapResult): TapResult {
        diagnostics?.event("action.gateway", "reasonCode" to reason, "result" to result)
        return result
    }

    /** 캡처 실패 원인 코드를 잃지 않기 위한 내부 결과. 이미지는 호출자가 해제한다. */
    private class CaptureOutcome(val image: Bitmap?, val failure: String? = null, val errorCode: Int? = null)

    /** 지문만 메모리에 두며 화면과 픽셀을 로그나 파일로 내보내지 않는다. */
    private suspend fun fingerprint(image: Bitmap): ByteArray = withContext(Dispatchers.Default) {
        val digest = MessageDigest.getInstance("SHA-256")
        val row = IntArray(image.width)
        val bytes = ByteBuffer.allocate(image.width * 4)
        for (y in 0 until image.height) {
            currentCoroutineContext().ensureActive()
            image.getPixels(row, 0, image.width, 0, y, image.width, 1)
            bytes.asIntBuffer().put(row)
            digest.update(bytes.array())
        }
        digest.digest()
    }

    @RequiresApi(30)
    private suspend fun capture(service: AccessibilityService, base: ScreenObservation): CaptureOutcome = suspendCancellableCoroutine { continuation ->
        val callback = object : AccessibilityService.TakeScreenshotCallback {
            override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                var bitmap = result.hardwareBuffer.use { buffer ->
                    val hardware = Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)
                    try { hardware?.copy(Bitmap.Config.ARGB_8888, false) } finally { hardware?.recycle() }
                }
                var failure = if (bitmap == null) "CAPTURE_COPY_FAILED" else null
                if (Build.VERSION.SDK_INT < 34 && bitmap != null) {
                    val full = bitmap
                    val b = base.windowBounds
                    bitmap = if (ScreenBounds(0, 0, full.width, full.height).contains(b)) {
                        Bitmap.createBitmap(full, b.left, b.top, b.width, b.height)
                    } else null
                    if (bitmap == null) failure = "CAPTURE_CROP_REJECTED"
                    if (bitmap !== full) full.recycle()
                }
                continuation.resume(CaptureOutcome(bitmap, failure), onCancellation = { _, value, _ -> value.image?.recycle() })
            }
            override fun onFailure(errorCode: Int) {
                if (continuation.isActive) continuation.resume(CaptureOutcome(null, "CAPTURE_ERROR", errorCode), onCancellation = { _, _, _ -> })
            }
        }
        if (Build.VERSION.SDK_INT >= 34) service.takeScreenshotOfWindow(base.windowId, service.mainExecutor, callback)
        else service.takeScreenshot(Display.DEFAULT_DISPLAY, service.mainExecutor, callback)
    }

    /** 앱 화면이 떠 있지 않고, 오버레이를 제외한 활성 앱 창이 허용된 대상일 때만 루트를 돌려준다. */
    private fun activeTargetRoot(): AccessibilityNodeInfo? {
        if (ownUiVisible.value) { diagnose("own-ui"); unavailableReason = "OWN_UI"; return null }
        val windows = service?.windows ?: run { unavailableReason = "NO_SERVICE"; return null }
        val active = windows.firstOrNull {
            it.type == AccessibilityWindowInfo.TYPE_APPLICATION && (it.isActive || it.isFocused)
        } ?: run {
            diagnose("no-active-application windows=${windows.map { "${it.id}:${it.type}:${it.isActive}:${it.isFocused}" }}")
            unavailableReason = "NO_ACTIVE_APPLICATION"
            return null
        }
        val root = active.root ?: run { diagnose("no-root window=${active.id}"); unavailableReason = "NO_ROOT"; return null }
        val allowed = root.packageName?.toString() in targetPackages
        diagnose("root window=${active.id} allowed=$allowed")
        if (!allowed) unavailableReason = "EXTERNAL_APP"
        return root.takeIf { allowed }
    }

    /** 화면/역명/음성은 기록하지 않는다. 실제 창 전환 문제를 확인하는 개발 빌드 진단이다. */
    private fun diagnose(value: String) {
        if (value == lastDiagnostic) return
        lastDiagnostic = value
        if (((service?.applicationInfo?.flags ?: 0) and ApplicationInfo.FLAG_DEBUGGABLE) != 0) Log.d("BaroScreen", value)
    }

    private fun copyNodes(root: AccessibilityNodeInfo): List<ObservedNode> {
        val nodes = mutableListOf<ObservedNode>()
        lastTruncated = walk(root) { node, clickableOwner, selectionOwner ->
            val text = node.text?.toString()
            val description = node.contentDescription?.toString()
            if (text != null || description != null || clickableOwner != null || node.isEditable || node.isScrollable) {
                val area = if (node.isEditable || node.isScrollable) node else clickableOwner ?: selectionOwner ?: node
                nodes += copyNode(node, area, selectionOwner?.let { it.isChecked || it.isSelected } ?: false)
            }
        }
        return nodes
    }

    private fun copyNode(node: AccessibilityNodeInfo, area: AccessibilityNodeInfo, checked: Boolean = false): ObservedNode {
        val rect = Rect().also(area::getBoundsInScreen)
        return ObservedNode(node.text?.toString(), node.contentDescription?.toString(), area.isClickable,
            area.isEnabled, ScreenBounds(rect.left, rect.top, rect.right, rect.bottom),
            checked || area.isChecked || area.isSelected, node.isEditable || area.isEditable, node.isScrollable, node.viewIdResourceName)
    }

    /**
     * 글자 노드와 클릭 가능한 노드가 분리된 화면이 있으므로,
     * 각 노드와 함께 자신 또는 가장 가까운 클릭 가능 조상을 전달한다.
     */
    /** [MAX_NODES]에서 순회를 멈춰 일부만 읽었으면 true. */
    private fun walk(
        root: AccessibilityNodeInfo,
        visit: (node: AccessibilityNodeInfo, clickableOwner: AccessibilityNodeInfo?, selectionOwner: AccessibilityNodeInfo?) -> Unit,
    ): Boolean {
        val pending = ArrayDeque<Triple<AccessibilityNodeInfo, AccessibilityNodeInfo?, AccessibilityNodeInfo?>>()
        pending.addLast(Triple(root, null, null))
        var count = 0
        val overlays = ownOverlayBounds()
        while (pending.isNotEmpty() && count < MAX_NODES) {
            val (node, inheritedOwner, inheritedSelection) = pending.removeFirst()
            count++
            // 대상 앱이 변경 이벤트를 보내지 않으면 노드 캐시가 옛 값을 돌려주므로 최신 값으로 읽는다.
            if (!node.refresh()) continue
            val owner = if (node.isClickable) node else inheritedOwner
            val selection = if (node.isCheckable || node.isSelected) node else inheritedSelection
            if (node.isVisibleToUser || coveredOnlyByOwnOverlay(node, overlays)) visit(node, owner, selection)
            for (index in 0 until node.childCount) {
                node.getChild(index)?.let { pending.addLast(Triple(it, owner, selection)) }
            }
        }
        return pending.isNotEmpty()
    }

    /**
     * 안드로이드는 위에 뜬 창에 가려진 항목을 ‘사용자에게 안 보임’으로 보고한다. 우리 안내 카드가 대상 앱 버튼을
     * 덮어 앱이 스스로 버튼을 못 찾는 일을 막는다(2026-11-09 실기기: 인원 창 ‘선택 완료’). 화면 밖으로 스크롤돼
     * 안 보이는 항목은 우리 오버레이 영역과 겹치지 않으므로 계속 제외한다.
     */
    private fun coveredOnlyByOwnOverlay(node: AccessibilityNodeInfo, overlays: List<ScreenBounds>): Boolean {
        if (overlays.isEmpty()) return false
        val rect = Rect().also(node::getBoundsInScreen)
        if (rect.isEmpty) return false
        val metrics = service?.resources?.displayMetrics ?: return false
        if (rect.left < 0 || rect.top < 0 || rect.right > metrics.widthPixels || rect.bottom > metrics.heightPixels) return false
        return overlays.any { o -> rect.left < o.right && o.left < rect.right && rect.top < o.bottom && o.top < rect.bottom }
    }

    private companion object {
        const val MAX_NODES = 500
        const val STILL_SAMPLES = 5
        const val STILL_INTERVAL_MILLIS = 300L
        /** AccessibilityService.ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS(2), _SECURE_WINDOW(6). */
        val PERMANENT_CAPTURE_ERRORS = setOf(2, 6)
    }
}
