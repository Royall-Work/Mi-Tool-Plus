package com.maheshtechnicals.mitoolplus.royall.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.maheshtechnicals.mitoolplus.ui.theme.MiToolTheme
import com.maheshtechnicals.mitoolplus.viewmodel.MiToolViewModel

class RoyallAdbActivity : ComponentActivity() {

    private val viewModel: MiToolViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val themeMode by viewModel.themeMode.collectAsState()
            MiToolTheme(themeMode = themeMode) {
                RoyallAdbScreen(onBack = { finish() })
            }
        }
    }
}
