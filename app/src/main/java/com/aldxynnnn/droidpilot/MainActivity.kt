package com.aldxynnnn.droidpilot

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.aldxynnnn.droidpilot.ui.navigation.DroidPilotApp
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme

class MainActivity : ComponentActivity() {

    private var requestedTab by mutableStateOf<String?>(null)
    private var requestedTabTrigger by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        consumeIntentTab(intent)
        val appContainer = (application as DroidPilotApplication).container
        setContent {
            DroidPilotTheme {
                DroidPilotApp(
                    container = appContainer,
                    requestedTab = requestedTab,
                    requestedTabTrigger = requestedTabTrigger,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeIntentTab(intent)
    }

    private fun consumeIntentTab(intent: Intent?) {
        val tab = intent?.getStringExtra(EXTRA_OPEN_TAB)?.trim()
        if (!tab.isNullOrEmpty()) {
            requestedTab = tab
            requestedTabTrigger++
        }
    }

    companion object {
        const val EXTRA_OPEN_TAB = "extra_open_tab"
        const val TAB_SKILLS = "skills"
    }
}
