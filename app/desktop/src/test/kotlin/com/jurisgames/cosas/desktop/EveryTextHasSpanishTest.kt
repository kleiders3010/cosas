package com.jurisgames.cosas.desktop

import com.jurisgames.cosas.ui.ES
import org.junit.Test
import java.io.File

/**
 * APP-RULE 292 (Cosas, 2026-11-29): every literal tr("...") text has a Spanish entry. The fork from Olla renamed the
 * app inside the English texts ("Cosas") but not in the Spanish keys ("Olla"), so those texts showed in English with
 * nothing failing. Texts passed through a value are SpanishModelTextsTest's.
 */
class EveryTextHasSpanishTest {
    private val roots = listOf("../shared/src", "../android/src/main/java", "src/main/kotlin").map(::File)
    private val literal = Regex("""tr\("((?:[^"\\]|\\.)*)"""")

    private fun unescape(s: String) = s.replace("\\\"", "\"").replace("\\n", "\n").replace("\\\\", "\\")

    /** U-C9 (cold review): the engine's messages reach tr() through CORE_WORDS, which the literal scan can't see. */
    @Test
    fun everyEngineMessageHasSpanish() {
        val missing = com.jurisgames.cosas.ui.CORE_WORDS.values.filter { it !in ES }
        check(missing.isEmpty()) { "no Spanish for engine messages:\n" + missing.joinToString("\n") }
    }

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

    /** U-R19 (Cosas review 2026-11-29): 5 English keys were written twice in ES with different Spanish; mapOf keeps the
     * last one without a word, so the one a person reads depended on file order. */
    @Test
    fun noEnglishKeyIsWrittenTwice() {
        val src = File("../shared/src/com/jurisgames/cosas/ui/Strings.kt").readText()
        val es = src.substring(src.indexOf("val ES: Map<String, String> = mapOf("))
        val keys = Regex("""^\s+"((?:[^"\\]|\\.)*)"\s+to(?:\s|$)""", RegexOption.MULTILINE).findAll(es).map { it.groupValues[1] }.toList()
        check(keys.size > 300) { "found only ${keys.size} keys: is the scan reading the ES map?" }
        val twice = keys.groupingBy { it }.eachCount().filter { it.value > 1 }.keys
        check(twice.isEmpty()) { "written twice in ES:\n" + twice.joinToString("\n") }
    }
}
