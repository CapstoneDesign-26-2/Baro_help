package com.barohelp.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.barohelp.app.ui.BaroHelpApp
import com.barohelp.app.ui.HelpViewModel

class MainActivity : ComponentActivity() {
    private val container get() = (application as BaroHelpApplication).container

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            BaroHelpApp(viewModel(factory = HelpViewModel.factory(container)))
        }
    }

    override fun onStart() {
        super.onStart()
        container.appForeground.value = true
    }

    override fun onStop() {
        container.appForeground.value = false
        super.onStop()
    }
}
