package com.aldxynnnn.droidpilot.core.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.aldxynnnn.droidpilot.core.data.local.dao.ActionStepDao
import com.aldxynnnn.droidpilot.core.data.local.dao.RoutineDao
import com.aldxynnnn.droidpilot.core.data.local.dao.TaskRunDao
import com.aldxynnnn.droidpilot.core.data.local.entity.ActionStepEntity
import com.aldxynnnn.droidpilot.core.data.local.entity.RoutineEntity
import com.aldxynnnn.droidpilot.core.data.local.entity.TaskRunEntity
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@Database(
    entities = [
        TaskRunEntity::class,
        ActionStepEntity::class,
        RoutineEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
@TypeConverters(DroidPilotConverters::class)
abstract class DroidPilotDatabase : RoomDatabase() {
    abstract fun taskRunDao(): TaskRunDao
    abstract fun actionStepDao(): ActionStepDao
    abstract fun routineDao(): RoutineDao

    suspend fun seedDefaultRoutinesIfEmpty() {
        seedMutex.withLock {
            if (routineDao().getCount() == 0) {
                routineDao().insertRoutines(DefaultRoutines.items)
            }
        }
    }

    companion object {
        private const val DATABASE_NAME = "droidpilot.db"

        @Volatile
        private var instance: DroidPilotDatabase? = null

        private val seedMutex = Mutex()

        fun getInstance(context: Context): DroidPilotDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    DroidPilotDatabase::class.java,
                    DATABASE_NAME,
                ).build().also { instance = it }
            }
        }
    }
}

object DefaultRoutines {
    val items: List<RoutineEntity> = listOf(
        RoutineEntity(
            title = "Cek Baterai & Storage",
            description = "Buka Settings perangkat untuk memeriksa sisa penyimpanan internal dan status baterai.",
            prompt = "Buka aplikasi Settings HP ini, cek sisa penyimpanan internal dan status baterai, lalu laporkan ringkasannya.",
            iconName = "storage",
            isBuiltIn = true,
        ),
        RoutineEntity(
            title = "Cari & Rangkum di Chrome",
            description = "Buka Chrome, cari kurs USD ke IDR hari ini, lalu buat ringkasannya.",
            prompt = "Buka Chrome, cari kurs USD ke IDR hari ini, lalu rangkum hasilnya secara singkat.",
            iconName = "search",
            isBuiltIn = true,
        ),
        RoutineEntity(
            title = "Bandingkan 2 Item di Chrome",
            description = "Buka Chrome dan bandingkan perbedaan utama antara Pixel 9 dan Samsung Galaxy S25.",
            prompt = "Buka Chrome, cari perbandingan singkat Pixel 9 dan Samsung Galaxy S25, lalu rangkum perbedaan utamanya.",
            iconName = "compare",
            isBuiltIn = true,
        ),
    )
}
