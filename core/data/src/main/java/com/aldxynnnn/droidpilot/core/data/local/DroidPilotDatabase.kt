package com.aldxynnnn.droidpilot.core.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.aldxynnnn.droidpilot.core.data.local.dao.ActionStepDao
import com.aldxynnnn.droidpilot.core.data.local.dao.RoutineDao
import com.aldxynnnn.droidpilot.core.data.local.dao.SkillDao
import com.aldxynnnn.droidpilot.core.data.local.dao.TaskRunDao
import com.aldxynnnn.droidpilot.core.data.local.entity.ActionStepEntity
import com.aldxynnnn.droidpilot.core.data.local.entity.RoutineEntity
import com.aldxynnnn.droidpilot.core.data.local.entity.SkillEntity
import com.aldxynnnn.droidpilot.core.data.local.entity.SkillStepEntity
import com.aldxynnnn.droidpilot.core.data.local.entity.TaskRunEntity
import com.aldxynnnn.droidpilot.core.data.skills.SkillJsonCodec
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.SemanticSelector
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@Database(
    entities = [
        TaskRunEntity::class,
        ActionStepEntity::class,
        RoutineEntity::class,
        SkillEntity::class,
        SkillStepEntity::class,
    ],
    version = 2,
    exportSchema = false,
)
@TypeConverters(DroidPilotConverters::class)
abstract class DroidPilotDatabase : RoomDatabase() {
    abstract fun taskRunDao(): TaskRunDao
    abstract fun actionStepDao(): ActionStepDao
    abstract fun routineDao(): RoutineDao
    abstract fun skillDao(): SkillDao

    suspend fun seedDefaultRoutinesIfEmpty() {
        seedMutex.withLock {
            if (routineDao().getCount() == 0) {
                routineDao().insertRoutines(DefaultRoutines.items)
            }
        }
    }

    suspend fun seedDefaultSkillsIfEmpty() {
        seedSkillsMutex.withLock {
            if (skillDao().getSkillCount() == 0) {
                DefaultSkills.items.forEach { preset ->
                    skillDao().saveSkillWithSteps(preset.first, preset.second)
                }
            }
        }
    }

