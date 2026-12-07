package com.aldxynnnn.droidpilot.util

import android.content.Context
import com.aldxynnnn.droidpilot.core.accessibility.observer.CompactScreenSerializer
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Mengekspor snapshot [CompressedScreen] ke file JSON pada direktori app-specific
 * (`Android/data/com.aldxynnnn.droidpilot/files/ui_snapshots`) untuk analisis kasus gagal di Android Emulator.
 */
object UiSnapshotExporter {

    private const val SNAPSHOT_DIR_NAME = "ui_snapshots"

    fun saveSnapshot(context: Context, screen: CompressedScreen): Result<File> = runCatching {
        val baseDir = context.getExternalFilesDir(SNAPSHOT_DIR_NAME)
            ?: File(context.filesDir, SNAPSHOT_DIR_NAME)
        if (!baseDir.exists()) {
            baseDir.mkdirs()
        }
        val safePackage = screen.packageName
            .replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .take(40)
            .ifBlank { "unknown" }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(screen.timestamp))
        val file = File(baseDir, "snapshot_${safePackage}_${stamp}.json")
        val payload = CompactScreenSerializer.toPrettySnapshotJson(screen)
        file.writeText(payload, Charsets.UTF_8)
        file
    }
}
