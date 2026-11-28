package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.controller.RgbControllerViewModel
import com.example.ui.RgbControlScreen
import com.example.ui.theme.G102RgbTheme

class MainActivity : ComponentActivity() {

    private val viewModel: RgbControllerViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        viewModel.onNewIntent(intent)

        setContent {
            G102RgbTheme {
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                RgbControlScreen(
                    uiState = uiState,
                    onToggleRgb = { enabled -> viewModel.setRgbEnabled(enabled) },
                    onRequestPermission = { viewModel.requestUsbPermission() },
                    onScanUsb = { viewModel.scanDevices() },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        viewModel.onNewIntent(intent)
    }
}
