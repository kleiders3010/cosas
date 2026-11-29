package com.jurisgames.raices.desktop

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.jurisgames.raices.core.KtNode
import com.jurisgames.raices.core.NodeOptions
import com.jurisgames.raices.core.Platform
import com.jurisgames.raices.core.RelativeDraft
import com.jurisgames.raices.ui.RaicesApp
import com.jurisgames.raices.ui.homeHue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Phone-sized pictures of a family tree with three generations, for a review or the store (-Pshots=<folder>); skipped
 * otherwise. Also checks the phone layout keeps the "Add a person" button on screen.
 */
@OptIn(ExperimentalTestApi::class)
class PhoneShotsTest {
    // -Pstore: Google Play size (1080x1920 at a phone's 2.625 density) instead of the 412x860 review size
    private val store = System.getProperty("kt.shots.store") == "true"
    // sample names in the language the shots are taken in (-Plang=es for the Spanish store listing)
    private val es = System.getProperty("kt.lang") == "es"
    private fun t(en: String, sp: String) = if (es) sp else en
    private val out = System.getProperty("kt.shots")?.takeIf { it.isNotBlank() }?.let { File(it).apply { mkdirs() } }

    @Test
    fun phone() = flow(if (store) 1080 else 412, if (store) 1920 else 860, fit = false)

    /** APP-RULES 196: the same screens on a small phone (360 dp), every fixed button wholly on screen (PhoneFit.kt). */
    @Test
    fun everyButtonFitsASmallPhone() { if (!store) flow(360, 760, fit = true) }

