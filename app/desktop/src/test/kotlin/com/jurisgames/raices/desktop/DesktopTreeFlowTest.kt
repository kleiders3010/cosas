package com.jurisgames.raices.desktop

import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.jurisgames.raices.core.KtNode
import com.jurisgames.raices.core.NodeOptions
import com.jurisgames.raices.core.Platform
import com.jurisgames.raices.ui.RaicesApp
import org.junit.After
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Raíces's main path driven like a person would: the first person, then their parent, a partner and a child with the
 * partner, from the person's page; a date with only a year and "about"; a person being written survives the app
 * closing (APP-RULE 237); a wrong date says what to write and saves nothing.
 */
class DesktopTreeFlowTest {
    @get:Rule
    val rule = createComposeRule()
    private val nodes = mutableListOf<KtNode>()

    @After
    fun stop() = nodes.forEach { runCatching { it.close() } }

    private fun node(): KtNode {
        val home = Files.createTempDirectory("kt-flow").toFile()
        val options = NodeOptions(Platform.DESKTOP, listOf("ws://127.0.0.1:9"), false, false, "127.0.0.1:0", "", "")
        return KtNode.open(File(home, "identity").path, File(home, "data").path, System.getProperty("kt.worker"), options).also { nodes += it }
    }

    private fun has(tag: String) = rule.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun waitTag(tag: String) = rule.waitUntil(5_000) { has(tag) }
    private fun click(tag: String) { waitTag(tag); rule.onNodeWithTag(tag).performClick() }
    private fun type(tag: String, text: String) { waitTag(tag); rule.onNodeWithTag(tag).performTextInput(text) }

    @Test
    fun aFamilyIsBuiltFromOnePersonsPage() {
        val n = node()
        val l = n.createList(null, "Ours")
        File(n.dataDir(), "ui-last-list").writeText(l.id)
        rule.setContent { RaicesApp(n) }
        click("addFirst")
        type("given", "Rosa")
        type("family", "Pérez")
        type("born-y", "1950") // pinned: a year alone is a date
        click("born-about")
        click("savePerson")
        rule.waitUntil(5_000) { n.relatives(l.id).size == 1 }
        val rosa = n.relatives(l.id).single()
        check(rosa.born == "~1950") { "about 1950 is kept as ~1950: ${rosa.born}" } // pinned: the core's form
        waitTag("secParents") // a new person opens on their page

        click("addParent")
        click("chooseNew")
        type("given", "Juan")
        click("savePerson")
        rule.waitUntil(5_000) { n.relativePage(l.id, rosa.id)?.parents?.size == 1 }
        waitTag("person-Juan")

        click("addPartner")
        click("chooseNew")
        type("given", "Luis")
        type("family", "Gómez")
        click("savePerson")
        rule.waitUntil(5_000) { n.relativePage(l.id, rosa.id)?.partners?.singleOrNull()?.partner?.given == "Luis" }

        click("addChildWith")
        click("chooseNew")
        type("given", "Sol")
        click("savePerson")
        rule.waitUntil(5_000) { n.descendants(l.id, rosa.id, 3u).map { it.person.given } == listOf("Sol") }
        val sol = n.relatives(l.id).first { it.given == "Sol" }
        check(sol.family == "Pérez") { "a new child starts with the parent's surname: ${sol.family}" } // pinned: decision, the surname is prefilled from the parent
        check(n.relativePage(l.id, sol.id)!!.parents.map { it.given }.toSet() == setOf("Rosa", "Luis")) { "Sol's parents are the couple" }
        waitTag("person-Sol Pérez")

        // the ancestors of Sol: Rosa and Luis, then Juan as Rosa's father's slot, and an Add where nobody is known
        rule.onNodeWithTag("person-Sol Pérez").performClick()
        click("showAncestors")
        waitTag("gen2")
        rule.onAllNodes(hasText("Juan", substring = true), useUnmergedTree = true).fetchSemanticsNodes().let { check(it.isNotEmpty()) { "Juan shows as a grandparent" } }
        // grandparents are slots 4-7: Juan fills one, the other three (Rosa's other parent, both of Luis's) offer Add
        check((4..7).count { has("addAt$it") } == 3) { "the unknown grandparents can be added from there" } // pinned: 4 grandparent slots, 1 known
    }

    @Test
    fun aPersonBeingWrittenIsNeverLostSilently() {
        val n = node()
        val l = n.createList(null, "Ours")
        File(n.dataDir(), "ui-last-list").writeText(l.id)
        val life = mutableIntStateOf(0)
        rule.setContent { key(life.intValue) { RaicesApp(n) } }
        click("addFirst")
        type("notesField", "Came from Galicia in 1952") // pinned: typed before any name
        type("born-y", "19") // not a year yet
        click("savePerson")
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("Write a name, or at least a surname."), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() } // pinned: the message
        check(n.relatives(l.id).isEmpty())
        type("given", "Ana")
        click("savePerson")
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("Write the year with four digits", substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() } // pinned: the date message
        check(n.relatives(l.id).isEmpty()) { "a wrong date saves nothing" }
        // the app closes (Android killed it): the editor comes back with the text
        rule.waitUntil(5_000) { File(n.dataDir(), "ui-draft-" + l.id).exists() }
        life.intValue++
        waitTag("restoredDraft")
        check(rule.onAllNodes(hasText("Came from Galicia", substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()) { "the draft's text is back" }
        // Close asks; Discard drops it and the file
        click("editorClose")
        click("askDiscard")
        rule.waitUntil(5_000) { !File(n.dataDir(), "ui-draft-" + l.id).exists() }
        check(n.relatives(l.id).isEmpty())
        waitTag("addFirst")
    }
}
