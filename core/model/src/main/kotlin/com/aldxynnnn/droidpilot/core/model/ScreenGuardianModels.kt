package com.aldxynnnn.droidpilot.core.model

import kotlinx.serialization.Serializable

/**
 * Kategori ancaman keamanan layar yang dideteksi secara 100% lokal (0 token)
 * oleh `ScreenGuardianEngine`.
 */
@Serializable
enum class GuardianThreatType {
    APK_SIDELOAD,
    OTP_PIN_PHISHING,
    URGENT_TRANSFER_SCAM,
}

/**
 * Tingkat keparahan peringatan Screen Guardian.
 */
@Serializable
enum class GuardianSeverity {
    HIGH,
    CRITICAL,
}

/**
 * Peringatan real-time yang dihasilkan oleh `ScreenGuardianEngine` untuk ditampilkan
 * pada Floating Dynamic Pill HUD.
 *
 * INVARIAN PRIVASI: Tidak ada kode OTP, PIN, CVV, nomor kartu, maupun teks sensitif
 * mentah pengguna yang boleh disimpan atau disalin ke field mana pun di model ini.
 */
@Serializable
data class GuardianAlert(
    val id: String,
    val threatType: GuardianThreatType,
    val severity: GuardianSeverity,
    val packageName: String,
    val sourcePackage: String? = null,
    val title: String,
    val description: String,
    val safeActionHint: String,
    val detectedAt: Long,
    val screenHash: String,
)

/**
 * Payload metadata tersanitasi untuk event `GUARDIAN_ALERT` pada `MissionControlBridge`.
 * Hanya membawa tipe ancaman, paket, dan alasan template aman (0 data OTP/PIN/layar mentah).
 */
@Serializable
data class GuardianAlertPayload(
    val alertId: String,
    val threatType: GuardianThreatType,
    val severity: GuardianSeverity,
    val packageName: String,
    val sourcePackage: String? = null,
    val title: String,
    val reason: String,
    val resolvedAction: String? = null,
)
