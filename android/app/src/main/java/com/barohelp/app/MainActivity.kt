package com.barohelp.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import com.barohelp.app.ui.BaroHelpApp

class MainActivity : ComponentActivity() {
    private val container get() = (application as BaroHelpApplication).container

    /** B 버튼으로 열면 시작 화면 없이 현재 화면 위에 패널만 띄운다. */
    private val openedFromOverlay = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        openedFromOverlay.value = intent.getBooleanExtra(EXTRA_FROM_OVERLAY, false)
        setContent {
            BaroHelpApp(
                container = container,
                overTargetScreen = openedFromOverlay.value,
                onLeave = { if (openedFromOverlay.value) finish() },
                onExit = {
                    container.session.exit()
                    container.screenGateway.disableService()
                    finishAndRemoveTask()
                },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openedFromOverlay.value = intent.getBooleanExtra(EXTRA_FROM_OVERLAY, false)
    }

    override fun onStart() {
        super.onStart()
        container.appForeground.value = true
    }

    override fun onStop() {
        container.appForeground.value = false
        super.onStop()
    }

    companion object {
        const val EXTRA_FROM_OVERLAY = "com.barohelp.app.FROM_OVERLAY"
    }
}
