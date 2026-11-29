package com.jurisgames.raices.desktop

import com.jurisgames.raices.ui.ES
import org.junit.Test
import java.io.File

/**
 * APP-RULE 292 (Raíces, 2026-11-29): every literal tr("...") text has a Spanish entry. The fork from Olla renamed the
 * app inside the English texts ("Raices") but not in the Spanish keys ("Olla"), so those texts showed in English with
 * nothing failing. Texts passed through a value are SpanishModelTextsTest's.
 */
class EveryTextHasSpanishTest {
    private val roots = listOf("../shared/src", "../android/src/main/java", "src/main/kotlin").map(::File)
    private val literal = Regex("""tr\("((?:[^"\\]|\\.)*)"""")

    private fun unescape(s: String) = s.replace("\\\"", "\"").replace("\\n", "\n").replace("\\\\", "\\")

    @Test
    fun everyLiteralTextHasSpanish() {
        val missing = sortedSetOf<String>()
        var texts = 0
        for (root in roots) root.walkTopDown().filter { it.isFile && it.extension == "kt" && it.name != "kt_ffi.kt" }.forEach { f ->
            for (m in literal.findAll(f.readText())) {
                texts++
                val en = unescape(m.groupValues[1])
                if (en !in ES) missing += "${f.name}: $en"
            }
        }
        check(texts > 200) { "found only $texts texts: is the scan looking in the right folders?" }
        check(missing.isEmpty()) { "no Spanish for:\n" + missing.joinToString("\n") }
    }
}
