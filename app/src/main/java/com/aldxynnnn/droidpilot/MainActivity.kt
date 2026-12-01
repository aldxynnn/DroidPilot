package com.aldxynnnn.droidpilot

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.aldxynnnn.droidpilot.ui.navigation.DroidPilotApp
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val appContainer = (application as DroidPilotApplication).container
        setContent {
            DroidPilotTheme {
                DroidPilotApp(container = appContainer)
            }
        }
    }
}
