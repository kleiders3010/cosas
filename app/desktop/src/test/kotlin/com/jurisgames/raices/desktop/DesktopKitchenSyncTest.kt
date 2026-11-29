package com.jurisgames.raices.desktop

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.jurisgames.raices.core.KtNode
import com.jurisgames.raices.core.NodeOptions
import com.jurisgames.raices.core.Platform
import com.jurisgames.raices.core.RecipeDraft
import com.jurisgames.raices.ui.RaicesApp
import com.jurisgames.raices.ui.today
import org.junit.After
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * A shared kitchen on two devices: Alex makes it and invites Sam; while apart, Alex saves a recipe and Sam ticks the
 * milk and adds bread; after they sync both see the same recipes, plan and list. Two nodes and a local loopback relay;
 * nothing leaves this machine.
 */
class DesktopKitchenSyncTest {
    @get:Rule
    val rule = createComposeRule()

    private val port = 18800 + (ProcessHandle.current().pid() % 300).toInt()
    private val relay: Process = ProcessBuilder(System.getProperty("kt.cli"), "relay", "--port", port.toString()).redirectErrorStream(true).start().also {
        it.inputStream.bufferedReader().readLine()
    }
    private val nodes = mutableListOf<KtNode>()

    @After
    fun stop() {
        nodes.forEach { runCatching { it.close() } }
        relay.destroyForcibly()
    }

    private fun node(tag: String): KtNode {
        val home = Files.createTempDirectory("kt-$tag").toFile()
        val options = NodeOptions(Platform.DESKTOP, listOf("ws://127.0.0.1:$port"), false, false, "127.0.0.1:0", tag, "")
        return KtNode.open(File(home, "identity").path, File(home, "data").path, System.getProperty("kt.worker"), options).also { nodes += it }
    }

    private fun until(what: String, seconds: Int = 180, ok: () -> Boolean) {
        val deadline = System.currentTimeMillis() + seconds * 1000L
        while (!ok()) {
            check(System.currentTimeMillis() < deadline) { what }
            nodes.forEach { it.syncNow() }
        }
    }

    @Test
    fun twoPeopleChangeTheKitchenAtOnce() {
        val a = node("alex")
        val b = node("sam")
        a.setDisplayName("Alex")
        b.setDisplayName("Sam")
        val home = a.createList(null, "Kitchen")
        val soup = a.setRecipe(home.id, null, RecipeDraft("Soup", 4, 30, "4 carrots\n1 onion", "Cut\nBoil", listOf("dinner"), "", ""))
        a.addToList(home.id, listOf("Milk"))
        val shared = a.shareList(home.id)
        val invite = a.invite(shared.groupId, 7u)
        a.syncNow()
        b.joinCode(invite.link)
        fun bList() = b.lists().find { it.name == "Kitchen" }
        until("Sam never got the kitchen") { bList()?.let { l -> runCatching { b.recipes(l.id).size == 1 && b.shopping(l.id).size == 1 }.getOrDefault(false) } == true }
        val bl = bList()!!

        // Both change it while apart (no sync in between).
        a.setRecipe(shared.id, null, RecipeDraft("Cake", 8, 0, "3 eggs", "", emptyList(), "", ""))
        a.addMeal(shared.id, today(), "dinner", soup, "", 2)
        b.tickItem(bl.id, b.shopping(bl.id).single().id, true)
        b.addToList(bl.id, listOf("Bread"))
        until("the changes never met") { a.shopping(shared.id).size == 2 && b.recipes(bl.id).size == 2 && b.plan(bl.id, today(), today()).size == 1 }

        check(a.recipes(shared.id) == b.recipes(bl.id)) { "both devices show the same recipes" }
        check(a.shopping(shared.id).map { it.name to (it.doneMs > 0uL) } == b.shopping(bl.id).map { it.name to (it.doneMs > 0uL) }) { "and the same list" }
        check(a.shopping(shared.id).first { it.name == "Milk" }.doneMs > 0uL) { "Sam's tick reached Alex" }

        // Sam's screen shows the shared kitchen with Alex's two recipes.
        rule.setContent { RaicesApp(b) }
        rule.waitUntil(10_000) { rule.onAllNodes(hasTestTag("recipe-Cake"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("recipe-Soup").performClick()
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("4 carrots", substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
    }
}
