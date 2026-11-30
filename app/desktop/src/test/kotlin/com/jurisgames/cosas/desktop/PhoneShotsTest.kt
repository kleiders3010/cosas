package com.jurisgames.cosas.desktop

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.jurisgames.cosas.core.KtNode
import com.jurisgames.cosas.core.NodeOptions
import com.jurisgames.cosas.core.Platform
import com.jurisgames.cosas.core.ThingDraft
import com.jurisgames.cosas.ui.CosasApp
import com.jurisgames.cosas.ui.homeHue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Phone-sized pictures of a home with rooms, a garage with boxes and things in them, for a review or the store
 * (-Pshots=<folder>); skipped otherwise. Also checks the phone layout keeps the "Add a thing" button on screen.
 */
@OptIn(ExperimentalTestApi::class)
class PhoneShotsTest {
    // -Pstore: Google Play size (1080x1920 at a phone's 2.625 density) instead of the 412x860 review size
    private val store = System.getProperty("kt.shots.store") == "true"
    // sample names in the language the shots are taken in (-Plang=es for the Spanish store listing)
    private val es = System.getProperty("kt.lang") == "es"
    private fun t(en: String, sp: String) = if (es) sp else en
    private val out = System.getProperty("kt.shots")?.takeIf { it.isNotBlank() }?.let { File(it).apply { mkdirs() } }

    // U-C12: money as the shot's reader writes it (US dollars in English, Argentine pesos in Spanish)
    private fun <T> inLocale(f: () -> T): T {
        val old = java.util.Locale.getDefault()
        java.util.Locale.setDefault(if (es) java.util.Locale.forLanguageTag("es-AR") else java.util.Locale.US)
        try { return f() } finally { java.util.Locale.setDefault(old) }
    }
    private fun v(usd: Long) = if (es) usd * 1000 else usd

    @Test
    fun phone() = inLocale { flow(if (store) 1080 else 412, if (store) 1920 else 860, fit = false) }

    /** APP-RULES 196: the same screens on a small phone (360 dp), every fixed button wholly on screen (PhoneFit.kt). */
    @Test
    fun everyButtonFitsASmallPhone() { if (!store) inLocale { flow(360, 760, fit = true) } }

    private fun flow(w: Int, h: Int, fit: Boolean) = runDesktopComposeUiTest(width = w, height = h) {
        val problems = mutableListOf<String>()
        val home = Files.createTempDirectory("kt-phone").toFile()
        val n = KtNode.open(File(home, "identity").path, File(home, "data").path, System.getProperty("kt.worker"),
            NodeOptions(Platform.DESKTOP, listOf("ws://127.0.0.1:9"), false, false, "127.0.0.1:0", "", ""))
        val l = n.createList(null, t("Our home", "Nuestra casa"))
        n.setListStyle(l.id, homeHue(0), 1u, null)
        File(n.dataDir(), "ui-last-list").writeText(l.id)
        // a made-up home: rooms, a garage with a shelf and boxes, things with values, warranties and one lent out
        fun place(name: String, inside: String = "") = n.setPlace(l.id, null, name, inside)
        val kitchen = place(t("Kitchen", "Cocina"))
        val living = place(t("Living room", "Living"))
        val garage = place(t("Garage", "Garaje"))
        val shelf = place(t("Shelf 2", "Estante 2"), garage)
        val camping = place(t("Box 3: camping", "Caja 3: camping"), shelf)
        place(t("Box 4: Christmas", "Caja 4: Navidad"), shelf)
        val soon = java.time.LocalDate.now().plusDays(20).toString()
        val later = java.time.LocalDate.now().plusYears(1).toString()
        fun thing(name: String, at: String, qty: Long = 1, value: Long = 0, warranty: String = "", serial: String = "", notes: String = "", tags: List<String> = emptyList()) =
            n.setThing(l.id, null, ThingDraft(name, at, qty, v(value), t("USD", "ARS"), if (warranty.isEmpty()) "" else "2025-03-14", warranty, serial, notes, tags))
        val drill = thing(t("Cordless drill", "Taladro inalámbrico"), shelf, value = 89_00, warranty = soon, serial = "GSR-120-LI 3 601", notes = t("Two batteries, charger in the same case.", "Dos baterías; el cargador va en la misma valija."), tags = listOf(t("tools", "herramientas")))
        thing(t("Tent (4 people)", "Carpa (4 personas)"), camping, value = 140_00, tags = listOf("camping"))
        thing(t("Sleeping bags", "Bolsas de dormir"), camping, qty = 3, value = 35_00, tags = listOf("camping"))
        thing(t("Camping stove", "Anafe de camping"), camping, value = 42_00, tags = listOf("camping"))
        val ladder = thing(t("Ladder", "Escalera"), garage, value = 60_00)
        n.lendThing(l.id, ladder, t("Mike next door", "Jorge, el vecino"), java.time.LocalDate.now().minusDays(6).toString())
        thing(t("TV", "Televisor"), living, value = 450_00, warranty = later, serial = "55UQ7500")
        thing(t("Coffee machine", "Cafetera"), kitchen, value = 120_00, warranty = later)
        thing(t("Stand mixer", "Batidora"), kitchen, value = 95_00)
        setContent {
            if (store) androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(2.625f)) { CosasApp(n, onPickImage = {}) }
            else CosasApp(n, onPickImage = {})
        }
        fun waitTag(tag: String) = waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        fun tap(tag: String) { waitTag(tag); onAllNodes(hasTestTag(tag))[0].performClick() }
        waitTag("thingCount")
        check(onAllNodes(hasTestTag("addThing")).fetchSemanticsNodes().isNotEmpty()) { "the Add button is there on a phone" }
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
        shot("1-home")
        tap("place-" + t("Garage", "Garaje"))
        tap("place-" + t("Shelf 2", "Estante 2"))
        waitTag("thing-" + t("Cordless drill", "Taladro inalámbrico"))
        shot("2-place")
        tap("thing-" + t("Cordless drill", "Taladro inalámbrico"))
        waitTag("moveThing")
        shot("3-thing")
        tap("editThing")
        waitTag("thingValue")
        shot("4-editor")
        tap("editorClose")
        tap("back")
        tap("crumbAll")
        tap("listMenu")
        tap("menuPlaces")
        waitTag("placesDone")
        shot("5-places")
        n.close()
        check(problems.isEmpty()) { problems.joinToString("\n") }
    }
}
