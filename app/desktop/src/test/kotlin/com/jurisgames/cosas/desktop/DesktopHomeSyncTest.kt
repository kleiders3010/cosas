package com.jurisgames.cosas.desktop

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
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
 * A shared home on two devices: Alex starts it with a ladder and invites Sam; while apart, Alex lends the ladder and
 * Sam puts it in a new box in the garage and adds its value; after they sync both see all of it on the one ladder.
 * Two nodes and a local loopback relay; nothing leaves this machine.
 */
class DesktopHomeSyncTest {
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

    private fun d(name: String, place: String = "", value: Long = 0) = ThingDraft(name, place, 1, value, "", "", "", "", "", emptyList())

    @Test
    fun twoPeopleChangeTheSameThingAtOnce() {
        val a = node("alex")
        val b = node("sam")
        a.setDisplayName("Alex")
        b.setDisplayName("Sam")
        val home = a.createList(null, "Casa")
        val ladder = a.setThing(home.id, null, d("Ladder"))
        val shared = a.shareList(home.id)
        val invite = a.invite(shared.groupId, 7u)
        a.syncNow()
        b.joinCode(invite.link)
        fun bList() = b.lists().find { it.name == "Casa" }
        until("Sam never got the home") { bList()?.let { l -> runCatching { b.things(l.id).size == 1 }.getOrDefault(false) } == true }
        val bl = bList()!!

        // apart: Alex lends it; Sam makes Garage › Box 1, moves it there and says what it is worth
        a.lendThing(shared.id, ladder, "Tío Juan", "2026-11-29")
        val garage = b.setPlace(bl.id, null, "Garage", "")
        val box = b.setPlace(bl.id, null, "Box 1", garage)
        b.setThing(bl.id, ladder, d("Ladder", box, 4_500))
        until("the changes never met") {
            val x = a.thing(shared.id, ladder)
            x?.lent == "Tío Juan" && x.place == box && b.thing(bl.id, ladder)?.lent == "Tío Juan"
        }
        check(a.things(shared.id) == b.things(bl.id)) { "both devices show the same things" }
        check(a.thing(shared.id, ladder)!!.path == "Garage › Box 1") // pinned: the place made on the other device
        check(a.thing(shared.id, ladder)!!.value == 4_500L) // pinned: both edits kept, field by field

        // Sam's screen shows the shared home with the ladder lent out
        rule.setContent { CosasApp(b) }
        rule.waitUntil(10_000) { rule.onAllNodes(hasTestTag("place-Garage"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        rule.waitUntil(10_000) { rule.onAllNodes(hasText("Lent to Tío Juan", substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
    }
}
