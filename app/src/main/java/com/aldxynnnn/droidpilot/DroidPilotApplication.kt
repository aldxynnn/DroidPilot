package com.aldxynnnn.droidpilot

import android.app.Application
import com.aldxynnnn.droidpilot.di.AppContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class DroidPilotApplication : Application() {
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        applicationScope.launch {
            container.settingsRepository.ensureInitialized()
            container.database.seedDefaultRoutinesIfEmpty()
            container.database.seedDefaultSkillsIfEmpty()
        }
    }
}
