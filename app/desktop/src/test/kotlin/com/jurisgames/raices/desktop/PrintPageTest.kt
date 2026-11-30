package com.jurisgames.raices.desktop

import com.jurisgames.raices.core.DescendantItem
import com.jurisgames.raices.core.RelativeItem
import com.jurisgames.raices.ui.ancestorsHtml
import com.jurisgames.raices.ui.descendantsHtml
import org.junit.Test

/** U-R24 (2026-11-29): Print on the Ancestors and Descendants screens makes a plain page: names, years, places, never notes. */
class PrintPageTest {
    private fun who(id: String, given: String, family: String, sex: String, born: String = "", place: String = "", notes: String = "") =
        RelativeItem(id, given, family, sex, born, place, "", "", false, notes, "", "", 0uL, 0uL)

    @Test
    fun ancestorsPageNamesEachGenerationAndLeavesOutNotes() {
        val me = who("me", "Ana", "García", "f", "1990")
        val mum = who("mum", "Rosa", "Ruiz", "f", "~1962", "Lugo", notes = "private story")
        val grandad = who("gd", "Juan", "Ruiz", "m")
        val html = ancestorsHtml(me, mapOf(1L to me, 3L to mum, 6L to grandad))
        check("Ana García" in html && "Rosa Ruiz" in html && "Juan Ruiz" in html) { html }
        check("born in Lugo" in html) { html } // pinned: places are printed
        check("c. 1962" in html && "~" !in html) { html } // pinned: rule 299 on paper too
        check("private story" !in html) { html } // pinned: notes never go on paper
        check(html.indexOf("Parents") < html.indexOf("Grandparents")) { html }
        val img = pageImage(html)
        check(img != null && img.width > 100) // pinned: Swing lays the page out (what the printer gets)
    }

    @Test
    fun descendantsPageIndentsByGenerationAndEscapes() {
        val me = who("me", "Ana", "García", "f")
        val kid = who("k", "Leo <b>", "García", "m")
        val html = descendantsHtml(me, listOf(DescendantItem(1u, kid, "f1")))
        check("Leo &lt;b&gt;" in html && "Leo <b>" !in html) { html } // pinned: names are escaped
        check("margin-left:18px" in html) { html } // pinned: generation 1 indented one step
        check("<h1>" in html && "Ana García" in html) { html }
    }
}
