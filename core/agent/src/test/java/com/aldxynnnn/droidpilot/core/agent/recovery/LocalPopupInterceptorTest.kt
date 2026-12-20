package com.aldxynnnn.droidpilot.core.agent.recovery

import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.UiNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalPopupInterceptorTest {

    private val interceptor = LocalPopupInterceptor()

    @Test
    fun `dismisses common ad and promo popups locally without calling LLM`() {
        val screen = CompressedScreen(
            packageName = "com.example.shop",
            timestamp = 1_000L,
            screenHash = "ad_popup_1",
            nodes = listOf(
                UiNode(1, "TextView", "Promo Spesial Hari Ini!"),
                UiNode(2, "Button", "Klaim Voucher", clickable = true),
                UiNode(3, "Button", "Nanti saja", clickable = true),
            ),
        )

        val result = interceptor.inspect(screen)
        assertTrue(result is PopupInterceptResult.DismissLocally)
        val dismiss = result as PopupInterceptResult.DismissLocally
        assertEquals(AgentActionType.CLICK, dismiss.action.action)
        assertEquals(3, dismiss.targetNodeId)
        assertEquals("Nanti saja", dismiss.matchedLabel)
    }

    @Test
    fun `dismisses English skip or not now dialog locally`() {
        val screen = CompressedScreen(
            packageName = "com.example.app",
            timestamp = 1_000L,
            screenHash = "rate_popup",
            nodes = listOf(
                UiNode(1, "TextView", "Enjoying our app? Rate us!"),
                UiNode(2, "Button", "Not now", clickable = true),
                UiNode(3, "Button", "Rate 5 Stars", clickable = true),
            ),
        )

        val result = interceptor.inspect(screen)
        assertTrue(result is PopupInterceptResult.DismissLocally)
        assertEquals(2, (result as PopupInterceptResult.DismissLocally).targetNodeId)
    }

    @Test
    fun `pauses at Safety Gate when popup contains sensitive keyword Bayar or Transfer`() {
        val screen = CompressedScreen(
            packageName = "com.example.shop",
            timestamp = 1_000L,
            screenHash = "pay_dialog",
            nodes = listOf(
                UiNode(1, "TextView", "Konfirmasi Transfer Rp500.000 ke Rekening Tujuan"),
                UiNode(2, "Button", "Bayar Sekarang", clickable = true),
                UiNode(3, "Button", "Tutup", clickable = true),
            ),
        )

        val result = interceptor.inspect(screen)
        assertTrue(result is PopupInterceptResult.RequireSafetyPause)
        val pause = result as PopupInterceptResult.RequireSafetyPause
        assertTrue(
            pause.matchedKeyword.equals("transfer", ignoreCase = true) ||
                pause.matchedKeyword.equals("bayar", ignoreCase = true),
        )
        assertTrue(pause.action.requiresConfirmation)
    }

    @Test
    fun `pauses at Safety Gate when popup contains Hapus or OTP keyword`() {
        val otpScreen = CompressedScreen(
            packageName = "com.example.wallet",
            timestamp = 1_000L,
            screenHash = "otp_dialog",
            nodes = listOf(
                UiNode(1, "TextView", "Masukkan kode OTP untuk verifikasi"),
                UiNode(2, "EditText", "Kode OTP", editable = true),
                UiNode(3, "Button", "Close", clickable = true),
            ),
        )

        val otpResult = interceptor.inspect(otpScreen)
        assertTrue(otpResult is PopupInterceptResult.RequireSafetyPause)
        assertEquals("otp", (otpResult as PopupInterceptResult.RequireSafetyPause).matchedKeyword.lowercase())

        val deleteScreen = CompressedScreen(
            packageName = "com.example.files",
            timestamp = 1_000L,
            screenHash = "del_dialog",
            nodes = listOf(
                UiNode(1, "TextView", "Hapus semua foto secara permanen?"),
                UiNode(2, "Button", "Hapus", clickable = true),
                UiNode(3, "Button", "Tutup", clickable = true),
            ),
        )

        val deleteResult = interceptor.inspect(deleteScreen)
        assertTrue(deleteResult is PopupInterceptResult.RequireSafetyPause)
        assertEquals("hapus", (deleteResult as PopupInterceptResult.RequireSafetyPause).matchedKeyword.lowercase())
    }

    @Test
    fun `skips already dismissed popup on identical screenHash to prevent loops`() {
        val screen = CompressedScreen(
            packageName = "com.example.app",
            timestamp = 1_000L,
            screenHash = "promo_hash",
            nodes = listOf(
                UiNode(1, "TextView", "Promo"),
                UiNode(2, "Button", "Lewati", clickable = true),
            ),
        )

        val result = interceptor.inspect(
            screen = screen,
            alreadyDismissedKeys = setOf("promo_hash:2"),
        )
        assertEquals(PopupInterceptResult.None, result)
    }

    @Test
    fun `does not trigger false-positive safety pause on dense non-dialog screen with close icon and sensitive words`() {
        val nodes = buildList {
            add(UiNode(1, "Button", desc = "X", clickable = true))
            add(UiNode(2, "TextView", "Delete cached files"))
            add(UiNode(3, "TextView", "Payment settings"))
            for (i in 4..18) {
                add(UiNode(i, "TextView", "Setting row $i", clickable = true))
            }
        }
        val screen = CompressedScreen(
            packageName = "com.android.settings",
            timestamp = 1_000L,
            screenHash = "dense_settings",
            nodes = nodes,
        )

        val result = interceptor.inspect(screen)
        assertEquals(PopupInterceptResult.None, result)
    }
}
