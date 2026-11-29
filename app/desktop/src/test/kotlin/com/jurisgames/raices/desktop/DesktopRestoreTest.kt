package com.jurisgames.raices.desktop

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import com.jurisgames.raices.core.KtNode
import com.jurisgames.raices.ui.RaicesApp
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** A lost computer: a fresh install restores the backup file from the first-launch screen. */
class DesktopRestoreTest {
    @get:Rule
    val rule = createComposeRule()

    private fun openIn(home: File, backup: ByteArray? = null): KtNode {
        System.setProperty("kt.home", home.path)
        System.setProperty("kt.relays", "ws://127.0.0.1:9") // no network
        System.setProperty("kt.p2p", "false")
        return openNode(backup)
    }

    @Test
    fun restoreFromAFile() {
        val old = openIn(Files.createTempDirectory("kt-old").toFile())
        old.setDisplayName("Alex")
        val diary = old.createList(null, "Diary")
        old.setRelative(diary.id, null, com.jurisgames.raices.core.RelativeDraft("private note", "", "", "", "", "", "", false, "", ""))
        val file = File(Files.createTempDirectory("kt-bk").toFile(), "tasks.ktbackup")
        old.writeBackup(file.path)
        old.close()

        // First launch on the new computer: the restore option is offered.
        val fresh = openIn(Files.createTempDirectory("kt-new").toFile())
        val node = mutableStateOf(fresh)
        rule.setContent { RaicesApp(node.value, onRestore = { node.value = restoreNode(node.value, file.readBytes()).getOrThrow() }) }
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("restore")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("restore").performClick()
        rule.waitUntil(20_000) { rule.onAllNodes(hasTestTag("list-Diary")).fetchSemanticsNodes().isNotEmpty() }
        check(rule.onAllNodes(hasTestTag("restoredInfo")).fetchSemanticsNodes().isNotEmpty())
        // APP-RULE 273: Restore stays offered once there are trees (on a device in use it adds the people)
        check(rule.onAllNodes(hasTestTag("restore")).fetchSemanticsNodes().isNotEmpty()) { "restore stays in the menu" }
        val n = node.value
        check(n.displayName() == "Alex")
        check(n.relatives(n.lists().first { it.name == "Diary" }.id).single().given == "private note")
        // The tree export through the bridge names its app (what Import and restoreError look for).
        check(n.treeExportJson(n.lists().first { it.name == "Diary" }.id).contains("\"raices\"")) // pinned: the export's app id
    }

    @Test
    fun aLockedBackupAsksForItsPassword() {
        val old = openIn(Files.createTempDirectory("kt-old").toFile())
        val diary = old.createList(null, "Diary")
        old.setRelative(diary.id, null, com.jurisgames.raices.core.RelativeDraft("private note", "", "", "", "", "", "", false, "", ""))
        old.setBackupPassword("correct horse")
        val file = File(Files.createTempDirectory("kt-bk").toFile(), "tasks.ktbackup")
        old.writeBackup(file.path)
        old.close()
        check(com.jurisgames.raices.core.backupNeedsPassword(file.readBytes()))

        val fresh = openIn(Files.createTempDirectory("kt-new").toFile())
        val node = mutableStateOf(fresh)
        rule.setContent {
            RaicesApp(node.value, onRestore = { com.jurisgames.raices.ui.PendingRestore.bytes = file.readBytes() }, onRestoreWith = { b, pw ->
                node.value = restoreNode(node.value, b, pw).getOrThrow()
            })
        }
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("restore")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("restore").performClick()
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("restorePw")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("restorePw").performTextInput("wrong horse")
        rule.onNodeWithTag("restorePwOk").performClick()
        rule.waitUntil(20_000) { rule.onAllNodes(hasTestTag("restorePwWrong")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("restorePw").performTextClearance()
        rule.onNodeWithTag("restorePw").performTextInput("correct horse")
        rule.onNodeWithTag("restorePwOk").performClick()
        rule.waitUntil(30_000) { rule.onAllNodes(hasTestTag("list-Diary")).fetchSemanticsNodes().isNotEmpty() }
        val n = node.value
        check(n.relatives(n.lists().first { it.name == "Diary" }.id).single().given == "private note") // pinned: a restore brings back what was backed up
        check(n.hasBackupPassword()) { "the new computer keeps the password for its own backups" }
    }
}
