package com.aldxynnnn.droidpilot

import android.app.Application
import android.util.Log
import com.aldxynnnn.droidpilot.di.AppContainer
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class DroidPilotApplication : Application() {
    private val uncaughtCoroutineHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e(TAG, "Uncaught error in DroidPilotApplication scope", throwable)
    }
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + uncaughtCoroutineHandler)

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        applicationScope.launch {
            runCatching { container.settingsRepository.ensureInitialized() }
                .onFailure { Log.e(TAG, "Failed to initialize SettingsRepository", it) }
            runCatching { container.database.seedDefaultRoutinesIfEmpty() }
                .onFailure { Log.e(TAG, "Failed to seed default routines", it) }
            runCatching { container.database.seedDefaultSkillsIfEmpty() }
                .onFailure { Log.e(TAG, "Failed to seed default skills", it) }
            runCatching { container.database.taskRunDao().markOrphanedRunningAsCancelled(System.currentTimeMillis()) }
                .onFailure { Log.e(TAG, "Failed to clean orphaned running tasks", it) }
        }
    }

    private companion object {
        const val TAG = "DroidPilotApp"
    }
}
