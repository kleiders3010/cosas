package com.jurisgames.raices.desktop

import java.io.File
import kotlin.test.Test

/**
 * APP-RULE 282: Raices began as a copy of Olla (itself a copy of Cada, on the to-do app's core); Cada's copy kept "cada" in the invite link pattern, the feedback app id, a
 * lock name and the JNI hook (2026-11-29, found by hand before the first build). Any id, path or tag that still says
 * cada fails here. "cada" is also a Spanish word ("cada día"), so only id-like spellings count: "cada", /cada/, _cada_,
 * cada- and cada_ next to quotes, slashes, dots or underscores.
 */
class ForkLeftoversTest {
    private val root = listOf(File("."), File(".."), File("../..")).map { it.canonicalFile }.first { File(it, "crates").isDirectory && File(it, "app").isDirectory }
    private val idLike = Regex("""(?i)["'/._](cada|olla)(["'/._-])""")
    // the to-do app both came from: its autostart name and file (U-R5, Raíces review 2026-11-29)
    private val tasksLike = Regex("""Name=Tasks|juristasks\.desktop""")

    @Test
    fun noIdsOfTheAppItWasCopiedFrom() {
        val skip = setOf("target", "build", ".gradle", ".git", ".kotlin", "corpus", "docs", "store")
        val found = mutableListOf<String>()
        root.walkTopDown().onEnter { it.name !in skip }.filter { it.isFile && it.extension in setOf("kt", "kts", "rs", "xml", "toml", "json", "js", "mjs", "wxs", "pro", "properties") }
            // Strings.kt: Spanish texts may say "Cada" as a word; its keys are checked by the unused-strings check
            .filter { it.name !in setOf("verification-metadata.xml", "ForkLeftoversTest.kt", "Strings.kt", "EveryTextHasSpanishTest.kt") }
            .forEach { f -> f.readLines().forEachIndexed { i, l -> if (idLike.containsMatchIn(l) || tasksLike.containsMatchIn(l)) found += "${f.relativeTo(root)}:${i + 1}: ${l.trim().take(120)}" } }
        check(found.isEmpty()) { "ids of the app this was copied from:\n" + found.joinToString("\n") }
    }
}
