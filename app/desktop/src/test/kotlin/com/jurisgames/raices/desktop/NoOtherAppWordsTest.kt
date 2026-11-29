package com.jurisgames.raices.desktop

import com.jurisgames.raices.ui.ES
import org.junit.Test
import java.io.File

/**
 * APP-RULES 157/282 (Raices U-O11, 2026-11-29): Raices's screens and notifications never use the nouns of the apps it
 * was copied from ("Tell me when someone adds an entry", "Its homes are on this phone now"). Scans every tr("...")
 * text in the shared UI and the Android sources, and its Spanish.
 */
class NoOtherAppWordsTest {
    private val roots = listOf(File("../shared/src/com/jurisgames/raices/ui"), File("../android/src/main/java/com/jurisgames/raices"))
    private val words = Regex("""\b(entry|entries|homes|(?<!at )home|tasks?|budgets?|journals?|anota|anotaciones|casas|(?<!en )casa|tareas?|presupuestos?|diarios?)\b""", RegexOption.IGNORE_CASE) // pinned: other apps' nouns

    @Test
    fun noOtherAppsNounsOnScreen() {
        val tr = Regex("""tr\("((?:[^"\\]|\\.)*)"""")
        val bad = sortedSetOf<String>()
        for (root in roots) for (f in root.walk().filter { it.isFile && it.extension == "kt" && it.name != "Strings.kt" && it.name != "kt_ffi.kt" }) {
            for (m in tr.findAll(f.readText())) {
                val en = m.groupValues[1]
                if (words.containsMatchIn(en)) bad += "${f.name}: $en"
                ES[en]?.let { es -> if (words.containsMatchIn(es)) bad += "${f.name} (es): $es" }
            }
        }
        check(bad.isEmpty()) { "words from other apps:\n" + bad.joinToString("\n") }
    }
}
