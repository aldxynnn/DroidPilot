package com.aldxynnnn.droidpilot.service

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.aldxynnnn.droidpilot.DroidPilotApplication
import com.aldxynnnn.droidpilot.assist.AssistOverlayActivity
import com.aldxynnnn.droidpilot.core.model.AgentState

/**
 * Quick Settings Tile (`DroidPilot`) untuk memanggil [AssistOverlayActivity] dalam 1-tap
 * dari panel Quick Settings Android di mana saja.
 */
class DroidPilotTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        val tile = qsTile ?: return
        val status = (application as? DroidPilotApplication)
            ?.container
            ?.agentOrchestrator
            ?.uiState
            ?.value
            ?.status
            ?: AgentState.IDLE

        val isAgentActive = status == AgentState.RUNNING ||
            status == AgentState.GUIDING ||
            status == AgentState.PAUSED ||
            status == AgentState.WAITING_CONFIRMATION

        tile.state = if (isAgentActive) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (isAgentActive) "Agen Aktif" else "Ketuk untuk bicara"
        }
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        unlockAndRun {
            val launchIntent = Intent(this, AssistOverlayActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pendingIntent = PendingIntent.getActivity(
                    this,
                    REQUEST_CODE_TILE,
                    launchIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                startActivityAndCollapse(pendingIntent)
            } else {
                startActivityAndCollapseLegacy(launchIntent)
            }
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    private fun startActivityAndCollapseLegacy(launchIntent: Intent) {
        startActivityAndCollapse(launchIntent)
    }

    private companion object {
        const val REQUEST_CODE_TILE = 401
    }
}
