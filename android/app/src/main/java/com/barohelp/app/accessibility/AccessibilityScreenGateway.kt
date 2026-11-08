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
) : ScreenGateway {
    private val _connected = MutableStateFlow(false)
    override val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _observation = MutableStateFlow<ScreenObservation?>(null)
    override val observation: StateFlow<ScreenObservation?> = _observation.asStateFlow()

    private var service: AccessibilityService? = null
    private var version = 0L
    private var frameId = 0L
    private var cachedOcr: ScreenObservation? = null
    private var capturedAt = 0L
    private var lastDiagnostic: String? = null
    private var setCaptureHidden: (Boolean) -> Unit = {}
    private var visualVersion = -1L
    private var visualDigest: ByteArray? = null
    private val captureMutex = Mutex()
    private var lastCaptureAt = 0L

    fun bind(service: AccessibilityService, setCaptureHidden: (Boolean) -> Unit = {}) {
        this.service = service
        this.setCaptureHidden = setCaptureHidden
        _connected.value = true
    }

    fun unbind() {
        service = null
        setCaptureHidden = {}
        _observation.value = null
        cachedOcr = null
        _connected.value = false
    }

    // shortcut: 메인 스레드 동기 호출이고 노드마다 refresh로 IPC가 생긴다. 큰 화면·느린 앱에서는 B와 중단이 늦을 수 있어 외부 앱 연결 전에 측정한다.
    override fun refresh() {
        val root = activeTargetRoot()
        if (root == null) {
            _observation.value = null
            cachedOcr = null
            return
        }
        val nodes = copyNodes(root)
        // 창 전환 중에는 노드가 없거나 설명만 있는 비조작 노드 하나만 남는다. 완성된 화면으로 쓰지 않는다.
        if (nodes.isEmpty() || isTransitionPlaceholder(nodes)) {
            diagnose("incomplete-nodes window=${root.windowId} nodes=${nodes.size}")
            _observation.value = null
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
    }

    override fun tap(target: TargetRef, observationVersion: Long): TapResult =
        if (target.ocrFrameId == null) performDirect(ScreenAction.Click, target, observationVersion) else TapResult.FAILED

    override suspend fun perform(action: ScreenAction, target: TargetRef, observationVersion: Long): TapResult {
        val base = _observation.value?.takeIf { it.version == observationVersion } ?: return TapResult.SCREEN_CHANGED
        if (target.ocrFrameId != null || action is ScreenAction.Scroll) {
            if (!refreshVisual(base)) return TapResult.FAILED
            if (_observation.value?.version != observationVersion) return TapResult.SCREEN_CHANGED
            if (target.ocrFrameId != null && (visualVersion != observationVersion || cachedOcr?.ocr?.frameId != target.ocrFrameId)) return TapResult.FAILED
        }
        val result = performDirect(action, target, observationVersion)
        if (result == TapResult.SENT && action is ScreenAction.Scroll) {
            delay(500)
            refreshVisual(base)
        }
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
        val node = matches.distinct().singleOrNull() ?: return TapResult.FAILED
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
            return if (service?.dispatchGesture(gesture, null, null) == true) TapResult.SENT else TapResult.FAILED
        }
        val sent = when (action) {
            ScreenAction.Click -> node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            is ScreenAction.SetText -> node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, action.value)
            })
            is ScreenAction.Scroll -> node.performAction(if (action.forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
        }
        return if (sent) TapResult.SENT else TapResult.FAILED
    }

    private fun gestureTap(target: TargetRef, version: Long, action: ScreenAction): TapResult {
        if (Build.VERSION.SDK_INT < 24 || action != ScreenAction.Click) return TapResult.FAILED
        val cached = cachedOcr?.takeIf { it.version == version } ?: return TapResult.SCREEN_CHANGED
        if (!ocrTiming.isFresh(capturedAt, SystemClock.elapsedRealtime())) return TapResult.SCREEN_CHANGED
        val node = cached.findUnique(target) ?: return TapResult.FAILED
        if (!cached.windowBounds.contains(node.bounds)) return TapResult.FAILED
        val path = Path().apply { moveTo((node.bounds.left + node.bounds.right) / 2f, (node.bounds.top + node.bounds.bottom) / 2f) }
        val gesture = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 80)).build()
        return if (service?.dispatchGesture(gesture, null, null) == true) TapResult.SENT else TapResult.FAILED
    }

    override suspend fun readOcr(base: ScreenObservation): ScreenObservation {
        val engine = ocrEngine ?: return base.copy(ocrFailure = EngineError.NOT_AVAILABLE)
        service ?: return base
        if (Build.VERSION.SDK_INT < 30) return base.copy(ocrFailure = EngineError.NOT_AVAILABLE)
        refresh()
        if (_observation.value?.version != base.version) return base
        // API 34 이상은 창만 캡처한다. API 30~33은 안내를 잠시 숨기고 대상 창 영역만 잘라 사용한다.
        val image = captureFrame(base) ?: return base
        capturedAt = SystemClock.elapsedRealtime()
        val id = ++frameId
        try {
            refresh()
            if (_observation.value?.version != base.version) return base
            val digest = fingerprint(image)
            val result = withTimeoutOrNull(ocrTiming.recognitionTimeoutMillis) { engine.recognize(OcrRequest(id, image)) }
            currentCoroutineContext().ensureActive()
            refresh()
            if (result == null) return base.copy(ocrFailure = EngineError.TIMEOUT)
            if (result is EngineResult.Failure) return base.copy(ocrFailure = result.error)
            val ocr = (result as? EngineResult.Success)?.let {
                OcrFrameMapping.map(it.value, id, image.width, image.height, base, _observation.value)
            } ?: return base
            if (!ocrTiming.isFresh(capturedAt, SystemClock.elapsedRealtime())) return base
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
        val image = captureFrame(base) ?: run { cachedOcr = null; visualDigest = null; return false }
        try {
            val digest = fingerprint(image)
            refresh()
            val current = _observation.value?.takeIf { it.version == base.version } ?: return true
            if (visualVersion == base.version && visualDigest?.contentEquals(digest) == false) {
                cachedOcr = null
                _observation.value = current.copy(version = ++version)
            }
            visualVersion = _observation.value?.version ?: -1
            visualDigest = digest
            return true
        } finally { image.recycle() }
    }

    private suspend fun captureFrame(base: ScreenObservation): Bitmap? = captureMutex.withLock {
        val connectedService = service ?: return@withLock null
        if (Build.VERSION.SDK_INT < 30) return@withLock null
        val hide = setCaptureHidden
        try {
            val remaining = ocrTiming.captureIntervalMillis - (SystemClock.elapsedRealtime() - lastCaptureAt)
            if (remaining > 0) delay(remaining)
            if (Build.VERSION.SDK_INT < 34) { hide(true); delay(120) }
            refresh()
            if (_observation.value?.version != base.version) null
            else {
                lastCaptureAt = SystemClock.elapsedRealtime()
                withTimeoutOrNull(ocrTiming.captureTimeoutMillis) { capture(connectedService, base) }
            }
        } finally { hide(false) }
    }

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
    private suspend fun capture(service: AccessibilityService, base: ScreenObservation): Bitmap? = suspendCancellableCoroutine { continuation ->
        val callback = object : AccessibilityService.TakeScreenshotCallback {
            override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                var bitmap = result.hardwareBuffer.use { buffer ->
                    val hardware = Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)
                    try { hardware?.copy(Bitmap.Config.ARGB_8888, false) } finally { hardware?.recycle() }
                }
                if (Build.VERSION.SDK_INT < 34 && bitmap != null) {
                    val full = bitmap
                    val b = base.windowBounds
                    bitmap = if (ScreenBounds(0, 0, full.width, full.height).contains(b)) {
                        Bitmap.createBitmap(full, b.left, b.top, b.width, b.height)
                    } else null
                    if (bitmap !== full) full.recycle()
                }
                continuation.resume(bitmap, onCancellation = { _, value, _ -> value?.recycle() })
            }
            override fun onFailure(errorCode: Int) { if (continuation.isActive) continuation.resume(null, onCancellation = { _, _, _ -> }) }
        }
        if (Build.VERSION.SDK_INT >= 34) service.takeScreenshotOfWindow(base.windowId, service.mainExecutor, callback)
        else service.takeScreenshot(Display.DEFAULT_DISPLAY, service.mainExecutor, callback)
    }

    /** 앱 화면이 떠 있지 않고, 오버레이를 제외한 활성 앱 창이 허용된 대상일 때만 루트를 돌려준다. */
    private fun activeTargetRoot(): AccessibilityNodeInfo? {
        if (ownUiVisible.value) { diagnose("own-ui"); return null }
        val windows = service?.windows ?: return null
        val active = windows.firstOrNull {
            it.type == AccessibilityWindowInfo.TYPE_APPLICATION && (it.isActive || it.isFocused)
        } ?: run { diagnose("no-active-application windows=${windows.map { "${it.id}:${it.type}:${it.isActive}:${it.isFocused}" }}"); return null }
        val root = active.root ?: run { diagnose("no-root window=${active.id}"); return null }
        val allowed = root.packageName?.toString() in targetPackages
        diagnose("root window=${active.id} allowed=$allowed")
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
        walk(root) { node, clickableOwner, selectionOwner ->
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
    private fun walk(
        root: AccessibilityNodeInfo,
        visit: (node: AccessibilityNodeInfo, clickableOwner: AccessibilityNodeInfo?, selectionOwner: AccessibilityNodeInfo?) -> Unit,
    ) {
        val pending = ArrayDeque<Triple<AccessibilityNodeInfo, AccessibilityNodeInfo?, AccessibilityNodeInfo?>>()
        pending.addLast(Triple(root, null, null))
        var count = 0
        while (pending.isNotEmpty() && count < MAX_NODES) {
            val (node, inheritedOwner, inheritedSelection) = pending.removeFirst()
            count++
            // 대상 앱이 변경 이벤트를 보내지 않으면 노드 캐시가 옛 값을 돌려주므로 최신 값으로 읽는다.
            if (!node.refresh()) continue
            val owner = if (node.isClickable) node else inheritedOwner
            val selection = if (node.isCheckable || node.isSelected) node else inheritedSelection
            if (node.isVisibleToUser) visit(node, owner, selection)
            for (index in 0 until node.childCount) {
                node.getChild(index)?.let { pending.addLast(Triple(it, owner, selection)) }
            }
        }
    }

    private companion object {
        const val MAX_NODES = 500
    }
}