    private fun flow(w: Int, h: Int, fit: Boolean) = runDesktopComposeUiTest(width = w, height = h) {
        val problems = mutableListOf<String>()
        val home = Files.createTempDirectory("kt-phone").toFile()
        val n = KtNode.open(File(home, "identity").path, File(home, "data").path, System.getProperty("kt.worker"),
            NodeOptions(Platform.DESKTOP, listOf("ws://127.0.0.1:9"), false, false, "127.0.0.1:0", "", ""))
        val l = n.createList(null, t("Our family", "Nuestra familia"))
        n.setListStyle(l.id, homeHue(0), 1u, null)
        File(n.dataDir(), "ui-last-list").writeText(l.id)
        // a made-up family: grandparents on both sides, their children, grandchildren and a great-granddaughter
        fun p(given: String, family: String, sex: String, born: String, place: String = "", died: String = "", notes: String = "") =
            n.setRelative(l.id, null, RelativeDraft(given, family, sex, born, place, died, "", died.isNotEmpty(), notes, ""))
        val g1 = p(t("George", "José"), t("Miller", "Fernández"), "m", "1931-04-12", t("Leeds", "Santander"), "2004-09-30", t("Worked forty years on the railway.", "Trabajó cuarenta años en el ferrocarril."))
        val g2 = p(t("Margaret", "María"), t("Brown", "López"), "f", "1935-06-02", t("York", "Oviedo"), "2019-01-15")
        val g3 = p(t("Arthur", "Antonio"), t("Davies", "Ruiz"), "m", "1938", t("Cardiff", "Rosario"), "2015")
        val g4 = p(t("Edith", "Elena"), t("Clark", "Martín"), "f", "~1940", t("Swansea", "Córdoba"))
        val dad = p(t("Charles", "Carlos"), t("Miller", "Fernández López"), "m", "1962-11-03", t("Leeds", "Buenos Aires"))
        val aunt = p(t("Anne", "Ana"), t("Miller", "Fernández López"), "f", "1966-02-20", t("Leeds", "Buenos Aires"))
        val mum = p(t("Laura", "Laura"), t("Davies", "Ruiz Martín"), "f", "1965-08-17", t("Cardiff", "Rosario"))
        val sofia = p(t("Sophie", "Sofía"), t("Miller", "Fernández Ruiz"), "f", "1990-03-09", t("Manchester", "La Plata"))
        val martin = p(t("Martin", "Martín"), t("Miller", "Fernández Ruiz"), "m", "1994-07-21", t("Manchester", "La Plata"))
        val diego = p(t("Daniel", "Diego"), t("Taylor", "Torres"), "m", "1989-12-01")
        val vale = p(t("Violet", "Valentina"), t("Taylor", "Torres Fernández"), "f", "2019-05-28")
        n.addChild(l.id, g1, g2, dad)
        n.addChild(l.id, g1, g2, aunt)
        n.addChild(l.id, g3, g4, mum)
        val couple = n.addChild(l.id, dad, mum, sofia)
        n.addChild(l.id, dad, mum, martin)
        n.family(l.id, couple)?.let { n.setFamily(l.id, it.copy(wed = "1988-10-15", place = t("Leeds", "Buenos Aires"))) }
        n.addChild(l.id, sofia, diego, vale)
        setContent {
            if (store) androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(2.625f)) { RaicesApp(n) }
            else RaicesApp(n)
        }
        fun waitTag(tag: String) = waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        fun open(given: String, family: String) { waitTag("person-$given $family"); onAllNodes(hasTestTag("person-$given $family"))[0].performClick() }
        waitTag("peopleCount")
        check(onAllNodes(hasTestTag("addPerson")).fetchSemanticsNodes().isNotEmpty()) { "the Add button is there on a phone" }
        fun shot(name: String) {
            // APP-RULE 225: a store picture is fit-checked too, so a broken label never goes public
            if (fit || store) problems += buttonsFit(w, name, 0)
            if (fit) return
            val o = out ?: return
            // the pointer leaves the screen: the row just clicked kept its grey hover colour in the 1.0 pictures
            onAllNodes(isRoot())[0].performMouseInput { moveTo(androidx.compose.ui.geometry.Offset(width * 0.45f, 12f)) } // onto the title bar: nothing there reacts to it
            waitForIdle()
            val roots = onAllNodes(isRoot())
            val count = roots.fetchSemanticsNodes().size
            val base = roots[0].captureToImage().toAwtImage()
            val img = java.awt.image.BufferedImage(base.getWidth(null), base.getHeight(null), java.awt.image.BufferedImage.TYPE_INT_RGB)
            val g = img.createGraphics()
            g.drawImage(base, 0, 0, null)
            for (i in 1 until count) {
                val top = roots[i].captureToImage().toAwtImage()
                g.color = java.awt.Color(0, 0, 0, 90)
                g.fillRect(0, 0, img.width, img.height)
                g.drawImage(top, (img.width - top.getWidth(null)) / 2, (img.height - top.getHeight(null)) / 2, null)
            }
            g.dispose()
            javax.imageio.ImageIO.write(img, "png", File(o, (if (store) "store-" else "phone-") + "$name.png"))
        }
        shot("1-people")
        open(t("Sophie", "Sofía"), t("Miller", "Fernández Ruiz"))
        waitTag("secPartners")
        shot("2-person")
        onAllNodes(hasTestTag("showAncestors"))[0].performClick()
        waitTag("gen2")
        shot("3-ancestors")
        onAllNodes(hasTestTag("back"))[0].performClick()
        waitTag("secPartners")
        onAllNodes(hasTestTag("back"))[0].performClick()
        open(t("George", "José"), t("Miller", "Fernández"))
        waitTag("showDescendants")
        onAllNodes(hasTestTag("showDescendants"))[0].performClick()
        waitTag("descCounts")
        shot("4-descendants")
        onAllNodes(hasTestTag("back"))[0].performClick()
        waitTag("editPerson")
        onAllNodes(hasTestTag("editPerson"))[0].performClick()
        waitTag("born-y")
        shot("5-editor")
        n.close()
        check(problems.isEmpty()) { problems.joinToString("\n") }
    }
}
