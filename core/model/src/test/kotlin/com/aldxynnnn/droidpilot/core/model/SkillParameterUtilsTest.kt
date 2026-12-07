package com.aldxynnnn.droidpilot.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SkillParameterUtilsTest {

    /**
     * Android ART menggunakan mesin regex ICU (`com.android.icu.util.regex.PatternNative`)
     * yang melempar `PatternSyntaxException` jika kurung kurawal penutup literal `}`
     * tidak di-escape menjadi `\}`. Test regresi ini memastikan `PLACEHOLDER_PATTERN`
     * selalu aman dikompilasi di Android ICU maupun JVM.
     */
    @Test
    fun `placeholder regex escapes all literal braces for Android ICU compatibility`() {
        val pattern = SkillParameterUtils.PLACEHOLDER_PATTERN
        assertTrue(
            "Opening braces must be escaped for ICU regex",
            pattern.contains("""\{\{"""),
        )
        assertTrue(
            "Closing braces must be escaped for ICU regex",
            pattern.contains("""\}\}"""),
        )
        assertFalse(
            "Unescaped closing braces '}}' crash Android ICU PatternNative",
            hasUnescapedLiteralBrace(pattern),
        )
    }

    @Test
    fun `extractPlaceholders returns unique ordered parameter names safely`() {
        assertEquals(emptyList<String>(), SkillParameterUtils.extractPlaceholders(null))
        assertEquals(emptyList<String>(), SkillParameterUtils.extractPlaceholders(""))
        assertEquals(
            listOf("query"),
            SkillParameterUtils.extractPlaceholders("{{query}}"),
        )
        assertEquals(
            listOf("penerima", "pesan"),
            SkillParameterUtils.extractPlaceholders("Kirim ke {{ penerima }} isi {{pesan}} lalu {{penerima}}"),
        )
        assertEquals(
            emptyList<String>(),
            SkillParameterUtils.extractPlaceholders("Teks biasa tanpa placeholder {single}"),
        )
    }

    @Test
    fun `substitute replaces placeholders case-insensitively and preserves unknown keys`() {
        val template = "Cari {{Query}} kategori {{ kategori }} di {{unknown}}"
        val result = SkillParameterUtils.substitute(
            template = template,
            parameters = mapOf("query" to "Battery", "KATEGORI" to "System"),
        )
        assertEquals("Cari Battery kategori System di {{unknown}}", result)
        assertEquals("", SkillParameterUtils.substitute(null, mapOf("query" to "x")))
    }

    @Test
    fun `sanitizeKey and formatPlaceholder produce valid placeholder tokens`() {
        assertEquals("nama_kontak", SkillParameterUtils.sanitizeKey("  Nama Kontak!! "))
        assertEquals("input", SkillParameterUtils.sanitizeKey("   "))
        assertEquals("{{query}}", SkillParameterUtils.formatPlaceholder("Query"))
    }

    private fun hasUnescapedLiteralBrace(pattern: String): Boolean {
        var i = 0
        var inCharClass = false
        while (i < pattern.length) {
            val ch = pattern[i]
            if (ch == '\\') {
                i += 2
                continue
            }
            if (ch == '[') {
                inCharClass = true
            } else if (ch == ']') {
                inCharClass = false
            } else if (!inCharClass && (ch == '{' || ch == '}')) {
                return true
            }
            i++
        }
        return false
    }
}
