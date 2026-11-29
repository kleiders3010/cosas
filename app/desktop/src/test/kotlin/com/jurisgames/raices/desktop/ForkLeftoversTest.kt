package com.jurisgames.raices.desktop

import java.io.File
import kotlin.test.Test

/**
 * APP-RULE 282: Raices began as a copy of Cada; the copy kept "cada" in the invite link pattern, the feedback app id, a
 * lock name and the JNI hook (2026-11-29, found by hand before the first build). Any id, path or tag that still says
 * cada fails here. "cada" is also a Spanish word ("cada día"), so only id-like spellings count: "cada", /cada/, _cada_,
 * cada- and cada_ next to quotes, slashes, dots or underscores.
 */
class ForkLeftoversTest {
    private val root = listOf(File("."), File(".."), File("../..")).map { it.canonicalFile }.first { File(it, "crates").isDirectory && File(it, "app").isDirectory }
    private val idLike = Regex("""(?i)["'/._]cada(["'/._-])""")

    @Test
    fun noIdsOfTheAppItWasCopiedFrom() {
        val skip = setOf("target", "build", ".gradle", ".git", ".kotlin", "corpus", "docs", "store")
        val found = mutableListOf<String>()
        root.walkTopDown().onEnter { it.name !in skip }.filter { it.isFile && it.extension in setOf("kt", "kts", "rs", "xml", "toml", "json", "js", "mjs", "wxs", "pro", "properties") }
            // Strings.kt: Spanish texts may say "Cada" as a word; its keys are checked by the unused-strings check
            .filter { it.name !in setOf("verification-metadata.xml", "ForkLeftoversTest.kt", "Strings.kt") }
            .forEach { f -> f.readLines().forEachIndexed { i, l -> if (idLike.containsMatchIn(l)) found += "${f.relativeTo(root)}:${i + 1}: ${l.trim().take(120)}" } }
        check(found.isEmpty()) { "ids of the app this was copied from:\n" + found.joinToString("\n") }
    }
}
