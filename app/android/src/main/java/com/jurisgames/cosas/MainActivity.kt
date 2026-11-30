package com.jurisgames.cosas

import com.jurisgames.cosas.ui.tr
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.testTag
import com.jurisgames.cosas.ui.CosasApp
import com.jurisgames.cosas.ui.boxOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val app get() = application as TasksApplication

    // APP-RULES 216: the activity keeps running through rotation and dark mode (configChanges in the manifest), so the
    // bars' colours are set again here instead of by a fresh start
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        enableEdgeToEdge()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge() // the app draws behind the status and navigation bars and pads itself
        super.onCreate(savedInstanceState)
        // An export shared by an older build is the whole tree in clear text: never left in the cache (round 5, S9).
        if (savedInstanceState == null) java.io.File(cacheDir, "exports").deleteRecursively()
        opened.value = ourLink(intent)
        QrScanner.prepare(this) // play: fetch Google's scanner module before anyone taps Scan
        com.jurisgames.cosas.ui.PhoneHooks.onRemindersChanged = { Reminders.schedule(this) }
        com.jurisgames.cosas.ui.PhoneHooks.notificationsEnabled = { getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled() }
        com.jurisgames.cosas.ui.PhoneHooks.askNotifications = { done -> askForNotifications(done) }
        Reminders.schedule(this)
        setContent {
            var node by remember { mutableStateOf(app.node) }
            val scope = rememberCoroutineScope()
            // Images on tasks: the system photo picker (no storage permission), shrunk first.
            var onPicked by remember { mutableStateOf<((ByteArray) -> Unit)?>(null) }
            val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
                val done = onPicked
                onPicked = null
                if (uri != null && done != null) scope.launch {
                    val bytes = withContext(Dispatchers.IO) { Images.compress(this@MainActivity, uri) }
                    if (bytes != null) done(bytes) else Toast.makeText(this@MainActivity, tr("Couldn't read that image"), Toast.LENGTH_LONG).show()
                }
            }
            // A photo with the camera app (U-C2): written to our cache through the FileProvider, shrunk, then deleted.
            // No CAMERA permission is declared, so the camera app needs none from us.
            var onShot by remember { mutableStateOf<((ByteArray) -> Unit)?>(null) }
            val shotFile = remember { java.io.File(cacheDir, "photos").apply { mkdirs() }.resolve("shot.jpg") }
            val shotUri = remember { androidx.core.content.FileProvider.getUriForFile(this@MainActivity, "$packageName.files", shotFile) }
            val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
                val done = onShot
                onShot = null
                if (ok && done != null) scope.launch {
                    val bytes = withContext(Dispatchers.IO) { Images.compress(this@MainActivity, shotUri).also { shotFile.delete() } }
                    if (bytes != null) done(bytes) else Toast.makeText(this@MainActivity, tr("Couldn't read that image"), Toast.LENGTH_LONG).show()
                } else shotFile.delete()
            }
            // Export: the person picks where the file goes (Downloads, Drive); never left in a cache (APP-RULE 226)
            var exporting by remember { mutableStateOf<ByteArray?>(null) }
            fun written(uri: android.net.Uri?) {
                val bytes = exporting
                exporting = null
                if (uri != null && bytes != null) scope.launch {
                    val ok = withContext(Dispatchers.IO) { runCatching { contentResolver.openOutputStream(uri, "wt")!!.use { it.write(bytes) } }.isSuccess }
                    if (!ok) runCatching { android.provider.DocumentsContract.deleteDocument(contentResolver, uri) }
                    Toast.makeText(this@MainActivity, if (ok) savedAs(uri) else tr("Couldn't save the file"), Toast.LENGTH_LONG).show()
                }
            }
            val exportJson = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { written(it) }
            // a spreadsheet file: typed as CSV so the provider keeps ".csv" (U-R6)
            val exportCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { written(it) }
            var importing by remember { mutableStateOf<((ByteArray) -> Unit)?>(null) }
            val importFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                val done = importing
                importing = null
                if (uri != null) scope.launch {
                    // a Cosas file is text; anything past 50 MB isn't one
                    val bytes = withContext(Dispatchers.IO) { runCatching { contentResolver.openInputStream(uri)!!.use { inp -> inp.readNBytesCompat(50 shl 20) } }.getOrNull() }
                    // Android closed the app while the file was being picked: the callback is gone, the home screen takes it (U-R22)
                    if (bytes != null) (done ?: { b -> com.jurisgames.cosas.ui.PendingImport.bytes = b })(bytes)
                    else Toast.makeText(this@MainActivity, tr("Couldn't read that file"), Toast.LENGTH_LONG).show()
                }
            }
            fun restore(read: () -> ByteArray, password: String?) = scope.launch {
                try {
                    val restored = withContext(Dispatchers.IO) {
                        val bytes = read()
                        // A password-locked backup: the app asks for its password first (audit T11).
                        if (password == null && com.jurisgames.cosas.core.backupNeedsPassword(bytes)) {
                            com.jurisgames.cosas.ui.PendingRestore.bytes = bytes
                            null
                        } else if (!node.isPristine()) {
                            // APP-RULE 273: this phone is already in use: the backup's people are added to its trees
                            com.jurisgames.cosas.ui.Notice.text = com.jurisgames.cosas.ui.mergedText(node.mergeBackup(bytes, password))
                            null
                        } else app.restoreFrom(bytes, password)
                    }
                    if (restored != null) {
                        node = restored
                        node.startLive()
                    }
                } catch (e: Exception) {
                    node = app.node
                    Toast.makeText(this@MainActivity, com.jurisgames.cosas.ui.userError(e, tr("Restore failed")), Toast.LENGTH_LONG).show()
                }
            }
            // U-S7: every home in one file the person keeps (Drive, Downloads), the format Restore reads.
            val saveBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
                if (uri != null) scope.launch {
                    var touched = false
                    val ok = withContext(Dispatchers.IO) {
                        runCatching {
                            val tmp = java.io.File(cacheDir, "backup-out.ktbackup")
                            try {
                                node.writeBackup(tmp.path)
                                touched = true
                                contentResolver.openOutputStream(uri)!!.use { out -> tmp.inputStream().use { it.copyTo(out) } }
                            } finally { tmp.delete() }
                        }.isSuccess
                    }
                    // never an empty file (APP-RULE 226), but a file picked to be replaced is someone's older backup: it
                    // goes only if we began writing over it, or it is empty (safety audit 2026-11-24 S4-3)
                    val empty = { runCatching { contentResolver.openAssetFileDescriptor(uri, "r")!!.use { it.length == 0L } }.getOrDefault(false) }
                    if (!ok && (touched || withContext(Dispatchers.IO) { empty() })) runCatching { android.provider.DocumentsContract.deleteDocument(contentResolver, uri) }
                    Toast.makeText(this@MainActivity, if (ok) savedAs(uri) else tr("Couldn't save the backup"), Toast.LENGTH_LONG).show()
                }
            }
            val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                if (uri != null) restore({ contentResolver.openInputStream(uri)!!.use { it.readBytes() } }, null)
            }
            CosasApp(node, onPrint = { name, html -> Print.page(this, name, html) }, onPickImage = { done ->
                onPicked = done
                pickImage.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }, onTakePhoto = { done ->
                onShot = done
                runCatching { takePicture.launch(shotUri) }.onFailure { onShot = null; Toast.makeText(this@MainActivity, tr("No camera app found"), Toast.LENGTH_LONG).show() }
            }, decodeImage = Images::decode, dynamicScheme = if (Build.VERSION.SDK_INT >= 31) { dark -> if (dark) androidx.compose.material3.dynamicDarkColorScheme(this) else androidx.compose.material3.dynamicLightColorScheme(this) } else null, onShare = { link ->
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link), tr("Share invite")))
            }, update = update.value, required = required.value, onUpdate = { link ->
                startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(link)))
            }, onScan = { QrScanner.scan(this, it) }, openedCode = opened.value, onSettings = { s ->
                app.applyBackgroundSync(s.syncInBackground)
                if (s.notifyChanges && !notifyChangesWas) askForNotificationsWhenShared(force = true)
                notifyChangesWas = s.notifyChanges
            }, onShared = { askForNotificationsWhenShared() }, backHandler = { enabled, back -> androidx.activity.compose.BackHandler(enabled, back) }, onRestore = { pick.launch(arrayOf("*/*")) }, onSaveBackup = { saveBackup.launch("Cosas-${java.time.LocalDate.now()}.ktbackup") }, onRestoreWith = { bytes, pw -> restore({ bytes }, pw) }, onExport = { name, _, bytes ->
                exporting = bytes
                if (name.endsWith(".csv")) exportCsv.launch(name) else exportJson.launch(name)
            }, onImport = { done ->
                importing = done
                importFile.launch(arrayOf("*/*")) // a JSON file comes with many types (application/json, text/plain, octet-stream...)
            })
            // APP-RULE 279: told once this phone syncs with anyone: a shared tree or one's own other device
            var blocked by remember { mutableStateOf((app.node.groups().any { !it.personal } || app.node.devices().size > 1) && BackgroundCheck.shouldExplain(this@MainActivity)) }
            if (blocked) androidx.compose.material3.AlertDialog(
                onDismissRequest = { blocked = false },
                title = { androidx.compose.material3.Text(tr("Updates only while the app is open")) },
                text = { androidx.compose.material3.Text(tr("This phone is stopping Cosas from syncing in the background, so your homes only update while the app is open. To fix it, allow background activity for Cosas in its battery settings.")) },
                confirmButton = {
                    androidx.compose.material3.TextButton(onClick = { blocked = false; BackgroundCheck.openSettings(this@MainActivity) }, modifier = androidx.compose.ui.Modifier.testTag("bgSettings")) {
                        androidx.compose.material3.Text(tr("Battery settings"))
                    }
                },
                dismissButton = { androidx.compose.material3.TextButton(onClick = { blocked = false }) { androidx.compose.material3.Text(tr("Not now")) } },
            )
        }
        // no splash hold: the tree is on this phone already, and the screen redraws when a sync lands (Hoy U-H22)
    }

    /** APP-RULE 280: a saved file is announced by the name the person will look for. */
    private fun savedAs(uri: android.net.Uri): String {
        val name = runCatching {
            contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull()
        return if (name.isNullOrBlank()) tr("Saved") else tr("Saved “{name}” where you picked", "name" to name)
    }

    /** A newer version, if the daily check found one. */
    private val update = mutableStateOf<com.jurisgames.cosas.core.UpdateItem?>(null)

    /** At most once a day, off the main thread. */
    private fun checkForUpdate() {
        val prefs = getSharedPreferences("update", MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - prefs.getLong("checked", 0) < 24 * 3600_000L) return
        val current = packageManager.getPackageInfo(packageName, 0).longVersionCode.toULong()
        lifecycleScope.launch(Dispatchers.IO) {
            // A failed check is just "nothing found this time": tried again next launch.
            val found = runCatching { app.node.checkUpdate(current, Store.UPDATE_CHANNEL) }.getOrElse { return@launch }
            prefs.edit().putLong("checked", now).apply()
            update.value = found
        }
    }

    /** The invite or device link that opened the app, if any. */
    private val opened = mutableStateOf<String?>(null)

    /** Why this build must update (from the signed operator manifest), if it must. */
    private val required = mutableStateOf<String?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        opened.value = ourLink(intent)
    }

    /** Only a VIEW of one of our own join / link / box pages is taken from an intent (any app can send one). */
    private fun ourLink(intent: Intent?): String? {
        if (intent?.action != Intent.ACTION_VIEW) return null
        val text = intent.dataString?.trim() ?: return null
        return text.takeIf { INVITE_LINK.matches(it) || boxOf(it) != null } // a box label too (U-C3)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // The clipboard is readable only with window focus (Android 10+).
        if (hasFocus) checkClipboardOnce()
    }

    /**
     * Install from an invite (DESIGN §7): the join page copies the link before sending
     * people to the store, so the first launch of this install looks for it. The clip's
     * description is checked first, which shows no "pasted" notice; the text is read only if
     * it may be a link, and taken only if it is one of ours. Otherwise, tapping the link
     * again opens the app with it.
     */
    private fun checkClipboardOnce() {
        val marker = java.io.File(noBackupFilesDir, "clipboard_checked")
        if (marker.exists()) return
        marker.writeText("")
        if (opened.value != null) return
        val cm = getSystemService(android.content.ClipboardManager::class.java) ?: return
        val d = cm.primaryClipDescription ?: return
        if (!d.hasMimeType("text/*")) return
        if (Build.VERSION.SDK_INT >= 31 && d.classificationStatus == android.content.ClipDescription.CLASSIFICATION_COMPLETE &&
            d.getConfidenceScore(android.view.textclassifier.TextClassifier.TYPE_URL) < 0.5f
        ) return
        val text = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()?.trim() ?: return
        if (INVITE_LINK.matches(text)) {
            opened.value = text
            if (Build.VERSION.SDK_INT >= 28) cm.clearPrimaryClip() // the code is a secret; don't leave it around
        }
    }

    private companion object {
        val INVITE_LINK = Regex("https://apps\\.jurisgames\\.com/cosas/(join|link)/?#[^\\s]+")
    }

    override fun onStart() {
        super.onStart()
        app.node.markSeen() // what's on screen needs no notification
        app.reportDeviceState()
        multicast.acquire() // Android drops multicast (LAN beacons) without it
        app.node.startLive() // app open: live on every layer
        checkForUpdate()
        val current = packageManager.getPackageInfo(packageName, 0).longVersionCode.toULong()
        required.value = runCatching { app.node.requiredUpdate(current, Store.UPDATE_CHANNEL) }.getOrNull()
    }

    private var notifyChangesWas = true

    /** Asked the first time it's relevant: once this device is in a shared group (§12). */
    private val notifyPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { notifyDone?.invoke(); notifyDone = null }

    /** The reminder asks (from Ciclo): the phone's own dialog the first time; once refused, the app's notification
     *  settings. [done] runs when back. */
    private var notifyDone: (() -> Unit)? = null
    private val notifySettings = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { notifyDone?.invoke(); notifyDone = null }

    private fun askForNotifications(done: () -> Unit) {
        if (getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled()) { done(); return }
        notifyDone = done
        val prefs = getSharedPreferences("notify", MODE_PRIVATE)
        if (Build.VERSION.SDK_INT >= 33 && !prefs.getBoolean("askedNotify", false)) {
            prefs.edit().putBoolean("askedNotify", true).apply()
            notifyPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            notifySettings.launch(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName))
        }
    }

    /**
     * U-S2: asked when it matters (a home was just shared or joined, or "Tell me when someone adds an entry" was turned
     * on: [force]), never at app start. Once for the automatic case (cold UX review U-T5).
     */
    private fun askForNotificationsWhenShared(force: Boolean = false) {
        if (Build.VERSION.SDK_INT < 33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        if (force) { notifyPermission.launch(Manifest.permission.POST_NOTIFICATIONS); return }
        val prefs = getSharedPreferences("notify", MODE_PRIVATE)
        if (prefs.getBoolean("askedNotifyShared", false)) return
        if (!app.node.settings().notifyChanges) return
        if (app.node.groups().any { !it.personal }) run { prefs.edit().putBoolean("askedNotifyShared", true).apply(); notifyPermission.launch(Manifest.permission.POST_NOTIFICATIONS) }
    }

    /** Held while the app is open, for the same-Wi-Fi beacons (§6). */
    private val multicast by lazy {
        getSystemService(android.net.wifi.WifiManager::class.java).createMulticastLock("cosas-lan").apply { setReferenceCounted(false) }
    }

    override fun onStop() {
        if (multicast.isHeld) multicast.release()
        app.node.stopLive()
        SyncWorker.flushNow(this) // everything is saved; send it without waiting (§8)
        super.onStop()
    }
}

/** At most [max] bytes from the stream (null when it is longer): InputStream.readNBytes needs Android 13. */
private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray? {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(64 * 1024)
    while (true) {
        val n = read(buf)
        if (n < 0) return out.toByteArray()
        if (out.size() + n > max) return null
        out.write(buf, 0, n)
    }
}
