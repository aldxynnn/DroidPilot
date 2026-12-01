package com.aldxynnnn.droidpilot.core.model

/**
 * Hasil evaluasi deterministik dari SafetyGuard sebelum aksi dieksekusi.
 */
sealed interface SafetyVerdict {
    data object Allow : SafetyVerdict

    data class RequireConfirmation(
        val reason: String,
        val matchedKeyword: String? = null,
    ) : SafetyVerdict

    data class Block(
        val reason: String,
        val blockedPackage: String? = null,
    ) : SafetyVerdict
}

/**
 * Konfigurasi bawaan untuk App Blocklist dan Sensitive Keyword Gate.
 */
object DefaultSafetyConfig {
    val DEFAULT_BLOCKED_PACKAGES: Set<String> = linkedSetOf(
        "com.bca",
        "id.bmri.livin",
        "id.co.bri.brimo",
        "src.com.bni",
        "id.dana",
        "ovo.id",
        "com.google.android.apps.authenticator2",
        "com.x8bit.bitwarden",
        "com.onepassword.android",
        "com.kunzisoft.keepass.free",
    )

    val DEFAULT_SENSITIVE_KEYWORDS: Set<String> = linkedSetOf(
        "bayar",
        "pay",
        "transfer",
        "checkout",
        "beli sekarang",
        "buat pesanan",
        "place order",
        "kirim",
        "send",
        "hapus",
        "delete",
        "konfirmasi",
        "pin",
        "otp",
    )
}
