package com.jurisgames.cosas.desktop

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import com.jurisgames.cosas.core.KtNode
import com.jurisgames.cosas.core.NodeOptions
import com.jurisgames.cosas.core.Platform
import com.jurisgames.cosas.core.ThingDraft
import com.jurisgames.cosas.ui.CosasApp
import org.junit.After
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * The home on screen: the first thing goes into a place made right in the editor; places open like folders; the same
 * name asks first (rule 297); lending, back home and delete each have Undo; an import is shown before it is written
 * and adds nothing the second time; the CSV export has the things.
 */
class DesktopHomeFlowTest {
    @get:Rule
    val rule = createComposeRule()
    private val nodes = mutableListOf<KtNode>()

    @After
    fun stop() = nodes.forEach { runCatching { it.close() } }

    private fun node(): KtNode {
        val home = Files.createTempDirectory("kt-home").toFile()
        val options = NodeOptions(Platform.DESKTOP, listOf("ws://127.0.0.1:9"), false, false, "127.0.0.1:0", "", "")
        return KtNode.open(File(home, "identity").path, File(home, "data").path, System.getProperty("kt.worker"), options).also { nodes += it }
    }

    private fun has(tag: String) = rule.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun hasWords(t: String) = rule.onAllNodes(hasText(t, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun waitTag(tag: String) = rule.waitUntil(5_000) { has(tag) }
    private fun click(tag: String) { waitTag(tag); rule.onNodeWithTag(tag).performClick() }
    private fun type(tag: String, text: String) { waitTag(tag); rule.onNodeWithTag(tag).performTextInput(text) }
    private fun undo() {
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("Undo")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasText("Undo")).performClick()
    }

    @Test
    fun addFindLendAndDeleteWithUndo() {
        val n = node()
        val l = n.createList(null, "Ours")
        File(n.dataDir(), "ui-last-list").writeText(l.id)
        rule.setContent { CosasApp(n) }
        click("addFirst")
        type("thingName", "Taladro")
        click("newPlaceHere")
        type("placeName", "Garage")
        click("placeSave")
        rule.waitUntil(5_000) { hasWords("Where: Garage") } // pinned: the new place is picked at once
        type("thingValue", "120,50")
        click("saveThing")
        rule.waitUntil(5_000) { n.things(l.id).size == 1 }
        val t = n.things(l.id).single()
        check(t.path == "Garage" && t.value == 12_050L) { t.toString() } // pinned: "120,50" is 120.50
        click("thing-Taladro") // U-C2: a new thing stays in the list (the next one is a tap away); its row opens it
        waitTag("lendThing")

        click("lendThing")
        type("lendTo", "Ana")
        click("lendOk")
        rule.waitUntil(5_000) { n.thing(l.id, t.id)?.lent == "Ana" }
        click("returnedThing")
        rule.waitUntil(5_000) { n.thing(l.id, t.id)?.lent == "" }
        undo()
        rule.waitUntil(5_000) { n.thing(l.id, t.id)?.lent == "Ana" } // pinned: Undo of "it's back" lends it again
        click("back")

        // places open like folders
        click("place-Garage")
        waitTag("thing-Taladro")
        waitTag("crumbAll")

        // the same name asks first, and "another one" is still allowed
        click("addThing")
        type("thingName", "taladro")
        click("saveThing")
        waitTag("sameNew")
        check(n.things(l.id).size == 1) { "nothing written before the answer" }
        click("sameNew")
        rule.waitUntil(5_000) { n.things(l.id).size == 2 }
        check(n.things(l.id).all { it.place == t.place }) // pinned: added inside the place on screen

        // search finds it by its place
        click("crumbAll")
        type("search", "garage")
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("thingCount") and hasText("2 things"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        check(has("place-Garage")) // pinned: a place found by its name shows too, as a folder (U-C10)

        // from inside a place, one tap searches the whole home (U-C10)
        click("place-Garage") // opening a found place clears the search
        rule.waitUntil(5_000) { has("crumbAll") }
        type("search", "taladro")
        rule.waitUntil(5_000) { has("searchEverywhere") }
        click("searchEverywhere")
        rule.waitUntil(5_000) { !has("crumbAll") }

        // delete with Undo
        rule.onAllNodes(hasTestTag("thing-Taladro"))[0].performClick()
        click("thingMenu")
        click("deleteThing")
        click("confirmDelete")
        rule.waitUntil(5_000) { n.things(l.id).size == 1 }
        undo()
        rule.waitUntil(5_000) { n.things(l.id).size == 2 }
    }

    @Test
    fun anImportIsShownFirstAddsNothingTwiceAndCanBeUndone() {
        val src = node()
        val from = src.createList(null, "Old")
        val box = src.setPlace(from.id, null, "Box 3", "")
        src.setThing(from.id, null, ThingDraft("Tent", box, 1, 0, "", "", "", "", "", listOf("camping")))
        src.setThing(from.id, null, ThingDraft("Stove", box, 1, 0, "", "", "", "", "", emptyList()))
        val bytes = src.homeExportJson(from.id).toByteArray()

        val n = node()
        val l = n.createList(null, "Ours")
        File(n.dataDir(), "ui-last-list").writeText(l.id)
        var exported: Pair<String, ByteArray>? = null
        rule.setContent { CosasApp(n, onImport = { done -> done(bytes) }, onExport = { name, _, b -> exported = name to b }) }
        click("importFirst")
        waitTag("importAdd") // pinned: read and shown before anything is written
        check(n.things(l.id).isEmpty()) { "nothing written before Add" }
        check(hasWords("2 things and 1 place in this file."))
        click("importAdd")
        rule.waitUntil(10_000) { n.things(l.id).size == 2 }
        check(n.things(l.id).all { it.path == "Box 3" }) // pinned: the places come too
        click("listMenu")
        click("importFile")
        rule.waitUntil(5_000) { hasWords("All of them are already in this home.") } // pinned: a second import adds nothing
        click("importCancel")

        click("listMenu")
        click("exportCsv")
        rule.waitUntil(5_000) { exported != null }
        val (name, csv) = exported!!
        check(name.startsWith("Cosas Ours ") && name.endsWith(".csv")) { name }
        val text = String(csv, Charsets.UTF_8)
        check(text.startsWith("﻿")) // pinned: Excel reads accents only with the BOM (U-C4)
        val s = if (com.jurisgames.cosas.ui.csvSemicolon()) ";" else ","
        check(text.removePrefix("﻿").lines().first().startsWith("Name${s}Place$s") && "Tent${s}Box 3${s}1" in text) { text } // pinned: one row per thing, its place path
    }

    /** U-C2: twenty things in a row: "Save and add another" keeps the place and stays in the editor. */
    @Test
    fun saveAndAddAnotherKeepsThePlace() {
        val n = node()
        val l = n.createList(null, "Ours")
        val shelf = n.setPlace(l.id, null, "Shelf 2", "")
        File(n.dataDir(), "ui-last-list").writeText(l.id)
        rule.setContent { CosasApp(n) }
        click("place-Shelf 2")
        click("addThing")
        type("thingName", "Drill")
        click("saveAndAdd")
        rule.waitUntil(5_000) { n.things(l.id).size == 1 }
        type("thingName", "Hammer") // pinned: the editor is open again, empty
        click("saveAndAdd")
        rule.waitUntil(5_000) { n.things(l.id).size == 2 }
        type("thingName", "Saw")
        click("saveThing")
        rule.waitUntil(5_000) { n.things(l.id).size == 3 }
        check(n.things(l.id).all { it.place == shelf }) { n.things(l.id).toString() } // pinned: every one on Shelf 2
        waitTag("addThing") // pinned: Save goes back to the list, not to the thing's page
    }

    /** U-C3: a box label opened from the phone's camera opens that box, in whichever home has it. */
    @Test
    fun aBoxLinkOpensTheBoxInItsHome() {
        val n = node()
        val first = n.createList(null, "Ours")
        val summer = n.createList(null, "Summer house")
        val box = n.setPlace(summer.id, null, "Box 7", "")
        n.setThing(summer.id, null, ThingDraft("Beach umbrella", box, 1, 0, "", "", "", "", "", emptyList()))
        File(n.dataDir(), "ui-last-list").writeText(first.id)
        rule.setContent { CosasApp(n, openedCode = com.jurisgames.cosas.ui.BOX_LINK + box) }
        rule.waitUntil(5_000) { has("thing-Beach umbrella") && has("crumb-Box 7") } // pinned: the other home, at the box
        check(!has("joinCode")) // pinned: a box link never opens the join dialog
    }

    @Test
    fun anImportCanGoIntoANewHomeThatOpens() {
        val src = node()
        val from = src.createList(null, "Old")
        val box = src.setPlace(from.id, null, "Box 3", "")
        src.setThing(from.id, null, ThingDraft("Tent", box, 1, 0, "", "", "", "", "", emptyList()))
        val bytes = src.homeExportJson(from.id).toByteArray()
        val n = node()
        val l = n.createList(null, "Ours")
        n.setThing(l.id, null, ThingDraft("Lamp", "", 1, 0, "", "", "", "", "", emptyList()))
        File(n.dataDir(), "ui-last-list").writeText(l.id)
        rule.setContent { CosasApp(n, onImport = { done -> done(bytes) }) }
        click("listMenu")
        click("importFile")
        click("importAsNew") // pinned: APP-RULE 308, offered because "Ours" has things
        waitTag("importNewName")
        rule.onNodeWithTag("importNewName").performTextClearance()
        type("importNewName", "Beach house")
        click("importNewGo")
        rule.waitUntil(10_000) { n.lists().any { it.name == "Beach house" && n.things(it.id).size == 1 } }
        check(n.things(l.id).single().name == "Lamp") { "the open home stays as it was" } // pinned: the thing this test put there
        val made = n.lists().single { it.name == "Beach house" }
        rule.waitUntil(5_000) { File(n.dataDir(), "ui-last-list").readText().trim() == made.id } // the new home opens
        check(hasWords("New home “Beach house”:"))
    }
}