    companion object {
        private const val DATABASE_NAME = "droidpilot.db"

        @Volatile
        private var instance: DroidPilotDatabase? = null

        private val seedMutex = Mutex()
        private val seedSkillsMutex = Mutex()

        /**
         * Migrasi aman Room v1 -> v2 untuk menambahkan tabel Teach-by-Showing Semantic Skills
         * (`skills` & `skill_steps`) tanpa menghapus riwayat tugas atau rutinitas sebelumnya.
         */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `skills` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `targetPackage` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `runCount` INTEGER NOT NULL,
                        `successCount` INTEGER NOT NULL,
                        `totalZeroTokenSteps` INTEGER NOT NULL,
                        `totalHealedSteps` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `skill_steps` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `skillId` INTEGER NOT NULL,
                        `orderIndex` INTEGER NOT NULL,
                        `actionType` TEXT NOT NULL,
                        `semanticSelectorJson` TEXT NOT NULL,
                        `inputText` TEXT,
                        `parameterKey` TEXT,
                        `isSensitive` INTEGER NOT NULL,
                        FOREIGN KEY(`skillId`) REFERENCES `skills`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_skill_steps_skillId` ON `skill_steps` (`skillId`)",
                )
            }
        }

        fun getInstance(context: Context): DroidPilotDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    DroidPilotDatabase::class.java,
                    DATABASE_NAME,
                )
                    .addMigrations(MIGRATION_1_2)
                    .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                    .build()
                    .also { instance = it }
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

/**
 * 2 Preset Demo Semantic Skill bawaan agar pengguna dapat langsung menguji
 * replay deterministik, parameterisasi `{{query}}`, dan AI self-healing di Android Emulator.
 */
object DefaultSkills {
    private const val SETTINGS_PKG = "com.android.settings"

    val items: List<Pair<SkillEntity, List<SkillStepEntity>>> by lazy {
        val now = System.currentTimeMillis()
        listOf(
            SkillEntity(
                name = "Cek Baterai & Penyimpanan",
                description = "Skill 0-token bawaan: membuka Settings, mengetuk Battery, kembali, lalu mengetuk Storage secara deterministik.",
                targetPackage = SETTINGS_PKG,
                createdAt = now - 1_000L,
            ) to listOf(
                SkillStepEntity(
                    skillId = 0L,
                    orderIndex = 0,
                    actionType = AgentActionType.OPEN_APP,
                    semanticSelectorJson = SkillJsonCodec.encodeSelector(
                        SemanticSelector(packageName = SETTINGS_PKG),
                    ),
                    inputText = SETTINGS_PKG,
                ),
                SkillStepEntity(
                    skillId = 0L,
                    orderIndex = 1,
                    actionType = AgentActionType.CLICK,
                    semanticSelectorJson = SkillJsonCodec.encodeSelector(
                        SemanticSelector(
                            packageName = SETTINGS_PKG,
                            resourceId = "android:id/title",
                            text = "Battery",
                            contentDescription = "Baterai",
                            className = "android.widget.TextView",
                            boundsRatio = listOf(0.05f, 0.30f, 0.95f, 0.38f),
                        ),
                    ),
                ),
                SkillStepEntity(
                    skillId = 0L,
                    orderIndex = 2,
                    actionType = AgentActionType.BACK,
                    semanticSelectorJson = SkillJsonCodec.encodeSelector(
                        SemanticSelector(packageName = SETTINGS_PKG),
                    ),
                ),
                SkillStepEntity(
                    skillId = 0L,
                    orderIndex = 3,
                    actionType = AgentActionType.CLICK,
                    semanticSelectorJson = SkillJsonCodec.encodeSelector(
                        SemanticSelector(
                            packageName = SETTINGS_PKG,
                            resourceId = "android:id/title",
                            text = "Storage",
                            contentDescription = "Penyimpanan",
                            className = "android.widget.TextView",
                            boundsRatio = listOf(0.05f, 0.42f, 0.95f, 0.50f),
                        ),
                    ),
                ),
            ),
            SkillEntity(
                name = "Cari di Settings ({{query}})",
                description = "Skill berparameter dinamis: membuka Settings, ketuk bilah pencarian, dan mengetikkan kata kunci {{query}} dengan 0 token AI.",
                targetPackage = SETTINGS_PKG,
                createdAt = now,
            ) to listOf(
                SkillStepEntity(
                    skillId = 0L,
                    orderIndex = 0,
                    actionType = AgentActionType.OPEN_APP,
                    semanticSelectorJson = SkillJsonCodec.encodeSelector(
                        SemanticSelector(packageName = SETTINGS_PKG),
                    ),
                    inputText = SETTINGS_PKG,
                ),
                SkillStepEntity(
                    skillId = 0L,
                    orderIndex = 1,
                    actionType = AgentActionType.CLICK,
                    semanticSelectorJson = SkillJsonCodec.encodeSelector(
                        SemanticSelector(
                            packageName = SETTINGS_PKG,
                            resourceId = "com.android.settings:id/search_action_bar",
                            text = "Search settings",
                            contentDescription = "Search settings",
                            className = "android.widget.TextView",
                            boundsRatio = listOf(0.05f, 0.06f, 0.95f, 0.13f),
                        ),
                    ),
                ),
                SkillStepEntity(
                    skillId = 0L,
                    orderIndex = 2,
                    actionType = AgentActionType.TYPE,
                    semanticSelectorJson = SkillJsonCodec.encodeSelector(
                        SemanticSelector(
                            packageName = SETTINGS_PKG,
                            resourceId = "android:id/search_src_text",
                            text = "Search settings",
                            contentDescription = "Search query",
                            className = "android.widget.EditText",
                            boundsRatio = listOf(0.12f, 0.06f, 0.88f, 0.13f),
                        ),
                    ),
                    inputText = "{{query}}",
                    parameterKey = "query",
                ),
            ),
        )
    }
}
