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

/** U-O3 / APP-RULE 237: a recipe being typed survives the app closing, Back without a name asks, Save says why. */
class DesktopDraftTest {
    @get:Rule
    val rule = createComposeRule()
    private val nodes = mutableListOf<KtNode>()

    @After
    fun stop() = nodes.forEach { runCatching { it.close() } }

    private fun node(): KtNode {
        val home = Files.createTempDirectory("kt-draft").toFile()
        val options = NodeOptions(Platform.DESKTOP, listOf("ws://127.0.0.1:9"), false, false, "127.0.0.1:0", "", "")
        return KtNode.open(File(home, "identity").path, File(home, "data").path, System.getProperty("kt.worker"), options).also { nodes += it }
    }

    private fun has(tag: String) = rule.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun waitTag(tag: String) = rule.waitUntil(5_000) { has(tag) }

    @Test
    fun aRecipeBeingTypedIsNeverLostSilently() {
        val n = node()
        val l = n.createList(null, "Ours")
        File(n.dataDir(), "ui-last-list").writeText(l.id)
        val life = mutableIntStateOf(0)
        rule.setContent { key(life.intValue) { RaicesApp(n) } }
        waitTag("addRecipe")
        rule.onNodeWithTag("addRecipe").performClick()
        waitTag("addWrite")
        rule.onNodeWithTag("addWrite").performClick()
        waitTag("recipeIngredients")
        rule.onNodeWithTag("recipeIngredients").performTextInput("2 cups flour") // pinned: typed before any name
        // Save with no name says what is missing, and saves nothing
        rule.onNodeWithTag("editorSave").performClick()
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("Give it a name"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() } // pinned: U-O3 message
        check(n.recipes(l.id).isEmpty())
        // the app closes (Android killed it): the editor comes back with the text
        rule.waitUntil(5_000) { File(n.dataDir(), "ui-draft-" + l.id).exists() }
        life.intValue++
        waitTag("draftBack")
        check(rule.onAllNodes(hasText("2 cups flour", substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()) { "the draft's text is back" }
        // Back with no name asks; Save there keeps it as "Untitled recipe"
        rule.onNodeWithTag("editorBack").performClick()
        waitTag("askSave")
        rule.onNodeWithTag("askSave").performClick()
        rule.waitUntil(5_000) { n.recipes(l.id).size == 1 }
        check(n.recipes(l.id).single().name == "Untitled recipe") // pinned: the fill-in name
        check(!File(n.dataDir(), "ui-draft-" + l.id).exists()) { "the draft is gone once saved" }
    }
}
