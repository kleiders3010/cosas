package com.jurisgames.raices.desktop

import com.jurisgames.raices.ui.tr
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import com.jurisgames.raices.core.KtNode
import com.jurisgames.raices.core.NodeOptions
import com.jurisgames.raices.core.Platform
import com.jurisgames.raices.ui.RaicesApp
import java.awt.FileDialog
import java.awt.Frame
import java.io.File

/**
 * Desktop app (Windows, Linux). Data lives in the platform's app-data folder; the identity
 * next to it but outside anything backed up. Paths can be overridden for tests:
 * `-Dkt.home=DIR -Dkt.worker=PATH -Dkt.p2p=false -Dkt.relays=ws://...`.
 * A backup file given as `backup` is restored (first launch, nothing made yet).
 */
fun openNode(backup: ByteArray? = null, password: String? = null): KtNode {
    val base = System.getProperty("kt.home")?.let { File(it) } ?: run {
        val appData = System.getenv("APPDATA") ?: (System.getProperty("user.home") + "/.local/share")
        File(appData, "JurisRaices")
    }
    val identity = File(base, "identity").apply { mkdirs() }
    val data = File(base, "data").apply { mkdirs() }
    val worker = System.getProperty("kt.worker") ?: File(System.getProperty("kt.bin", "."), if (isWindows()) "kt-import-worker.exe" else "kt-import-worker").absolutePath
    val relays = System.getProperty("kt.relays")?.split(",")?.filter { it.isNotBlank() } ?: emptyList()
    val p2p = System.getProperty("kt.p2p", "true").toBoolean()
    val bind = System.getProperty("kt.bind", "")
    // Daily sealed backup (the folder choice prompt comes with the polished UI, DESIGN §11).
    val backups = System.getProperty("kt.backups") ?: File(base, "backups").absolutePath
    val name = System.getProperty("kt.deviceName") ?: System.getenv("COMPUTERNAME") ?: runCatching { java.net.InetAddress.getLocalHost().hostName }.getOrDefault("")
    val options = NodeOptions(Platform.DESKTOP, relays, p2p, p2p, bind, name, backups)
    return if (backup == null) KtNode.open(identity.absolutePath, data.absolutePath, worker, options)
    else KtNode.openRestoring(identity.absolutePath, data.absolutePath, worker, options, backup, password)
}

/** Replace a fresh node with one restored from `backup` (falls back to the old one on failure). */
fun restoreNode(old: KtNode, backup: ByteArray, password: String? = null): Result<KtNode> {
    old.stopLive()
    old.close()
    return runCatching { openNode(backup, password) }
}

private fun isWindows() = System.getProperty("os.name").lowercase().contains("win")

