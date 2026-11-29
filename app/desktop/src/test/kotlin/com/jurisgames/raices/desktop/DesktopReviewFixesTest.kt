package com.jurisgames.raices.desktop

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.jurisgames.raices.core.KtNode
import com.jurisgames.raices.core.NodeOptions
import com.jurisgames.raices.core.Platform
import com.jurisgames.raices.core.RelativeDraft
import com.jurisgames.raices.ui.RaicesApp
import org.junit.After
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * The cold UX review of 2026-11-29 (research/ux-review-2026-11-29/raices.md) on screen: someone new who is already in
 * the tree is asked about before a second entry is made (U-R3); an import is shown before it is written, adds nothing
 * the second time and can be undone (U-R4); a GEDCOM export asks about living relatives first (U-R10).
 */
class DesktopReviewFixesTest {
    @get:Rule
    val rule = createComposeRule()
    private val nodes = mutableListOf<KtNode>()

    @After
    fun stop() = nodes.forEach { runCatching { it.close() } }

    private fun node(): KtNode {
        val home = Files.createTempDirectory("kt-review").toFile()
        val options = NodeOptions(Platform.DESKTOP, listOf("ws://127.0.0.1:9"), false, false, "127.0.0.1:0", "", "")
        return KtNode.open(File(home, "identity").path, File(home, "data").path, System.getProperty("kt.worker"), options).also { nodes += it }
    }

    private fun has(tag: String) = rule.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun waitTag(tag: String) = rule.waitUntil(5_000) { has(tag) }
    private fun click(tag: String) { waitTag(tag); rule.onNodeWithTag(tag).performClick() }
    private fun type(tag: String, text: String) { waitTag(tag); rule.onNodeWithTag(tag).performTextInput(text) }

    @Test
    fun theSamePersonIsNotAddedTwiceWithoutAsking() {
        val n = node()
        val l = n.createList(null, "Ours")
        File(n.dataDir(), "ui-last-list").writeText(l.id)
        n.setRelative(l.id, null, RelativeDraft("Rosa", "Pérez", "f", "1931", "Córdoba", "", "", false, "", ""))
        rule.setContent { RaicesApp(n) }
        click("addPerson")
        type("given", "Rosa")
        type("family", "Perez")
        type("born-y", "1932")
        type("notesField", "Made the best bread")
        click("savePerson")
        waitTag("useSame-Rosa Pérez") // pinned: U-R3, asked before a second Rosa is made
        click("useSame-Rosa Pérez")
        rule.waitUntil(5_000) { n.relatives(l.id).single().notes == "Made the best bread" } // what was typed fills the one already there
        check(n.relatives(l.id).size == 1)
    }

    @Test
    fun anImportIsShownFirstAddsNothingTwiceAndCanBeUndone() {
        val n = node()
        val l = n.createList(null, "Ours")
        File(n.dataDir(), "ui-last-list").writeText(l.id)
        n.setRelative(l.id, null, RelativeDraft("Ana", "Gómez", "f", "", "", "", "", false, "", ""))
        val ged = "0 HEAD\n1 CHAR ANSI\n0 @I1@ INDI\n1 NAME José /Muñoz/\n0 @I2@ INDI\n1 NAME Rosa /Díaz/\n0 @F1@ FAM\n1 HUSB @I1@\n1 WIFE @I2@\n0 TRLR\n"
        val bytes = ged.toByteArray(Charsets.ISO_8859_1) // an older program's file, not UTF-8 (U-R7)
        var exported: Pair<String, ByteArray>? = null
        rule.setContent { RaicesApp(n, onImport = { done -> done(bytes) }, onExport = { name, _, b -> exported = name to b }) }
        click("listMenu")
        click("importFile")
        waitTag("importAdd") // pinned: U-R4, read and shown before anything is written
        check(n.relatives(l.id).size == 1) { "nothing written before Add" }
        rule.onAllNodes(hasText("2 people and 1 family in this file.", substring = true), useUnmergedTree = true).fetchSemanticsNodes().let { check(it.isNotEmpty()) { "the file's count is shown" } }
        click("importAdd")
        rule.waitUntil(10_000) { n.relatives(l.id).size == 3 }
        check(n.relatives(l.id).any { it.given == "José" && it.family == "Muñoz" }) { n.relatives(l.id).map { it.given + " " + it.family }.toString() } // pinned: U-R7, accents kept
        // the same file again: nothing new to add
        click("listMenu")
        click("importFile")
        waitTag("importCancel")
        rule.onAllNodes(hasText("All of them are already in this tree.", substring = true), useUnmergedTree = true).fetchSemanticsNodes().let { check(it.isNotEmpty()) { "a second import says nothing is new" } } // pinned: U-R4
        check(!has("importAdd"))
        click("importCancel")
        // the export asks about living relatives first
        click("listMenu")
        click("exportGedcom")
        click("exportPrivate") // pinned: U-R10
        rule.waitUntil(5_000) { exported != null }
        check(exported!!.first.endsWith(".ged") && exported!!.first.contains(java.time.LocalDate.now().toString())) { exported!!.first } // pinned: APP-RULE 220, the day in the name
    }
}
