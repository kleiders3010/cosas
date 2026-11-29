package com.jurisgames.raices

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jurisgames.raices.core.RelativeDraft
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Headless emulator smoke test: the whole stack (Kotlin UI → UniFFI → Rust engine). */
@RunWith(AndroidJUnit4::class)
class SmokeTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun aPersonsPageShowsTheirChild() {
        val node = (rule.activity.application as TasksApplication).node
        // Trees pile up across test runs: make one with its own name and open it from the engine side.
        val name = "Tree" + System.currentTimeMillis() % 10000
        val list = node.createList(null, name)
        val rosa = node.setRelative(list.id, null, RelativeDraft("Rosa", "Pérez", "f", "1950", "", "", "", false, "", ""))
        val sol = node.setRelative(list.id, null, RelativeDraft("Sol", "Pérez", "", "1980", "", "", "", false, "", ""))
        node.addChild(list.id, rosa, "", sol)
        java.io.File(node.dataDir(), "ui-last-list").writeText(list.id)
        rule.activityRule.scenario.recreate()
        rule.waitUntil(10_000) { rule.onAllNodes(androidx.compose.ui.test.hasTestTag("person-Rosa Pérez")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("person-Rosa Pérez").performClick()
        rule.waitUntil(5_000) { rule.onAllNodes(androidx.compose.ui.test.hasTestTag("person-Sol Pérez")).fetchSemanticsNodes().isNotEmpty() }
        // iroh's DNS resolver and network monitor can reach Android (kt-ffi src/android.rs).
        check(com.jurisgames.raices.core.androidContextReady()) { "Android context registered" }
    }
}
