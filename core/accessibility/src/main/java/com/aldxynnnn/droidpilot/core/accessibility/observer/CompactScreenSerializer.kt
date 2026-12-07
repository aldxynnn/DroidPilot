package com.aldxynnnn.droidpilot.core.accessibility.observer

import com.aldxynnnn.droidpilot.core.accessibility.UiTreeCompressor
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Serializer JSON ringkas untuk menekan konsumsi token LLM dan formatter snapshot debug.
 */
object CompactScreenSerializer {

    @OptIn(ExperimentalSerializationApi::class)
    private val compactJson = Json {
        encodeDefaults = false
        explicitNulls = false
        prettyPrint = false
    }

    private val prettySnapshotJson = Json {
        encodeDefaults = true
        prettyPrint = true
    }

    /**
     * Menghasilkan representasi JSON padat (tanpa field default/null) untuk prompt LLM.
     */
    fun toCompactJson(screen: CompressedScreen): String = compactJson.encodeToString(screen)

    /**
     * Menghasilkan JSON terformat rapi untuk kebutuhan inspeksi & ekspor UI Snapshot debug.
     */
    fun toPrettySnapshotJson(screen: CompressedScreen): String = prettySnapshotJson.encodeToString(screen)

    /**
     * Menghasilkan fingerprint ringan deterministik dari UI tree layar saat ini.
     */
    fun fingerprint(screen: CompressedScreen): String {
        val existing = screen.screenHash.trim()
        if (existing.isNotEmpty()) return existing
        return UiTreeCompressor.computeScreenHash(screen.packageName, screen.nodes)
    }
}
