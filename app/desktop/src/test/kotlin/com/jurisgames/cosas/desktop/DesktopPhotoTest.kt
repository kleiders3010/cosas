package com.jurisgames.cosas.desktop

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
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

/** A thing's one photo: picked on its page, shown on its row, removed with Undo putting the same photo back. */
class DesktopPhotoTest {
    @get:Rule
    val rule = createComposeRule()
    private val nodes = mutableListOf<KtNode>()

    @After
    fun stop() = nodes.forEach { runCatching { it.close() } }

    private fun node(): KtNode {
        val home = Files.createTempDirectory("kt-photo").toFile()
        val options = NodeOptions(Platform.DESKTOP, listOf("ws://127.0.0.1:9"), false, false, "127.0.0.1:0", "", "")
        return KtNode.open(File(home, "identity").path, File(home, "data").path, System.getProperty("kt.worker"), options).also { nodes += it }
    }

    private fun count(tag: String) = rule.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().size
    private fun waitTag(tag: String) = rule.waitUntil(5_000) { count(tag) > 0 }
    private fun click(tag: String) { waitTag(tag); rule.onNodeWithTag(tag).performClick() }

    /** A real small JPEG, as Images.compress makes them. */
    private fun jpeg(): ByteArray {
        val img = java.awt.image.BufferedImage(64, 64, java.awt.image.BufferedImage.TYPE_INT_RGB)
        img.createGraphics().apply { color = java.awt.Color(180, 120, 60); fillRect(0, 0, 64, 64); dispose() }
        return java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(img, "jpg", it) }.toByteArray()
    }

    @Test
    fun aPhotoIsPickedShownOnRowsAndRemovedWithUndo() {
        val n = node()
        val l = n.createList(null, "Ours")
        File(n.dataDir(), "ui-last-list").writeText(l.id)
        val drill = n.setThing(l.id, null, ThingDraft("Drill", "", 1, 0, "", "", "", "", "", emptyList()))
        val bytes = jpeg()
        rule.setContent { CosasApp(n, decodeImage = Images::decode, onPickImage = { done -> done(bytes) }) }
        waitTag("thing-Drill")
        check(count("photo") == 0) // pinned: no photo yet, the icon holds the place
        click("thing-Drill")
        click("photoButton") // no photo yet: picks one at once
        rule.waitUntil(5_000) { n.thingPhoto(l.id, drill) != null }
        check(n.thingsWithPhoto(l.id) == listOf(drill)) // pinned: stored on the thing, one photo
        rule.waitUntil(5_000) { count("photo") > 0 } // shown on the page
        click("photoButton")
        click("photoRemove")
        rule.waitUntil(5_000) { n.thingPhoto(l.id, drill) == null }
        rule.waitUntil(5_000) { rule.onAllNodes(androidx.compose.ui.test.hasText("Undo")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(androidx.compose.ui.test.hasText("Undo")).performClick()
        rule.waitUntil(5_000) { n.thingPhoto(l.id, drill)?.contentEquals(bytes) == true } // pinned: Undo puts the same photo back
    }
}
