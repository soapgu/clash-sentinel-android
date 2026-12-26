package com.soapgu.clashsentinel

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.soapgu.clashsentinel.ui.ClashSentinelApp
import com.soapgu.clashsentinel.ui.theme.ClashSentinelTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ClashSentinelTheme {
                ClashSentinelApp()
            }
        }
    }
}
