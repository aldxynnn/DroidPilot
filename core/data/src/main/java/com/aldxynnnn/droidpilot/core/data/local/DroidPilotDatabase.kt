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
            title = "Cek Sisa Storage",
            description = "Buka Settings perangkat dan periksa kapasitas penyimpanan internal.",
            prompt = "Buka aplikasi Settings HP ini, cek sisa penyimpanan internal, lalu laporkan hasilnya.",
            iconName = "storage",
            isBuiltIn = true,
        ),
        RoutineEntity(
            title = "Cek Kurs USD ke IDR",
            description = "Buka Chrome, cari kurs dolar hari ini, lalu buat ringkasannya.",
            prompt = "Buka Chrome, cari kurs USD ke IDR hari ini, lalu rangkum hasilnya.",
            iconName = "search",
            isBuiltIn = true,
        ),
        RoutineEntity(
            title = "Cek Status Baterai",
            description = "Periksa persentase baterai dan informasi penggunaan daya di Settings.",
            prompt = "Buka aplikasi Settings, masuk ke menu Baterai, dan laporkan sisa daya serta status penggunaan baterai.",
            iconName = "battery",
            isBuiltIn = true,
        ),
    )
}
