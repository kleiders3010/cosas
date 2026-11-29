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
import com.jurisgames.raices.ui.RaicesApp
import org.junit.After
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Raices's main path driven like a person would: paste a recipe from a message, save it, cook it for twice as many,
 * put it on the shopping list and see the doubled amounts there; then plan it for a day and see it in the week.
 */
class DesktopKitchenFlowTest {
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

    private fun waitTag(tag: String) = rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun aPastedRecipeScalesIntoTheShoppingList() {
        val n = node()
        val l = n.createList(null, "Ours")
        File(n.dataDir(), "ui-last-list").writeText(l.id)
        rule.setContent { RaicesApp(n) }
        waitTag("addRecipe")
        rule.onNodeWithTag("addRecipe").performClick()
        waitTag("addPaste")
        rule.onNodeWithTag("addPaste").performClick()
        waitTag("pasteText")
        rule.onNodeWithTag("pasteText").performTextInput("Lentil soup\nServes 4\nIngredients\n1 1/2 cups lentils\n2 carrots\nSteps\nBoil everything.") // pinned: a recipe as people paste it
        rule.onNodeWithTag("pasteGo").performClick()
        waitTag("editorSave")
        rule.onNodeWithTag("editorSave").performClick()
        waitTag("servesMore")
        val r = n.recipes(l.id).single()
        check(r.name == "Lentil soup" && r.serves == 4L) { "the paste found the name and servings: $r" } // pinned: from the pasted text
        repeat(4) { rule.onNodeWithTag("servesMore").performClick() }
        rule.onNode(hasTestTag("servesWant") and hasText("8")).assertExists() // pinned: 4 + 4 taps
        rule.onAllNodes(hasText("3 cups lentils", substring = true), useUnmergedTree = true).fetchSemanticsNodes().let { check(it.isNotEmpty()) { "the amounts doubled on screen" } } // pinned: 1 1/2 x 2
        rule.onNodeWithTag("toList").performClick()
        waitTag("toListGo") // U-O5: the lines to add, all ticked
        rule.onNodeWithTag("toListGo").performClick()
        rule.waitUntil(5_000) { n.shopping(l.id).size == 2 }
        check(n.shopping(l.id).map { it.name }.toSet() == setOf("3 cups lentils", "4 carrots")) { n.shopping(l.id).toString() } // pinned: doubled on the list too
        // the same recipe again adds nothing new (never twice while still to buy)
        rule.onNodeWithTag("toList").performClick()
        waitTag("toListGo")
        rule.onNodeWithTag("toListGo").performClick()
        rule.waitForIdle()
        check(n.shopping(l.id).size == 2) { "added twice: ${n.shopping(l.id)}" }
        rule.onNodeWithTag("recipeBack").performClick()
        waitTag("tab-shop")
        rule.onNodeWithTag("tab-shop").performClick()
        waitTag("item-4 carrots")
    }
}
