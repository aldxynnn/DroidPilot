package com.aldxynnnn.droidpilot.core.safety

import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.DefaultSafetyConfig
import com.aldxynnnn.droidpilot.core.model.SafetyVerdict
import com.aldxynnnn.droidpilot.core.model.UiNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyGuardTest {

    private val safetyGuard = SafetyGuard()

    private fun sampleScreen(
        packageName: String = "com.example.shop",
        screenHash: String = "hash_1",
        nodes: List<UiNode> = emptyList(),
    ): CompressedScreen {
        return CompressedScreen(
            packageName = packageName,
            timestamp = 1_733_071_200_000L,
            screenHash = screenHash,
            nodes = nodes,
        )
    }

    // --- Layer 1: App Blocklist ---

    @Test
    fun `blocks default sensitive banking, e-wallet, and authenticator packages`() {
        val sensitiveDefaults = listOf(
            "com.bca",
            "id.dana",
            "com.google.android.apps.authenticator2",
        )

        sensitiveDefaults.forEach { pkg ->
            val verdict = safetyGuard.evaluateScreen(
                screen = sampleScreen(packageName = pkg),
                blockedPackages = emptySet(),
                currentStep = 1,
                maxSteps = 15,
                recentScreenHashes = emptyList(),
            )
            assertTrue("Expected Block for $pkg", verdict is SafetyVerdict.Block)
            assertEquals(pkg, (verdict as SafetyVerdict.Block).blockedPackage)
        }
    }

    @Test
    fun `app blocklist check is case and whitespace insensitive and includes custom settings packages`() {
        val customVerdict = safetyGuard.evaluateScreen(
            screen = sampleScreen(packageName = "  COM.Example.SecretBank  "),
            blockedPackages = setOf("com.example.secretbank"),
            currentStep = 1,
            maxSteps = 15,
            recentScreenHashes = emptyList(),
        )

        assertTrue(customVerdict is SafetyVerdict.Block)
        assertEquals("  COM.Example.SecretBank  ", (customVerdict as SafetyVerdict.Block).blockedPackage)
    }

    @Test
    fun `allows normal non-blocked package within budget`() {
        val verdict = safetyGuard.evaluateScreen(
            screen = sampleScreen(packageName = "com.android.settings"),
            blockedPackages = DefaultSafetyConfig.DEFAULT_BLOCKED_PACKAGES,
            currentStep = 1,
            maxSteps = 15,
            recentScreenHashes = emptyList(),
        )

        assertEquals(SafetyVerdict.Allow, verdict)
    }

    @Test
    fun `blocks OPEN_APP action targeting a blocked package`() {
        val action = AgentAction(
            thought = "Buka aplikasi BCA",
            action = AgentActionType.OPEN_APP,
            text = "COM.BCA",
        )

        val verdict = safetyGuard.evaluateAction(
            action = action,
            screen = sampleScreen(packageName = "com.android.launcher3"),
            blockedPackages = setOf("com.custom.wallet"),
        )

        assertTrue(verdict is SafetyVerdict.Block)
        assertEquals("COM.BCA", (verdict as SafetyVerdict.Block).blockedPackage)
    }

    // --- Layer 2: Sensitive Keyword Gate ---

    @Test
    fun `sensitive keyword gate forces confirmation on CLICK matching node text even when requiresConfirmation is false`() {
        val keywordsToTexts = mapOf(
            "bayar" to "Bayar Rp150.000",
            "pay" to "Pay Now",
            "transfer" to "Transfer Saldo",
            "checkout" to "Lanjut ke Checkout",
            "beli sekarang" to "Beli   Sekarang",
            "buat pesanan" to "Buat Pesanan",
            "place order" to "Place Order",
            "kirim" to "Kirim Pesan",
            "send" to "Send Email",
            "hapus" to "Hapus Akun",
            "delete" to "Delete Item",
            "konfirmasi" to "Konfirmasi Transaksi",
            "otp" to "Minta OTP",
            "pin" to "Masukkan PIN",
        )

        keywordsToTexts.forEach { (expectedKeyword, buttonText) ->
            val screen = sampleScreen(
                nodes = listOf(
                    UiNode(id = 7, role = "Button", text = buttonText, clickable = true),
                ),
            )
            val action = AgentAction(
                thought = "Klik tombol $buttonText",
                action = AgentActionType.CLICK,
                targetNodeId = 7,
                requiresConfirmation = false,
            )

            val verdict = safetyGuard.evaluateAction(action, screen)
            assertTrue("Expected RequireConfirmation for '$buttonText'", verdict is SafetyVerdict.RequireConfirmation)
            assertEquals(expectedKeyword, (verdict as SafetyVerdict.RequireConfirmation).matchedKeyword)
        }
    }

    @Test
    fun `sensitive keyword gate inspects contentDescription case-insensitively`() {
        val screen = sampleScreen(
            nodes = listOf(
                UiNode(
                    id = 4,
                    role = "ImageButton",
                    text = null,
                    desc = "TOMBOL KIRIM PESAN",
                    clickable = true,
                ),
            ),
        )
        val action = AgentAction(
            thought = "Klik tombol ikon",
            action = AgentActionType.CLICK,
            targetNodeId = 4,
            requiresConfirmation = false,
        )

        val verdict = safetyGuard.evaluateAction(action, screen)
        assertTrue(verdict is SafetyVerdict.RequireConfirmation)
        assertEquals("kirim", (verdict as SafetyVerdict.RequireConfirmation).matchedKeyword)
    }

    @Test
    fun `sensitive keyword gate avoids false positives on Display, Opinion, and Sendiri`() {
        val benignLabels = listOf("Display", "Opinion", "Sendiri", "Shopping Cart", "Cari Produk")
        benignLabels.forEachIndexed { index, label ->
            val nodeId = index + 1
            val screen = sampleScreen(
                nodes = listOf(
                    UiNode(id = nodeId, role = "Button", text = label, clickable = true),
                ),
            )
            val action = AgentAction(
                thought = "Buka $label",
                action = AgentActionType.CLICK,
                targetNodeId = nodeId,
                requiresConfirmation = false,
            )

            val verdict = safetyGuard.evaluateAction(action, screen)
            assertEquals("Expected Allow for benign label '$label'", SafetyVerdict.Allow, verdict)
        }
    }

    @Test
    fun `non-CLICK actions are not blocked by sensitive keyword gate when requiresConfirmation is false`() {
        val screen = sampleScreen(
            nodes = listOf(
                UiNode(id = 1, role = "EditText", text = "Masukkan PIN atau Bayar", editable = true),
            ),
        )

        val typeAction = AgentAction(
            thought = "Ketik teks pencarian",
            action = AgentActionType.TYPE,
            targetNodeId = 1,
            text = "keyboard",
            requiresConfirmation = false,
        )
        val scrollAction = AgentAction(
            thought = "Scroll daftar",
            action = AgentActionType.SCROLL_DOWN,
            requiresConfirmation = false,
        )

        assertEquals(SafetyVerdict.Allow, safetyGuard.evaluateAction(typeAction, screen))
        assertEquals(SafetyVerdict.Allow, safetyGuard.evaluateAction(scrollAction, screen))
    }

    @Test
    fun `ASK_CONFIRMATION action or requiresConfirmation true always requires confirmation`() {
        val screen = sampleScreen()

        val askAction = AgentAction(
            thought = "Perlu persetujuan",
            action = AgentActionType.ASK_CONFIRMATION,
            text = "Apakah Anda ingin menyelesaikan pembelian?",
        )
        val flaggedClick = AgentAction(
            thought = "Klik konfirmasi",
            action = AgentActionType.CLICK,
            targetNodeId = 99,
            requiresConfirmation = true,
        )

        val askVerdict = safetyGuard.evaluateAction(askAction, screen)
        val flaggedVerdict = safetyGuard.evaluateAction(flaggedClick, screen)

        assertTrue(askVerdict is SafetyVerdict.RequireConfirmation)
        assertEquals("Apakah Anda ingin menyelesaikan pembelian?", (askVerdict as SafetyVerdict.RequireConfirmation).reason)
        assertTrue(flaggedVerdict is SafetyVerdict.RequireConfirmation)
    }

    @Test
    fun `CLICK with missing targetNodeId in screen does not crash and returns Allow`() {
        val screen = sampleScreen(nodes = emptyList())
        val action = AgentAction(
            thought = "Klik node 42",
            action = AgentActionType.CLICK,
            targetNodeId = 42,
            requiresConfirmation = false,
        )

        assertEquals(SafetyVerdict.Allow, safetyGuard.evaluateAction(action, screen))
    }

    // --- Layer 3: Step Budget Guard & Stuck Detector ---

    @Test
    fun `step budget allows step 1 through maxSteps and blocks above maxSteps or non-positive maxSteps`() {
        val screen = sampleScreen(packageName = "com.android.chrome", screenHash = "h1")

        assertEquals(
            SafetyVerdict.Allow,
            safetyGuard.evaluateScreen(screen, emptySet(), currentStep = 1, maxSteps = 15, recentScreenHashes = emptyList()),
        )
        assertEquals(
            SafetyVerdict.Allow,
            safetyGuard.evaluateScreen(screen, emptySet(), currentStep = 15, maxSteps = 15, recentScreenHashes = listOf("h0")),
        )

        val exceeded = safetyGuard.evaluateScreen(
            screen = screen,
            blockedPackages = emptySet(),
            currentStep = 16,
            maxSteps = 15,
            recentScreenHashes = emptyList(),
        )
        assertTrue(exceeded is SafetyVerdict.Block)

        val invalidBudget = safetyGuard.evaluateScreen(
            screen = screen,
            blockedPackages = emptySet(),
            currentStep = 1,
            maxSteps = 0,
            recentScreenHashes = emptyList(),
        )
        assertTrue(invalidBudget is SafetyVerdict.Block)
    }

    @Test
    fun `stuck detector blocks only when 3 consecutive screens have identical screenHash`() {
        val screen = sampleScreen(packageName = "com.android.chrome", screenHash = "same_hash")

        assertEquals(
            SafetyVerdict.Allow,
            safetyGuard.evaluateScreen(screen, emptySet(), 1, 15, emptyList()),
        )
        assertEquals(
            SafetyVerdict.Allow,
            safetyGuard.evaluateScreen(screen, emptySet(), 2, 15, listOf("same_hash")),
        )
        assertEquals(
            SafetyVerdict.Allow,
            safetyGuard.evaluateScreen(screen, emptySet(), 3, 15, listOf("same_hash", "other_hash")),
        )

        val stuckVerdict = safetyGuard.evaluateScreen(
            screen = screen,
            blockedPackages = emptySet(),
            currentStep = 3,
            maxSteps = 15,
            recentScreenHashes = listOf("other_hash", "same_hash", "same_hash"),
        )
        assertTrue(stuckVerdict is SafetyVerdict.Block)
        assertTrue((stuckVerdict as SafetyVerdict.Block).reason.contains("same_hash"))
    }

    @Test
    fun `app blocklist takes precedence over step budget and stuck detector`() {
        val blockedScreen = sampleScreen(packageName = "id.dana", screenHash = "same_hash")

        val verdict = safetyGuard.evaluateScreen(
            screen = blockedScreen,
            blockedPackages = emptySet(),
            currentStep = 99,
            maxSteps = 15,
            recentScreenHashes = listOf("same_hash", "same_hash"),
        )

        assertTrue(verdict is SafetyVerdict.Block)
        assertEquals("id.dana", (verdict as SafetyVerdict.Block).blockedPackage)
    }
}
