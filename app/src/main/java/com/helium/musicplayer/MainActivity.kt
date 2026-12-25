package com.helium.musicplayer

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.helium.musicplayer.ui.HeliumApp
import com.helium.musicplayer.ui.HeliumViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: HeliumViewModel by viewModels {
        HeliumViewModel.Factory((application as HeliumApplication).container)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            HeliumApp(viewModel = viewModel)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }
}
