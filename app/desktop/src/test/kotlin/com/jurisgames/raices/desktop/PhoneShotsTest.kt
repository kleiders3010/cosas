package com.jurisgames.raices.desktop

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.jurisgames.raices.core.KtNode
import com.jurisgames.raices.core.NodeOptions
import com.jurisgames.raices.core.Platform
import com.jurisgames.raices.core.RecipeDraft
import com.jurisgames.raices.ui.RaicesApp
import com.jurisgames.raices.ui.homeHue
import com.jurisgames.raices.ui.today
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Phone-sized pictures of a lived-in kitchen for a review or the store (-Pshots=<folder>); skipped otherwise.
 * Also checks the phone layout keeps the "Add a recipe" bar on screen.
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
        val l = n.createList(null, t("Our kitchen", "Nuestra cocina"))
        n.setListStyle(l.id, homeHue(0), 1u, null)
        File(n.dataDir(), "ui-last-list").writeText(l.id)
        fun r(name: String, serves: Long, mins: Long, ing: String, steps: String, tags: List<String>) =
            n.setRecipe(l.id, null, RecipeDraft(name, serves, mins, ing, steps, tags, "", ""))
        val lentils = r(t("Lentil soup", "Guiso de lentejas"), 4, 50,
            t("1 1/2 cups lentils\n2 carrots\n1 onion\n2 cloves garlic\n1 can tomatoes\n1 tsp cumin\nSalt and pepper", "1 1/2 tazas de lentejas\n2 zanahorias\n1 cebolla\n2 dientes de ajo\n1 lata de tomates\n1 cdta de comino\nSal y pimienta"),
            t("Rinse the lentils.\nChop the onion, carrots and garlic and soften them in a little oil.\nAdd the lentils, tomatoes, cumin and 1 litre of water.\nSimmer for 40 minutes, then season.", "Lavar las lentejas.\nPicar la cebolla, las zanahorias y el ajo y rehogarlos con un poco de aceite.\nAgregar las lentejas, los tomates, el comino y 1 litro de agua.\nCocinar 40 minutos a fuego bajo y salpimentar."),
            listOf(t("dinner", "cena"), t("vegetarian", "vegetariano")))
        val pancakes = r(t("Pancakes", "Panqueques"), 2, 20, t("1 cup flour\n1 egg\n1 cup milk\n1 tbsp sugar", "1 taza de harina\n1 huevo\n1 taza de leche\n1 cda de azúcar"),
            t("Whisk everything.\nCook on a hot pan, 1 minute a side.", "Batir todo.\nCocinar en una sartén caliente, 1 minuto de cada lado."), listOf(t("breakfast", "desayuno")))
        r(t("Tomato pasta", "Fideos con tomate"), 4, 25, t("400 g pasta\n1 can tomatoes\n2 cloves garlic\nBasil", "400 g de fideos\n1 lata de tomates\n2 dientes de ajo\nAlbahaca"),
            t("Boil the pasta.\nWarm the garlic and tomatoes.\nMix and add basil.", "Hervir los fideos.\nCalentar el ajo y los tomates.\nMezclar y sumar albahaca."), listOf(t("dinner", "cena"), t("quick", "rápido")))
        r(t("Chicken curry", "Pollo al curry"), 4, 45, t("500 g chicken\n1 onion\n2 tbsp curry paste\n1 can coconut milk\nRice", "500 g de pollo\n1 cebolla\n2 cdas de pasta de curry\n1 lata de leche de coco\nArroz"),
            t("Brown the chicken.\nAdd the onion and paste.\nPour in the coconut milk and simmer 20 minutes.", "Dorar el pollo.\nSumar la cebolla y la pasta.\nAgregar la leche de coco y cocinar 20 minutos."), listOf(t("dinner", "cena")))
        r(t("Banana bread", "Budín de banana"), 8, 70, t("3 ripe bananas\n2 cups flour\n2 eggs\n1/2 cup sugar\n1/3 cup oil", "3 bananas maduras\n2 tazas de harina\n2 huevos\n1/2 taza de azúcar\n1/3 taza de aceite"),
            t("Mash the bananas.\nMix everything.\nBake 1 hour at 180 °C.", "Pisar las bananas.\nMezclar todo.\nHornear 1 hora a 180 °C."), listOf(t("baking", "horno")))
        n.addMeal(l.id, today(), "dinner", lentils, "", 4)
        n.addMeal(l.id, com.jurisgames.raices.core.addDays(today(), 1L), "breakfast", pancakes, "", 2)
        n.addMeal(l.id, com.jurisgames.raices.core.addDays(today(), 1L), "lunch", "", t("Leftovers", "Lo que sobró"), 0)
        n.addMeal(l.id, com.jurisgames.raices.core.addDays(today(), 2L), "dinner", "", t("Pizza night", "Noche de pizza"), 0)
        n.addRecipeToList(l.id, lentils, 4)
        n.addToList(l.id, listOf(t("Bread", "Pan"), t("Coffee", "Café")))
        n.shopping(l.id).take(2).forEach { n.tickItem(l.id, it.id, true) }
        setContent {
            if (store) androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(2.625f)) { RaicesApp(n) }
            else RaicesApp(n)
        }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("recipes"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        check(onAllNodes(hasTestTag("addRecipe")).fetchSemanticsNodes().isNotEmpty()) { "the Add bar is there on a phone" }
        fun shot(name: String) {
            // APP-RULE 225: a store picture is fit-checked too, so a broken label never goes public
            if (fit || store) problems += buttonsFit(w, name, OPEN_LISTS[name] ?: 0)
            if (fit) return
            val o = out ?: return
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
        shot("1-recipes")
        onAllNodes(hasTestTag("recipe-" + t("Lentil soup", "Guiso de lentejas")))[0].performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("servesRow"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        shot("2-recipe")
        onAllNodes(hasTestTag("recipeBack"))[0].performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("tab-week"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasTestTag("tab-week"))[0].performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("week"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        shot("3-week")
        onAllNodes(hasTestTag("tab-shop"))[0].performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("shop"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        shot("4-shopping")
        n.close()
        check(problems.isEmpty()) { problems.joinToString("\n") }
    }

    // sideways-scrolling rows each screen may have (open-ended lists only, APP-RULES 196)
    // U-O19: the recipe tags are one sideways-scrolling row
    private val OPEN_LISTS = mapOf("1-recipes" to 1)
}
