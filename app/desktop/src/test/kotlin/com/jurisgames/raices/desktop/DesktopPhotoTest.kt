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

/** U-R24 (2026-11-29): one photo per person, picked on their page, shown round on rows and the page, removed with Undo. */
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
        val rosa = n.setRelative(l.id, null, RelativeDraft("Rosa", "Pérez", "f", "1931", "", "", "", false, "", ""))
        val bytes = jpeg()
        rule.setContent { RaicesApp(n, decodeImage = Images::decode, onPickImage = { done -> done(bytes) }) }
        waitTag("person-Rosa Pérez")
        check(count("photo") == 0) // pinned: no photo yet, the icon holds the place
        click("person-Rosa Pérez")
        click("photoButton") // no photo yet: picks one at once
        rule.waitUntil(5_000) { n.relativePhoto(l.id, rosa) != null }
        check(n.relativesWithPhoto(l.id) == listOf(rosa)) // pinned: stored on the person, one photo
        rule.waitUntil(5_000) { count("photo") > 0 } // shown on the page
        click("photoButton")
        click("photoRemove")
        rule.waitUntil(5_000) { n.relativePhoto(l.id, rosa) == null }
        rule.waitUntil(5_000) { rule.onAllNodes(androidx.compose.ui.test.hasText("Undo")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(androidx.compose.ui.test.hasText("Undo")).performClick()
        rule.waitUntil(5_000) { n.relativePhoto(l.id, rosa)?.contentEquals(bytes) == true } // pinned: Undo puts the same photo back
    }
}
