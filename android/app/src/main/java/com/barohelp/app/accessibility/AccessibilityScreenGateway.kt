package com.barohelp.app.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.pm.PackageManager
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.barohelp.app.model.AllowedAction
import com.barohelp.app.perception.ObservedNode
import com.barohelp.app.perception.ScreenBounds
import com.barohelp.app.perception.ScreenObservation
import com.barohelp.app.perception.TargetRef
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 허용된 화면 하나를 접근성 정보로 읽고 조작한다.
 * 대상이 아닌 앱은 패키지 이름만 비교하며 트리를 복사하지 않는다. 노드 객체는 이 클래스 밖으로 나가지 않는다.
 * 호출은 메인 스레드에서 한다.
 */
class AccessibilityScreenGateway(private val targets: List<ScreenTarget>) : ScreenGateway {
    private val _connected = MutableStateFlow(false)
    override val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _observation = MutableStateFlow<ScreenObservation?>(null)
    override val observation: StateFlow<ScreenObservation?> = _observation.asStateFlow()

    private var service: AccessibilityService? = null
    private var version = 0L
    private val lastActivityByPackage = mutableMapOf<String, String>()

    fun bind(service: AccessibilityService) {
        this.service = service
        _connected.value = true
    }

    fun unbind() {
        service = null
        lastActivityByPackage.clear()
        _observation.value = null
        _connected.value = false
    }

    fun onWindowStateChanged(packageName: String?, className: String?) {
        if (packageName == null || className == null) return
        if (targets.none { it.packageName == packageName }) return
        val isActivity = try {
            service?.packageManager?.getActivityInfo(ComponentName(packageName, className), 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
        if (isActivity) lastActivityByPackage[packageName] = className
    }

    fun refresh() {
        val root = activeTargetRoot()
        if (root == null) {
            _observation.value = null
            return
        }
        val nodes = copyNodes(root)
        // 창이 바뀌는 순간에는 활성 창에서 노드가 하나도 읽히지 않는다. 이는 화면 관찰이 아니다.
        if (nodes.isEmpty()) {
            _observation.value = null
            return
        }
        val packageName = root.packageName.toString()
        val current = _observation.value
        if (current != null && current.packageName == packageName && current.nodes == nodes) return
        _observation.value = ScreenObservation(++version, packageName, nodes)
    }

    override fun perform(command: ScreenCommand): DispatchResult {
        if (service == null) return DispatchResult.UNAVAILABLE
        if (command.action != AllowedAction.TAP) return DispatchResult.REJECTED
        refresh()
        val current = _observation.value ?: return DispatchResult.SCREEN_CHANGED
        if (current.version != command.observationVersion) return DispatchResult.SCREEN_CHANGED
        val root = activeTargetRoot() ?: return DispatchResult.SCREEN_CHANGED
        val matches = mutableListOf<AccessibilityNodeInfo>()
        walk(root) { node, clickableOwner ->
            if (clickableOwner != null && clickableOwner.isEnabled && command.target.matches(node)) {
                matches += clickableOwner
            }
        }
        val node = matches.distinct().singleOrNull() ?: return DispatchResult.TARGET_NOT_FOUND
        return if (node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            DispatchResult.DISPATCHED
        } else {
            DispatchResult.REJECTED
        }
    }

    private fun TargetRef.matches(node: AccessibilityNodeInfo): Boolean =
        matches(node.text, node.contentDescription)

    /** 오버레이를 제외한 활성 앱 창이 허용된 대상일 때만 루트를 돌려준다. */
    private fun activeTargetRoot(): AccessibilityNodeInfo? {
        val windows = service?.windows ?: return null
        val active = windows.firstOrNull {
            it.type == AccessibilityWindowInfo.TYPE_APPLICATION && (it.isActive || it.isFocused)
        } ?: return null
        val root = active.root ?: return null
        val packageName = root.packageName?.toString() ?: return null
        val activity = lastActivityByPackage[packageName]
        val allowed = targets.any { target ->
            target.packageName == packageName &&
                (target.activityClass == null || target.activityClass == activity)
        }
        return root.takeIf { allowed }
    }

    private fun copyNodes(root: AccessibilityNodeInfo): List<ObservedNode> {
        val nodes = mutableListOf<ObservedNode>()
        val rect = Rect()
        walk(root) { node, clickableOwner ->
            val text = node.text?.toString()
            val description = node.contentDescription?.toString()
            if (text != null || description != null || clickableOwner != null) {
                val area = clickableOwner ?: node
                area.getBoundsInScreen(rect)
                nodes += ObservedNode(
                    text = text,
                    description = description,
                    clickable = clickableOwner != null,
                    enabled = area.isEnabled,
                    bounds = ScreenBounds(rect.left, rect.top, rect.right, rect.bottom),
                )
            }
        }
        return nodes
    }

    /**
     * 글자 노드와 클릭 가능한 노드가 분리된 화면이 있으므로,
     * 각 노드와 함께 자신 또는 가장 가까운 클릭 가능 조상을 전달한다.
     */
    private fun walk(
        root: AccessibilityNodeInfo,
        visit: (node: AccessibilityNodeInfo, clickableOwner: AccessibilityNodeInfo?) -> Unit,
    ) {
        val pending = ArrayDeque<Pair<AccessibilityNodeInfo, AccessibilityNodeInfo?>>()
        pending.addLast(root to null)
        var count = 0
        while (pending.isNotEmpty() && count < MAX_NODES) {
            val (node, inheritedOwner) = pending.removeFirst()
            count++
            // 대상 앱이 변경 이벤트를 보내지 않으면 노드 캐시가 옛 값을 돌려주므로 최신 값으로 읽는다.
            if (!node.refresh()) continue
            val owner = if (node.isClickable) node else inheritedOwner
            if (node.isVisibleToUser) visit(node, owner)
            for (index in 0 until node.childCount) {
                node.getChild(index)?.let { pending.addLast(it to owner) }
            }
        }
    }

    private companion object {
        const val MAX_NODES = 500
    }
}

/** 도움을 허용한 화면. [activityClass]가 null이면 패키지 전체를 뜻한다. */
data class ScreenTarget(val packageName: String, val activityClass: String? = null)