/** The tray icon: a plain check-mark disc (drawn, no image files). */
private object TrayIcon : Painter() {
    override val intrinsicSize = Size(64f, 64f)
    // the launcher icon's pot with steam, white on herb green
    override fun DrawScope.onDraw() {
        drawCircle(Color(0xFF3E7D4F))
        val u = size.width / 72f // the icon's 72-unit view (18..90 of the 108 canvas)
        fun p(x: Float, y: Float) = Offset((x - 18f) * u, (y - 18f) * u)
        val st = u * 5f
        drawLine(Color.White, p(29f, 48f), p(79f, 48f), strokeWidth = st, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        val body = androidx.compose.ui.graphics.Path().apply {
            moveTo(p(34f, 48f).x, p(34f, 48f).y); lineTo(p(34f, 70f).x, p(34f, 70f).y)
            quadraticTo(p(34f, 74f).x, p(34f, 74f).y, p(40f, 74f).x, p(40f, 74f).y); lineTo(p(68f, 74f).x, p(68f, 74f).y)
            quadraticTo(p(74f, 74f).x, p(74f, 74f).y, p(74f, 70f).x, p(74f, 70f).y); lineTo(p(74f, 48f).x, p(74f, 48f).y)
        }
        drawPath(body, Color.White, style = androidx.compose.ui.graphics.drawscope.Stroke(st, cap = androidx.compose.ui.graphics.StrokeCap.Round))
        drawLine(Color.White, p(34f, 55f), p(26f, 55f), strokeWidth = st, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        drawLine(Color.White, p(74f, 55f), p(82f, 55f), strokeWidth = st, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        for (x in listOf(44f, 54f, 64f)) {
            val steam = androidx.compose.ui.graphics.Path().apply {
                moveTo(p(x, 40f).x, p(x, 40f).y)
                cubicTo(p(x - 4f, 36f).x, p(x - 4f, 36f).y, p(x + 4f, 33f).x, p(x + 4f, 33f).y, p(x, 28f).x, p(x, 28f).y)
            }
            drawPath(steam, Color.White, style = androidx.compose.ui.graphics.drawscope.Stroke(st, cap = androidx.compose.ui.graphics.StrokeCap.Round))
        }
    }
}

/**
 * The desktop app lives in the tray (DESIGN §8: it stays connected and starts with the
 * computer). Closing the window keeps it syncing; Quit ends it. Started at login with
 * `--background`, it opens straight into the tray.
 */
/** This build's version code (the update manifest compares against it): the same number as the Android build
 * (app/android/build.gradle.kts versionCode), checked by VersionCodeTest. */
const val VERSION_CODE = 1uL

fun main(args: Array<String>) {
    // Packaged app: the Rust library and the import worker ship in its resources folder.
    System.getProperty("compose.application.resources.dir")?.let { res ->
        if (System.getProperty("jna.library.path") == null) System.setProperty("jna.library.path", res)
        if (System.getProperty("kt.bin") == null) System.setProperty("kt.bin", res)
    }
    val background = Autostart.BACKGROUND_ARG in args
    val first = openNode()
    Autostart.apply(enabled = first.settings().startWithComputer ?: true) // "Start with computer" (on by default)
    first.startLive()
    application {
        var node by remember { mutableStateOf(first) }
        fun restoreInto(bytes: ByteArray, password: String?) {
            // APP-RULE 273: a computer already in use keeps its kitchens and gets the backup's recipes added
            if (!node.isPristine()) {
                com.jurisgames.raices.ui.Notice.text = runCatching { node.mergeBackup(bytes, password) }
                    .fold({ com.jurisgames.raices.ui.mergedText(it) }, { com.jurisgames.raices.ui.restoreError(it, bytes) })
                return
            }
            node = restoreNode(node, bytes, password).getOrElse { e ->
                // a failed restore says why, on screen (Hoy U-H12)
                com.jurisgames.raices.ui.Notice.text = com.jurisgames.raices.ui.restoreError(e, bytes)
                openNode()
            }
            node.startLive()
        }
        var visible by remember { mutableStateOf(!background) }
        val trayState = androidx.compose.ui.window.rememberTrayState()
        // the first close says where Raices went and that it starts with the computer (U-O13, APP-RULE 277; a file marks it said)
        val closedOnce = File(node.dataDir(), "ui-closed-once")
        androidx.compose.runtime.DisposableEffect(Unit) {
            com.jurisgames.raices.ui.CookHooks.timeUp = { label ->
                trayState.sendNotification(androidx.compose.ui.window.Notification("Raices", tr("Time's up: {what}", "what" to label), androidx.compose.ui.window.Notification.Type.Info))
                java.awt.Toolkit.getDefaultToolkit().beep()
            }
            onDispose { com.jurisgames.raices.ui.CookHooks.timeUp = null }
        }
        var update by remember { mutableStateOf<com.jurisgames.raices.core.UpdateItem?>(null) }
        androidx.compose.runtime.LaunchedEffect(Unit) {
            val channel = if (System.getProperty("os.name").lowercase().contains("win")) "windows" else "linux"
            update = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { node.checkUpdate(VERSION_CODE, channel) }.getOrNull() }
        }
        // Quitting: gone from view at once; unsent changes and invites go out (10 s at most),
        // then the process ends. Never a full sync round on the UI thread.
        var quitting by remember { mutableStateOf(false) }
        fun quit() {
            if (quitting) return
            quitting = true
            visible = false
            Thread {
                node.stopLive()
                node.flush(10_000uL)
                java.awt.EventQueue.invokeLater { exitApplication() }
            }.start()
        }
        if (!quitting) Tray(
            state = trayState,
            icon = TrayIcon,
            tooltip = "Raices",
            onAction = { visible = true },
            menu = {
                Item(tr("Open Raices"), onClick = { visible = true })
                Item(tr("Sync now"), onClick = { Thread { node.syncNow() }.start() })
                Separator()
                Item(tr("Quit"), onClick = { quit() })
            },
        )
        // Closing the window: stay in the tray and keep syncing, unless background sync is off.
        Window(onCloseRequest = {
            if (node.settings().syncInBackground) {
                visible = false
                if (!closedOnce.exists()) {
                    runCatching { closedOnce.writeText("1") }
                    trayState.sendNotification(androidx.compose.ui.window.Notification("Raices",
                        tr("Raices keeps syncing from the tray and starts with the computer. Quit it from the tray icon; change this in Settings."),
                        androidx.compose.ui.window.Notification.Type.Info))
                }
            } else quit()
        }, visible = visible, title = "Raices", icon = TrayIcon) {
            val required = remember(node) {
                val channel = if (System.getProperty("os.name").lowercase().contains("win")) "windows" else "linux"
                runCatching { node.requiredUpdate(VERSION_CODE, channel) }.getOrNull()
            }
            RaicesApp(node, required = required, decodeImage = Images::decode, onPickImage = { done ->
                val dialog = FileDialog(null as Frame?, tr("Add an image"), FileDialog.LOAD).apply {
                    setFilenameFilter { _, name -> name.lowercase().substringAfterLast('.') in setOf("jpg", "jpeg", "png", "gif", "bmp", "webp") }
                    isVisible = true
                }
                dialog.file?.let { Images.compress(File(dialog.directory, it)) }?.let(done)
            }, update = update, onUpdate = { link ->
                runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI(link)) }
            }, onSettings = { Autostart.apply(it.startWithComputer ?: true) }, onShare = { link ->
                // Desktop: onto the clipboard, ready to paste into any chat, and it says so (U-O13)
                java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(link), null)
                com.jurisgames.raices.ui.Notice.text = tr("Copied. Paste it in WhatsApp, an email or any chat.")
            }, onRestore = {
                val dialog = FileDialog(null as Frame?, tr("Restore from a backup file"), FileDialog.LOAD).apply { isVisible = true }
                val file = dialog.file?.let { File(dialog.directory, it) }
                if (file != null) {
                    val bytes = file.readBytes()
                    // A password-locked backup: the app asks for its password first (audit T11).
                    if (com.jurisgames.raices.core.backupNeedsPassword(bytes)) com.jurisgames.raices.ui.PendingRestore.bytes = bytes
                    else restoreInto(bytes, null)
                }
            }, onSaveBackup = {
                // U-S7: every kitchen in one file, the format Restore reads (locked with the backup password if one is set).
                val dialog = FileDialog(null as Frame?, tr("Save a backup file"), FileDialog.SAVE).apply { file = "Raices-${java.time.LocalDate.now()}.ktbackup"; isVisible = true }
                // and says how it went (S4-4: a failed save said nothing)
                dialog.file?.let { File(dialog.directory, it) }?.let { f ->
                    val ok = runCatching { node.writeBackup(f.path) }.isSuccess
                    com.jurisgames.raices.ui.Notice.text = if (ok) tr("Saved “{name}” in {dir}", "name" to f.name, "dir" to (f.parent ?: "")) else tr("Couldn't save the backup")
                }
            }, onRestoreWith = { bytes, pw -> restoreInto(bytes, pw) }, onExport = { name, _, bytes ->
                // the recipes as one JSON file, where the person picks; says how it went (APP-RULE 280)
                val dialog = FileDialog(null as Frame?, tr("Export"), FileDialog.SAVE).apply { file = name; isVisible = true }
                dialog.file?.let { File(dialog.directory, it) }?.let { f ->
                    val ok = runCatching { f.writeBytes(bytes) }.isSuccess
                    if (!ok) runCatching { f.delete() }
                    com.jurisgames.raices.ui.Notice.text = if (ok) tr("Saved “{name}” in {dir}", "name" to f.name, "dir" to (f.parent ?: "")) else tr("Couldn't save the file")
                }
            }, onImport = { done ->
                val dialog = FileDialog(null as Frame?, tr("Import recipes (an Raices JSON file)"), FileDialog.LOAD).apply {
                    setFilenameFilter { _, n -> n.lowercase().endsWith(".json") }
                    isVisible = true
                }
                dialog.file?.let { File(dialog.directory, it) }?.let { f ->
                    // a recipes export is text; anything past 50 MB isn't one
                    if (f.length() > 50L shl 20) com.jurisgames.raices.ui.Notice.text = tr("That isn't an Raices recipes file.")
                    else runCatching { f.readBytes() }.onSuccess(done).onFailure { com.jurisgames.raices.ui.Notice.text = tr("Couldn't read that file") }
                }
            })
        }
    }
}
