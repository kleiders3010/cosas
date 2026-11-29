package com.jurisgames.raices.desktop

import com.jurisgames.raices.ui.ES
import org.junit.Test
import java.io.File

/**
 * APP-RULE 283 (Raices U-O2, 2026-11-29): texts that reach tr() through a value, not a literal, have Spanish too: the
 * label side of `"key" to "Label"` pairs and enum labels, both branches of `tr(if (..) "A" else "B")`, and the
 * engine's theme names. The literal scan (unused_strings_check / es_check) can't see these; the Spanish Week screen
 * said "Dinner" in the store picture.
 */
class SpanishModelTextsTest {
    private val ui = File("../shared/src/com/jurisgames/raices/ui")

    private fun sources() = ui.walk().filter { it.isFile && it.extension == "kt" && it.name != "Strings.kt" && it.name != "Icons.kt" }.toList()

    @Test
    fun everyLabelPassedThroughAValueHasSpanish() {
        val pair = Regex(""""[a-z0-9_ ]+" to "([A-Z][^"]*)"""") // pinned: "dinner" to "Dinner"
        val enumArg = Regex("""\("[a-z_]+", "([A-Z][^"]*)"\)""") // pinned: System("system", "Same as the system")
        val trIf = Regex("""tr\(if \([^"]*\) "([^"]+)" else "([^"]+)"\)""") // pinned: tr(if (has) "Change it" else "Set one")
        val missing = sortedSetOf<String>()
        for (f in sources()) {
            val text = f.readText()
            for (m in pair.findAll(text) + enumArg.findAll(text)) m.groupValues[1].let { if (it !in ES) missing += "${f.name}: $it" }
            for (m in trIf.findAll(text)) for (g in m.groupValues.drop(1)) if (g !in ES) missing += "${f.name}: $g"
        }
        for (t in com.jurisgames.raices.core.themes()) if (t.name !in ES) missing += "themes(): ${t.name}"
        check(missing.isEmpty()) { "no Spanish for:\n" + missing.joinToString("\n") }
    }

    @Test
    fun theScanSeesTheDarkModeLabels() {
        // the guard must keep seeing a case of its kind (Raíces has no meal names any more; the enum labels remain)
        val look = File(ui, "Appearance.kt").readText()
        check(Regex("""\("system", "Same as the system"\)""").containsMatchIn(look)) { "DarkMode moved: update the scan" } // pinned: an enum label
        check("Same as the system" in ES)
    }

    /** Raíces: a list of texts indexed into tr() (the generation titles were one) is invisible to every scan. */
    @Test
    fun noTextListIsIndexedIntoTr() {
        val indexed = Regex("""tr\([A-Z_]+\[""") // pinned: tr(GENERATION_TITLES[gen - 1])
        val found = sources().flatMap { f -> f.readLines().mapIndexedNotNull { i, l -> if (indexed.containsMatchIn(l)) "${f.name}:${i + 1}" else null } }
        check(found.isEmpty()) { "use tr(\"...\") per text instead:\n" + found.joinToString("\n") }
    }
}
