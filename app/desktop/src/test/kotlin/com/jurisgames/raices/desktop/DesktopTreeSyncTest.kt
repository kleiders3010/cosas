package com.jurisgames.raices.desktop

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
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
 * A shared tree on two devices: Alex starts it with a couple and invites Sam; while apart, each adds a child to the
 * same couple and Sam corrects a grandmother's birth year; after they sync both see the same people and both
 * children under the couple. Two nodes and a local loopback relay; nothing leaves this machine.
 */
class DesktopTreeSyncTest {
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

    private fun d(given: String, born: String = "") = RelativeDraft(given, "Pérez", "", born, "", "", "", false, "", "")

    @Test
    fun twoRelativesAddChildrenToTheSameCoupleAtOnce() {
        val a = node("alex")
        val b = node("sam")
        a.setDisplayName("Alex")
        b.setDisplayName("Sam")
        val home = a.createList(null, "Pérez")
        val rosa = a.setRelative(home.id, null, d("Rosa", "1950"))
        val luis = a.setRelative(home.id, null, d("Luis"))
        a.addPartner(home.id, rosa, luis, false)
        val shared = a.shareList(home.id)
        val invite = a.invite(shared.groupId, 7u)
        a.syncNow()
        b.joinCode(invite.link)
        fun bList() = b.lists().find { it.name == "Pérez" }
        until("Sam never got the tree") { bList()?.let { l -> runCatching { b.relatives(l.id).size == 2 }.getOrDefault(false) } == true }
        val bl = bList()!!

        // Both add a child to Rosa and Luis while apart (no sync in between); Sam also fixes Rosa's year.
        val ana = a.setRelative(shared.id, null, d("Ana"))
        a.addChild(shared.id, rosa, luis, ana)
        val sol = b.setRelative(bl.id, null, d("Sol"))
        b.addChild(bl.id, rosa, luis, sol)
        b.setRelative(bl.id, rosa, d("Rosa", "1951"))
        until("the changes never met") { a.relatives(shared.id).size == 4 && b.relatives(bl.id).size == 4 && a.relative(shared.id, rosa)?.born == "1951" }

        check(a.relatives(shared.id) == b.relatives(bl.id)) { "both devices show the same people" }
        val kids = a.relativePage(shared.id, rosa)!!.partners.single().children.map { it.given }.toSet()
        check(kids == setOf("Ana", "Sol")) { "both children are under the one couple: $kids" }
        check(b.relativePage(bl.id, rosa)!!.partners.single().children.size == 2) { "on Sam's device too" }

        // Sam's screen shows the shared tree; Rosa's page lists both children.
        rule.setContent { RaicesApp(b) }
        rule.waitUntil(10_000) { rule.onAllNodes(hasTestTag("person-Rosa Pérez"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("person-Rosa Pérez").performClick()
        rule.waitUntil(5_000) {
            listOf("person-Ana Pérez", "person-Sol Pérez").all { rule.onAllNodes(hasTestTag(it), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        }
    }
}
