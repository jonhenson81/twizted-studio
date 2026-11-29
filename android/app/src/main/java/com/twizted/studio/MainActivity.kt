package com.twizted.studio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class MainActivity : ComponentActivity() {
    companion object {
        init { System.loadLibrary("twizted_llama") }
    }
    external fun nativeEngineVersion(): String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val engineVer = nativeEngineVersion()
        setContent {
            Box(
                modifier = Modifier.fillMaxSize().background(Color(0xFF0D0F12)).padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("TWIZTED STUDIO", color = Color(0xFFE6E8EC), fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                    Text("Native NDK Engine: $engineVer • OFFLINE", color = Color(0xFF38BDF8), fontSize = 13.sp)
                }
            }
        }
    }
}
