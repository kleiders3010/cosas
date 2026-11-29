package com.jurisgames.raices.desktop

import java.io.File
import kotlin.test.Test

/**
 * U-R5 (Raíces review 2026-11-29): the tray and window icon was still Olla's cooking pot. The tray painter draws the
 * launcher icon's own paths; this fails when the two drift apart (store/make_icon.py writes the launcher icon).
 */
class TrayIconTest {
    private val root = listOf(File("."), File(".."), File("../..")).map { it.canonicalFile }.first { File(it, "crates").isDirectory && File(it, "app").isDirectory }

    @Test
    fun theTrayDrawsTheLauncherIconsTree() {
        val xml = File(root, "app/android/src/main/res/drawable/ic_launcher_foreground.xml").readText()
        val launcher = Regex("""android:pathData="([^"]+)"""").findAll(xml).map { it.groupValues[1] }.toList()
        check(launcher.isNotEmpty()) { "no paths in the launcher icon" }
        check(TrayIcon.PATHS == launcher) { "tray icon paths differ from the launcher icon:\n${TrayIcon.PATHS}\n$launcher" }
        check(File(root, "store/icon.ico").length() > 1000) { "store/icon.ico missing: run store/make_icon.py" }
    }
}
