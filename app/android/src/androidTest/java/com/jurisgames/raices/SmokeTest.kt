package com.jurisgames.raices

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jurisgames.raices.core.RecipeDraft
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Headless emulator smoke test: the whole stack (Kotlin UI → UniFFI → Rust engine). */
@RunWith(AndroidJUnit4::class)
class SmokeTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun aRecipeGoesToTheShoppingList() {
        val node = (rule.activity.application as TasksApplication).node
        // Kitchens pile up across test runs: make one with its own name and open it from the engine side.
        val name = "Kitchen" + System.currentTimeMillis() % 10000
        val list = node.createList(null, name)
        node.setRecipe(list.id, null, RecipeDraft("Soup", 4, 30, "2 carrots", "Boil", emptyList(), "", ""))
        java.io.File(node.dataDir(), "ui-last-list").writeText(list.id)
        rule.activityRule.scenario.recreate()
        rule.waitUntil(10_000) { rule.onAllNodes(androidx.compose.ui.test.hasTestTag("recipe-Soup")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("recipe-Soup").performClick()
        rule.waitUntil(5_000) { rule.onAllNodes(androidx.compose.ui.test.hasTestTag("toList")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("toList").performClick()
        rule.waitUntil(5_000) { node.shopping(list.id).any { it.name.contains("carrots") } }
        // iroh's DNS resolver and network monitor can reach Android (kt-ffi src/android.rs).
        check(com.jurisgames.raices.core.androidContextReady()) { "Android context registered" }
    }
}
