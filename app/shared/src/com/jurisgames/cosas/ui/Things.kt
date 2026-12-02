package com.jurisgames.cosas.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jurisgames.cosas.core.FilePeek
import com.jurisgames.cosas.core.HomeImported
import com.jurisgames.cosas.core.KtNode
import com.jurisgames.cosas.core.ListItem
import androidx.compose.ui.semantics.contentDescription
import com.jurisgames.cosas.core.PlaceItem
import com.jurisgames.cosas.core.ThingDraft
import com.jurisgames.cosas.core.ThingItem
import com.jurisgames.cosas.core.accentColor
import com.jurisgames.cosas.core.cleanDay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter

// ---- days and money --------------------------------------------------------------------------

fun today(): String = LocalDate.now().toString()

private fun date(d: String): LocalDate? = runCatching { LocalDate.parse(d) }.getOrNull()

/** "Nov 15" (this year) or "Nov 15, 2025". */
fun shortDate(d: String): String {
    val x = date(d) ?: return d
    val p = if (x.year == LocalDate.now().year) (if (Lang.spanish) "d MMM" else "MMM d") else (if (Lang.spanish) "d MMM yyyy" else "MMM d, yyyy")
    return shortName(DateTimeFormatter.ofPattern(p, Lang.locale).format(x))
}

/** An exact day is picked on a calendar. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PickDateDialog(initial: String, onPicked: (String) -> Unit, onClose: () -> Unit) {
    val start = date(initial) ?: LocalDate.now()
    val utc = java.time.ZoneOffset.UTC
    val ds = rememberDatePickerState(initialSelectedDateMillis = start.atStartOfDay().toInstant(utc).toEpochMilli(), yearRange = 1900..LocalDate.now().year + 30)
    DatePickerDialog(
        onDismissRequest = onClose,
        confirmButton = {
            TextButton(onClick = {
                ds.selectedDateMillis?.let { onPicked(java.time.Instant.ofEpochMilli(it).atZone(utc).toLocalDate().toString()) }
                onClose()
            }, modifier = Modifier.testTag("datePickOk")) { Text(tr("OK")) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(tr("Cancel")) } },
    ) { DatePicker(ds, modifier = Modifier.testTag("datePicker")) }
}

/** The currency of this device's country, for things with none ("EUR", "ARS"...). */
fun homeCurrency(): String = runCatching { java.util.Currency.getInstance(java.util.Locale.getDefault()).currencyCode }.getOrNull() ?: "USD"

/**
 * A typed amount in cents: "12", "12.5", "12,50", "1.234,56", "1,234.56". "" = 0 (not said); null = not an amount.
 * With both marks the last one is the decimal one; with one, it is decimal when 1 or 2 digits follow it.
 */
fun parseMoney(s: String): Long? {
    val t = s.trim().replace(" ", "").replace(" ", "")
    if (t.isEmpty()) return 0
    if (!t.all { it.isDigit() || it == '.' || it == ',' } || t.none { it.isDigit() }) return null
    val last = maxOf(t.lastIndexOf('.'), t.lastIndexOf(','))
    val both = t.contains('.') && t.contains(',')
    val decimal = last >= 0 && (both || t.length - last - 1 in 1..2) && t.count { it == t[last] } == 1
    if (both && t.count { it == t[last] } > 1) return null
    val grouping = if (decimal) t.substring(0, last) else t
    val groups = grouping.split('.', ',')
    if (groups.size > 1 && (groups[0].isEmpty() || groups[0].length > 3 || groups.drop(1).any { it.length != 3 })) return null
    val whole = (if (decimal) t.substring(0, last) else t).filter(Char::isDigit).ifEmpty { "0" }
    val frac = if (decimal) t.substring(last + 1).filter(Char::isDigit).padEnd(2, '0').take(2) else "00"
    if (whole.length > 12 || whole.toLong() > 100_000_000_000) return null // the core keeps up to 100 billion (U-C8)
    return whole.toLong() * 100 + frac.toLong()
}

/** "$12.50", "12,50 €" in the device's way of writing money. */
fun moneyText(cents: Long, cur: String): String = runCatching {
    val f = java.text.NumberFormat.getCurrencyInstance(java.util.Locale.getDefault())
    f.currency = java.util.Currency.getInstance(cur.ifEmpty { homeCurrency() })
    f.format(cents / 100.0)
}.getOrElse { "${cur.ifEmpty { homeCurrency() }} ${cents / 100}.${(cents % 100).toString().padStart(2, '0')}" }

/** An amount as the editor shows it ("12.50"; "" for none). */
fun moneyField(cents: Long): String = if (cents <= 0) "" else "${cents / 100}" + if (cents % 100 == 0L) "" else "." + (cents % 100).toString().padStart(2, '0')

/** The core's words about a change, in the app's words with what to do next. */
fun homeError(e: Throwable): String = when ((e as? com.jurisgames.cosas.core.KtException.Failed)?.msg) {
    "name" -> tr("Write a name.")
    "loop" -> tr("A place can't go inside itself or inside a place that is in it.")
    "too deep" -> tr("That's too many places inside places (12 at most).")
    "place" -> tr("That place was deleted. Pick another one.")
    "too many things" -> tr("This home is full. Start another home for the rest.")
    "too many places" -> tr("This home has too many places. Put some things in the same place.")
    "not a Cosas file" -> tr("That isn't a Cosas file. Export one from Cosas (⋮ › Export) and try again.")
    else -> tr("Couldn't save. Try again.")
}

// ---- the home screen -------------------------------------------------------------------------

/** Keyboard requests from the window (Esc, Ctrl+F/S/N) to whichever part of the home takes them (U-O13). */
object HomeKeys {
    var key by mutableStateOf<String?>(null)
}

/** Android's Back for full screens inside the home (set by the caller through Env.backHandler). */
val LocalBack = androidx.compose.runtime.staticCompositionLocalOf<(@Composable (Boolean, () -> Unit) -> Unit)?> { null }

/** The link a printed box label holds: scanning it in Cosas opens what is inside. The id is after the #, which
 * browsers never send to a server; a phone camera opens the page cosas/box/, which says to scan it in the app. */
const val BOX_LINK = "https://apps.jurisgames.com/cosas/box/#"

/** The place id in a scanned box label, or null when it isn't one. */
fun boxOf(scanned: String): String? = scanned.trim().removePrefix(BOX_LINK).takeIf { scanned.trim().startsWith(BOX_LINK) && it.length == 16 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } }

/** A box to open, from a link or a scan (U-C3): [list] = switch to that home first, [place] = the box. */
object BoxOpen {
    var list by mutableStateOf<String?>(null)
    var place by mutableStateOf<String?>(null)
}

/** The home that has this place (a box label from any of the person's homes). */
fun findBox(node: KtNode, placeId: String): ListItem? =
    runCatching { node.lists() }.getOrDefault(emptyList()).firstOrNull { l -> runCatching { node.places(l.id) }.getOrDefault(emptyList()).any { it.id == placeId } }

/** U-C1: what Save writes when the thing may have changed elsewhere while the editor was open: a field the person
 * left as it was when the editor opened ([start]) takes the thing's value [now], so nobody's change is put back. */
fun mergeEdit(start: ThingDraft, mine: ThingDraft, now: ThingDraft): ThingDraft = ThingDraft(
    if (mine.name == start.name.trim()) now.name else mine.name,
    if (mine.place == start.place) now.place else mine.place,
    if (mine.qty == start.qty.coerceAtLeast(1)) now.qty else mine.qty,
    if (mine.value == start.value) now.value else mine.value,
    if (mine.cur == start.cur || (start.cur.isEmpty() && mine.cur == homeCurrency())) now.cur else mine.cur,
    if (mine.bought == start.bought) now.bought else mine.bought,
    if (mine.warranty == start.warranty) now.warranty else mine.warranty,
    if (mine.serial == start.serial.trim()) now.serial else mine.serial,
    if (mine.notes == start.notes.trim()) now.notes else mine.notes,
    if (mine.tags == start.tags) now.tags else mine.tags,
)

/** value x how many, never past the largest number (a value can be 100 billion and there can be a million). */
fun times(value: Long, qty: Long): Long = runCatching { Math.multiplyExact(value, qty) }.getOrDefault(Long.MAX_VALUE)

/** Spanish Excel (and Excel wherever the decimal mark is a comma) reads ";" CSV as columns (U-C4). */
fun csvSemicolon(): Boolean = Lang.spanish || java.text.DecimalFormatSymbols.getInstance().decimalSeparator == ','

/** Accent- and case-blind text, the core's fold for local filters. */
fun foldLocal(t: String): String = java.text.Normalizer.normalize(t, java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}"), "").lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")

internal fun blankThing(place: String = "") = ThingDraft("", place, 1, 0, "", "", "", "", "", emptyList())
private fun ThingItem.toDraft() = ThingDraft(name, place, qty, value, cur, bought, warranty, serial, notes, tags)

/** Under a thing's name: "Lent to Ana · Garage › Box 3 · ×2"; inside [within] (a place's path) only what is below it. */
fun thingLine(t: ThingItem, showPlace: Boolean = true, within: String = "", on: LocalDate = LocalDate.now()): String = listOfNotNull(
    // first: a one-line row cuts the end (U-C18); with how long it has been out (U-C16)
    t.lent.takeIf { it.isNotEmpty() }?.let { tr("Lent to {name}", "name" to it) + (lentFor(t.lentOn, on)?.let { " · $it" } ?: "") },
    (if (within.isNotEmpty() && t.path.startsWith("$within › ")) t.path.removePrefix("$within › ") else t.path).takeIf { showPlace && it.isNotEmpty() },
    if (t.qty > 1) "×${t.qty}" else null,
).joinToString(" · ")

/** A thing being written: its id (null = new). */
data class ThingEdit(val id: String?, val draft: ThingDraft, /** the thing as it was when the editor opened (U-C1) */ val start: ThingDraft? = null)

/**
 * A home: title bar, the things (searchable, by place), a thing's page and the editor. Back goes one step back.
 * [chips] goes under the title bar (phones: the other homes).
 */
@Composable
fun HomePane(
    env: Env,
    list: ListItem,
    onMenu: (() -> Unit)?,
    listMenu: ListActions,
    snackbar: SnackbarHostState,
    /** Ctrl+N on desktop: a new thing. */
    keyAdd: androidx.compose.runtime.MutableState<String?>? = null,
    chips: (@Composable () -> Unit)? = null,
) {
    // what has a photo, once per change; rows load only those (U-R24)
    val ids = remember(env.node, env.version, list.id) { runCatching { env.node.thingsWithPhoto(list.id).toSet() }.getOrDefault(emptySet()) }
    val photos = remember(ids, env.version, list.id) { Photos(ids, env.version) { id -> runCatching { env.node.thingPhoto(list.id, id) }.getOrNull() } }
    CompositionLocalProvider(LocalPhotos provides photos) { HomePaneInner(env, list, onMenu, listMenu, snackbar, keyAdd, chips) }
}

@Composable
private fun HomePaneInner(
    env: Env,
    list: ListItem,
    onMenu: (() -> Unit)?,
    listMenu: ListActions,
    snackbar: SnackbarHostState,
    keyAdd: androidx.compose.runtime.MutableState<String?>?,
    chips: (@Composable () -> Unit)?,
) {
    val node = env.node
    val scope = rememberCoroutineScope()
    val look = LocalLook.current
    val accent = argb(accentColor(look.themeId, list.hue, list.vivid, look.dark))
    val groups = remember(node, env.version) { node.groups() }
    val shared = groups.find { it.id == list.groupId }?.personal == false
    val members = remember(node, env.version, list.id) { if (shared) runCatching { node.people(list.id) }.getOrDefault(emptyList()) else emptyList() }
    var open by rememberSaveable(list.id) { mutableStateOf<String?>(null) } // the thing on screen
    var place by rememberSaveable(list.id) { mutableStateOf("") } // the place looked in ("" = everywhere)
    val left = remember(list.id) { ThingDrafts.load(node.dataDir(), list.id) }
    var editing by remember(list.id) { mutableStateOf(left) }
    var restored by remember(list.id) { mutableStateOf(left != null) }
    var menuOpen by remember { mutableStateOf(false) }
    var reminders by remember { mutableStateOf(false) }
    var placesOpen by remember { mutableStateOf(false) }
    var sameAs by remember { mutableStateOf<Triple<ThingEdit, ThingDraft, ThingItem>?>(null) }
    var sameAgain by remember { mutableStateOf(false) }
    var pendingPhoto by remember { mutableStateOf<ByteArray?>(null) } // a new thing's photo, saved with it (U-C2)
    var editRound by remember { mutableStateOf(0) }
    var importing by remember { mutableStateOf<ByteArray?>(null) }
    var deletedOpen by remember { mutableStateOf(false) }
    var printOpen by remember { mutableStateOf(false) }
    // a file picked after Android closed the app comes back through PendingImport (U-R22)
    PendingImport.bytes?.let { b -> LaunchedEffect(b) { PendingImport.bytes = null; importing = b } }
    keyAdd?.value?.let { k -> LaunchedEffect(k) { editing = ThingEdit(null, blankThing(place)); keyAdd.value = null } }
    BoxOpen.place?.let { b ->
        LaunchedEffect(b, list.id) {
            if (BoxOpen.list == null && runCatching { node.places(list.id) }.getOrDefault(emptyList()).any { it.id == b }) { place = b; open = null; BoxOpen.place = null }
        }
    }
    HomeKeys.key?.let { k ->
        LaunchedEffect(k) {
            if (editing != null) return@LaunchedEffect
            when (k) {
                "back" -> { HomeKeys.key = null; if (open != null) open = null else if (place.isNotEmpty()) place = "" }
                "find" -> open = null // the list focuses its search
                "save" -> HomeKeys.key = null
            }
        }
    }
    env.backHandler?.invoke(open != null || editing != null) { if (editing != null) editing = null else open = null }

    fun undoable(message: String, undo: () -> Unit) {
        snackbar.currentSnackbarData?.dismiss() // the newest change is the one Undo takes back
        scope.launch {
            if (snackbar.showSnackbar(message, actionLabel = tr("Undo"), duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) {
                runCatching(undo).onFailure { System.err.println("undo failed: ${it.message}") }
                env.changed()
            }
        }
    }
    fun say(message: String) { scope.launch { snackbar.showSnackbar(message) } }
    fun scanBox(scan: (onResult: (String) -> Unit) -> Unit) = scan { text ->
        val b = boxOf(text)
        when {
            b == null -> say(tr("That isn't a box label."))
            runCatching { node.places(list.id) }.getOrDefault(emptyList()).any { it.id == b } -> { place = b; open = null }
            else -> findBox(node, b)?.let { other -> BoxOpen.list = other.id; BoxOpen.place = b } ?: say(tr("That box isn't in any of your homes."))
        }
    }
    val others = members.filter { !it.isMe }.joinToString { personLabel(it, members) }

    fun saved(e: ThingEdit, d: ThingDraft, again: Boolean = false) {
        // U-C1: what changed on another device while the editor was open stays
        val write = e.start?.let { s -> e.id?.let { id -> runCatching { node.thing(list.id, id) }.getOrNull()?.let { mergeEdit(s, d, it.toDraft()) } } } ?: d
        runCatching { node.setThing(list.id, e.id, write) }
            .onSuccess { newId ->
                ThingDrafts.clear(node.dataDir(), list.id); restored = false
                if (e.id == null) pendingPhoto?.let { b -> runCatching { node.setThingPhoto(list.id, newId, b) } }
                pendingPhoto = null
                // U-C2: a new thing stays in the list (the next one is one tap away); "Save and add another" keeps the place
                editing = if (again) ThingEdit(null, blankThing(d.place)) else null
                if (again) editRound++
                if (e.id == null) undoable(tr("Added {name}", "name" to d.name.trim())) { node.deleteThing(list.id, newId, false) }
                env.changed()
            }
            .onFailure { say(homeError(it)) }
    }

    editing?.let { e ->
        val places = remember(node, env.version, list.id) { runCatching { node.places(list.id) }.getOrDefault(emptyList()) }
        CompositionLocalProvider(LocalBack provides env.backHandler) { androidx.compose.runtime.key(editRound) {
            ThingEditor(e.draft, isNew = e.id == null, restored = restored, places = places,
                photo = pendingPhoto, onPhoto = { pendingPhoto = it }, pick = env.onPickImage, take = env.onTakePhoto,
                onChange = { ThingDrafts.save(node.dataDir(), list.id, e.copy(draft = it)) },
                onCancel = { ThingDrafts.clear(node.dataDir(), list.id); editing = null; restored = false; pendingPhoto = null },
                onNewPlace = { name, inside -> runCatching { node.setPlace(list.id, null, name, inside) }.onFailure { say(homeError(it)) }.getOrNull().also { env.changed() } }) { draft, again ->
                // the same thing twice (two people adding the drill): asked first, never refused (rule 297)
                val same = runCatching { node.sameNameThing(list.id, draft.name, e.id.orEmpty()) }.getOrNull()
                if (e.id == null && same != null) { sameAs = Triple(e, draft, same); sameAgain = again } else saved(e, draft, again)
            }
        } }
        sameAs?.let { (e2, draft, same) ->
            SameThingDialog(draft.name, same, onClose = { sameAs = null }, onNew = { sameAs = null; saved(e2, draft, sameAgain) }, onOpen = {
                sameAs = null
                ThingDrafts.clear(node.dataDir(), list.id); editing = null; restored = false
                open = same.id
            })
        }
        return
    }

    open?.let { id ->
        val t = remember(node, env.version, list.id, id) { runCatching { node.thing(list.id, id) }.getOrNull() }
        if (t == null) {
            LaunchedEffect(id) { open = null } // deleted here or on another device
            return
        }
        ThingView(env, list, t, accent, onBack = { open = null }, onEdit = { editing = ThingEdit(t.id, t.toDraft(), t.toDraft()) },
            onPlace = { p -> open = null; place = p },
            say = ::say, undoable = ::undoable, sharedWith = if (shared) others else "",
            onDelete = {
                open = null
                runCatching { node.deleteThing(list.id, id, false) }
                env.changed()
                undoable(tr("Deleted {name}", "name" to t.name)) { node.deleteThing(list.id, id, true) }
            })
        return
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onMenu != null) IconButton(onClick = onMenu, modifier = Modifier.testTag("menu")) { Icon(Ic.Menu, tr("Menu")) } else Spacer(Modifier.width(16.dp))
            Text(list.name, style = MaterialTheme.typography.headlineSmall, color = accent, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).testTag("title"))
            Row(horizontalArrangement = Arrangement.spacedBy((-6).dp)) { for (p in members.filter { !it.isMe }.take(4)) Avatar(p) }
            // U-C3: the scanner one tap away, where the person stands in front of a box
            env.onScan?.let { scan -> IconButton(onClick = { scanBox(scan) }, modifier = Modifier.testTag("scanBox")) { Icon(Ic.QrScan, tr("Scan a box label")) } }
            IconButton(onClick = listMenu.share, modifier = Modifier.testTag("share")) { Icon(Ic.PersonAdd, if (shared) tr("Invite") else tr("Share")) }
            Box {
                IconButton(onClick = { menuOpen = true }, modifier = Modifier.testTag("listMenu")) { Icon(Ic.More, tr("More")) }
                DropdownMenu(menuOpen, { menuOpen = false }) {
                    @Composable
                    fun item(label: String, tag: String, act: () -> Unit) {
                        DropdownMenuItem(text = { Text(label) }, onClick = { menuOpen = false; act() }, modifier = Modifier.testTag(tag))
                    }
                    item(if (shared) tr("Invite someone") else tr("Share with the household…"), "menuShare", listMenu.share)
                    item(tr("Places (rooms, shelves, boxes)"), "menuPlaces") { placesOpen = true }
                    env.onScan?.let { scan ->
                        item(tr("Scan a box label"), "menuScanBox") { scanBox(scan) }
                    }
                    if (env.onPrint != null) item(tr("Print lists and box labels"), "menuPrint") { printOpen = true }
                    if (PhoneHooks.askNotifications != null) item(tr("Warranty reminders"), "menuReminders") { reminders = true }
                    item(tr("Rename"), "menuRename", listMenu.rename)
                    item(tr("Color and icon"), "styleOpen", listMenu.style)
                    if (env.onExport != null) {
                        item(tr("Export for a spreadsheet (CSV, not encrypted)"), "exportCsv") {
                            runCatching { env.onExport?.invoke(exportName(list) + ".csv", "text/csv", ("\uFEFF" + node.homeExportCsv(list.id, csvHead(), homeCurrency(), csvSemicolon())).toByteArray(Charsets.UTF_8)) }
                                .onFailure { say(tr("Couldn't export. Try again.")) }
                        }
                        item(tr("Export as a Cosas file (JSON, no photos, not encrypted)"), "exportJson") {
                            runCatching { env.onExport?.invoke(exportName(list) + ".json", "application/json", node.homeExportJson(list.id).toByteArray(Charsets.UTF_8)) }
                                .onFailure { say(tr("Couldn't export. Try again.")) }
                        }
                    }
                    env.onImport?.let { im -> item(tr("Import a Cosas file or spreadsheet (CSV)"), "importFile") { im { bytes -> importing = bytes } } }
                    item(tr("Recently deleted"), "menuDeleted") { deletedOpen = true }
                    if (shared && members.size > 1) item(tr("Undo someone's changes…"), "menuUndo", listMenu.undo)
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text(tr("Delete home"), color = MaterialTheme.colorScheme.error) },
                        leadingIcon = { Icon(Ic.Delete, null, tint = MaterialTheme.colorScheme.error) },
                        onClick = { menuOpen = false; listMenu.delete() }, modifier = Modifier.testTag("deleteList"),
                    )
                }
            }
        }
        val pad = Modifier.padding(start = if (onMenu != null) 52.dp else 16.dp, end = 16.dp)
        if (shared && members.size <= 1) {
            Row(pad.testTag("waitingJoin"), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Invite made. Waiting for someone to join."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f, fill = false))
                TextButton(onClick = listMenu.share) { Text(tr("Show invite")) }
                TextButton(onClick = listMenu.stopShare, modifier = Modifier.testTag("stopShare")) { Text(tr("Stop sharing")) }
            }
        }
        if (shared && members.size > 1) {
            Text(
                tr("Shared with ") + others,
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = pad.testTag("sharedWith"),
            )
            val sync by produceState<com.jurisgames.cosas.core.GroupSync?>(null, node, list.groupId, env.version) {
                while (true) {
                    value = runCatching { node.groupSync(list.groupId) }.getOrNull()
                    kotlinx.coroutines.delay(15_000)
                }
            }
            sync?.let { s -> syncLine(s, node.firstRoundDone())?.let { (text, warn) ->
                Text(text, style = MaterialTheme.typography.bodySmall, color = if (warn) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = pad.semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite }.testTag("syncLine"))
            } }
        }
        chips?.let { Spacer(Modifier.size(4.dp)); it() }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            ThingList(env, list, accent, place, onPlace = { place = it }, onOpen = { open = it }, onAdd = { editing = ThingEdit(null, blankThing(place)) },
                onImport = env.onImport?.let { im -> { im { bytes -> importing = bytes } } }, onPlaces = { placesOpen = true })
        }
    }
    if (reminders) RemindersDialog(env, onClose = { reminders = false })
    if (placesOpen) PlacesDialog(env, list, onClose = { placesOpen = false }, onOpen = { placesOpen = false; place = it }, say = ::say, undoable = ::undoable)
    if (printOpen) PrintDialog(env, list, place, onClose = { printOpen = false })
    importing?.let { b ->
        ImportDialog(env, list, b, sharedWith = if (shared) others else "", onClose = { importing = null }, onNewTree = listMenu.openTree) { message, undo ->
            importing = null
            env.changed()
            if (undo != null) undoable(message, undo) else say(message)
        }
    }
    if (deletedOpen) DeletedDialog(env, list, onClose = { deletedOpen = false }) { name -> say(tr("{name} is back", "name" to name)) }
}

/** A warranty a reminder is for today: it ends in 30 days, in 7 days, or today. */
/** "Lent out": what has been away longest first (the one to ask back), undated ones last (U-C16). */
fun lentOldestFirst(all: List<ThingItem>): List<ThingItem> =
    all.filter { it.lent.isNotEmpty() }.sortedWith(compareBy({ it.lentOn.isEmpty() }, { it.lentOn }))

/** How long something has been lent: "since today", "3 days", "2 weeks", "4 months"; null = no date. */
fun lentFor(lentOn: String, on: LocalDate): String? {
    val d = date(lentOn) ?: return null
    val days = java.time.temporal.ChronoUnit.DAYS.between(d, on)
    return when {
        days <= 0 -> tr("since today")
        days == 1L -> tr("1 day")
        days < 14 -> tr("{n} days", "n" to days)
        days < 61 -> tr("{n} weeks", "n" to days / 7)
        days < 730 -> tr("{n} months", "n" to days / 30)
        else -> tr("{n} years", "n" to days / 365)
    }
}

fun warrantyDue(warranty: String, on: LocalDate, posted: Int? = null): Boolean {
    val m = warrantyMark(warranty, on) ?: return false
    return posted == null || m < posted
}

/**
 * Which reminder a warranty is at on `on`: 30 (a month or less left), 7 (a week or less), 0 (the last day); null =
 * more than 30 days left, ended, or no date. The daily reminder posts a mark once (remembered per thing), so a
 * morning the phone was off is caught up the next day, and one added with 5 days left still gets its week reminder
 * (U-C24, 2026-11-30; it used to ring only on exactly day 30, 7 and 0).
 */
fun warrantyMark(warranty: String, on: LocalDate): Int? {
    val w = date(warranty) ?: return null
    val d = java.time.temporal.ChronoUnit.DAYS.between(on, w)
    return when {
        d < 0 -> null
        d == 0L -> 0
        d <= 7 -> 7
        d <= 30 -> 30
        else -> null
    }
}

/** The day's reminder: "Warranty ends soon: Drill (Dec 10), Fridge (Dec 29)"; null = none. */
fun warrantyNote(due: List<Pair<String, String>>): String? {
    val v = due.distinct().sortedBy { it.second }
    if (v.isEmpty()) return null
    val names = v.map { (n, d) -> "$n (${shortDate(d)})" }
    val list = if (names.size <= 4) names.joinToString(", ") else names.take(3).joinToString(", ") + " " + tr("and {n} more", "n" to names.size - 3)
    return if (v.size == 1) tr("A warranty ends soon: {names}", "names" to list) else tr("Warranties end soon: {names}", "names" to list)
}

/** An export's file name: the app, the home and the day ("Cosas Our home 2026-11-29", APP-RULE 220). */
private fun exportName(list: ListItem) = com.jurisgames.cosas.core.exportFileStem("Cosas " + list.name + " " + today())

/** The CSV's column names, in the user's language. */
fun csvHead(): List<String> = listOf(tr("Name"), tr("Place"), tr("How many"), tr("Value each"), tr("Currency"), tr("Bought"), tr("Warranty until"), tr("Serial number"), tr("Tags"), tr("Lent to"), tr("Notes"))

// ---- the list --------------------------------------------------------------------------------

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun ThingList(env: Env, list: ListItem, accent: Color, place: String, onPlace: (String) -> Unit, onOpen: (String) -> Unit, onAdd: () -> Unit, onImport: (() -> Unit)?, onPlaces: () -> Unit) {
    val node = env.node
    var query by rememberSaveable(list.id) { mutableStateOf("") }
    var only by rememberSaveable(list.id) { mutableStateOf("") } // "" | "lent" | "warranty"
    // read off the main thread: every sync change re-reads the home, and a big one takes a while (U-R21)
    val places by produceState<List<PlaceItem>>(emptyList(), node, env.version, list.id) {
        value = withContext(Dispatchers.Default) { runCatching { node.places(list.id) }.getOrDefault(emptyList()) }
    }
    val found by produceState<List<ThingItem>?>(null, node, env.version, list.id, query, place) {
        value = withContext(Dispatchers.Default) { runCatching { node.searchThings(list.id, query, place) }.getOrDefault(emptyList()) }
    }
    val soon by produceState(emptyList<ThingItem>(), node, env.version, list.id) {
        value = withContext(Dispatchers.Default) { runCatching { node.warrantySoon(list.id, today(), LocalDate.now().plusDays(30).toString()) }.getOrDefault(emptyList()) }
    }
    val focus = remember { FocusRequester() }
    HomeKeys.key?.let { k -> if (k == "find") LaunchedEffect(k) { HomeKeys.key = null; runCatching { focus.requestFocus() } } }
    // Back clears a search or a place first, instead of closing the app with it on (U-R22, rule 146)
    env.backHandler?.invoke(query.isNotEmpty() || only.isNotEmpty() || place.isNotEmpty()) {
        when { query.isNotEmpty() -> query = ""; only.isNotEmpty() -> only = ""; else -> onPlace(places.find { it.id == place }?.inside.orEmpty()) }
    }
    val all = found ?: return // the first read, a moment
    val here = places.find { it.id == place }
    if (all.isEmpty() && query.isBlank() && place.isEmpty() && places.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(tr("Add the things you want to find again, or that are worth something."), style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("emptyHome"))
            Text(tr("Say where each one is: a room, a shelf, a box. Then anyone in the home can find it, see who borrowed it, and know when its warranty ends."),
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = onAdd, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("addFirst")) { Text(tr("Add the first thing")) }
            OutlinedButton(onClick = onPlaces, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("placesFirst")) { Text(tr("Set up rooms and boxes")) }
            onImport?.let { im -> TextButton(onClick = im, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("importFirst")) { Text(tr("Import a Cosas file or spreadsheet (CSV)")) } }
        }
        return
    }
    val shown = when (only) {
        "lent" -> lentOldestFirst(all)
        "warranty" -> soon.filter { s -> all.any { it.id == s.id } }
        else -> all
    }
    Column(Modifier.fillMaxSize()) {
        // the reminder offer, once a thing has a warranty that hasn't ended
        if (all.any { it.warranty >= today() }) ReminderOffer(env)
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(query, { query = it }, singleLine = true, placeholder = { Text(if (here != null) tr("Find in {place}", "place" to here.name) else tr("Find a thing, tag or place")) },
                leadingIcon = { Icon(Ic.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Ic.Close, tr("Clear")) } },
                modifier = Modifier.weight(1f).focusRequester(focus).testTag("search"))
        }
        // where we are: Everywhere › House › Garage, each step tappable
        if (here != null) FlowRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp).testTag("crumbs"), verticalArrangement = Arrangement.Center) {
            TextButton(onClick = { onPlace("") }, modifier = Modifier.testTag("crumbAll")) { Text(tr("Everywhere")) }
            val chain = generateSequence(here) { p -> places.find { it.id == p.inside } }.toList().reversed()
            for (p in chain) {
                Text("›", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.CenterVertically))
                TextButton(onClick = { onPlace(p.id) }, modifier = Modifier.testTag("crumb-" + p.name)) { Text(p.name, fontWeight = if (p.id == place) FontWeight.SemiBold else null) }
            }
        }
        FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (only == "lent" || all.any { it.lent.isNotEmpty() }) FilterChip(only == "lent", { only = if (only == "lent") "" else "lent" }, label = { Text(tr("Lent out")) }, modifier = Modifier.testTag("chipLent"))
            if (only == "warranty" || soon.isNotEmpty()) FilterChip(only == "warranty", { only = if (only == "warranty") "" else "warranty" }, label = { Text(tr("Warranty ends soon ({n})", "n" to soon.size)) }, modifier = Modifier.testTag("chipWarranty"))
        }
        val inner = places.filter { it.inside == place }
        val words = foldLocal(query).split(' ').filter { it.isNotEmpty() }
        val placesFound = if (words.isEmpty()) emptyList() else places.filter { p -> words.all { foldLocal(p.name).contains(it) } && (here == null || p.path.startsWith(here.path + " › ")) }
        val count = when {
            shown.isEmpty() && query.isNotBlank() && placesFound.isEmpty() -> tr("Nothing matches \"{q}\"", "q" to query.trim())
            shown.isEmpty() && query.isNotBlank() -> tr("{n} things", "n" to 0)
            shown.isEmpty() -> tr("Nothing here yet")
            shown.size == 1 -> tr("1 thing")
            else -> tr("{n} things", "n" to shown.size)
        }
        Text(count, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp).semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite }.testTag("thingCount"))
        if (here != null && query.isNotBlank()) TextButton(onClick = { onPlace("") }, modifier = Modifier.padding(horizontal = 8.dp).heightIn(min = 48.dp).testTag("searchEverywhere")) {
            Text(tr("Search all of {home}", "home" to list.name))
        }
        if (all.isEmpty() && query.isBlank() && place.isEmpty() && only.isEmpty()) Text(tr("Now add things: open a place, or tap Add a thing."),
            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp).testTag("addHint"))
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            // the places inside this one come first, like folders
            if (query.isBlank() && only.isEmpty()) items(inner, key = { "p:" + it.id }) { p ->
                val n = all.count { t -> t.place == p.id || places.any { it.id == t.place && it.path.startsWith(p.path + " › ") } }
                PlaceRow(p, n) { onPlace(p.id) }
            }
            if (query.isNotBlank()) items(placesFound, key = { "f:" + it.id }) { p -> PlaceRow(p, -1, sub = p.path) { query = ""; onPlace(p.id) } }
            items(shown, key = { it.id }) { t -> ThingRow(t, showPlace = t.place != place, within = here?.path.orEmpty()) { onOpen(t.id) } }
            item { Spacer(Modifier.size(80.dp)) }
        }
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.End) {
            FilledTonalButton(onClick = onAdd, modifier = Modifier.heightIn(min = 48.dp).testTag("addThing")) {
                Icon(Ic.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(if (here != null) tr("Add to {place}", "place" to here.name) else tr("Add a thing"))
            }
        }
    }
}

/** A place in the list, like a folder: name and how many things are in it (places inside it included). */
@Composable
fun PlaceRow(p: PlaceItem, n: Int, sub: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 20.dp, vertical = 8.dp).testTag("place-" + p.name),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
            Icon(Ic.Box, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(p.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(sub ?: when (n) { 0 -> tr("Empty"); 1 -> tr("1 thing"); else -> tr("{n} things", "n" to n) }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Ic.Right, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** One thing in a list: photo, name, where it is, how many, who has it. */
@Composable
fun ThingRow(t: ThingItem, showPlace: Boolean = true, within: String = "", onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 20.dp, vertical = 8.dp).testTag("thing-" + t.name),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ThingPhoto(t, 40.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(t.name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val sub = thingLine(t, showPlace, within)
            if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = if (t.lent.isNotEmpty()) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Ic.Right, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Section(title: String, tag: String) {
    Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp).semantics { heading() }.testTag(tag))
}

@Composable
private fun BackBar(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack, modifier = Modifier.testTag("back")) { Icon(Ic.Back, tr("Back")) }
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).semantics { heading() }.testTag("pageTitle"))
        actions()
    }
}

// ---- a thing's page --------------------------------------------------------------------------

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun ThingView(
    env: Env, list: ListItem, t: ThingItem, accent: Color,
    onBack: () -> Unit, onEdit: () -> Unit, onPlace: (String) -> Unit,
    say: (String) -> Unit, undoable: (String, () -> Unit) -> Unit,
    /** The others the home is shared with ("" = not shared): a delete says they lose it too (U-R8). */
    sharedWith: String,
    onDelete: () -> Unit,
) {
    val node = env.node
    var more by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf(false) }
    var lending by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        BackBar(t.name, onBack) {
            IconButton(onClick = onEdit, modifier = Modifier.testTag("editThing")) { Icon(Ic.Edit, tr("Edit")) }
            Box {
                IconButton(onClick = { more = true }, modifier = Modifier.testTag("thingMenu")) { Icon(Ic.More, tr("More")) }
                DropdownMenu(more, { more = false }) {
                    DropdownMenuItem(text = { Text(tr("Delete {name}", "name" to t.name), color = MaterialTheme.colorScheme.error) },
                        leadingIcon = { Icon(Ic.Delete, null, tint = MaterialTheme.colorScheme.error) },
                        onClick = { more = false; asking = true }, modifier = Modifier.testTag("deleteThing"))
                }
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            PhotoHeader(env, list, t, say, undoable)
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Where") + ": ", style = MaterialTheme.typography.bodyMedium)
                    if (t.place.isEmpty() || t.path.isEmpty()) Text(tr("not said"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else TextButton(onClick = { onPlace(t.place) }, modifier = Modifier.testTag("thingPlace")) { Text(t.path) }
                }
                if (t.qty > 1) Text(tr("How many") + ": " + t.qty, modifier = Modifier.testTag("fact"))
                if (t.value > 0) Text(tr("Value") + ": " + moneyText(t.value, t.cur) + if (t.qty > 1) " " + tr("each ({total} in all)", "total" to moneyText(times(t.value, t.qty), t.cur)) else "", modifier = Modifier.testTag("fact"))
                if (t.bought.isNotEmpty()) Text(tr("Bought") + ": " + shortDate(t.bought), modifier = Modifier.testTag("fact"))
                if (t.warranty.isNotEmpty()) {
                    val ended = t.warranty < today()
                    Text((if (ended) tr("Warranty ended") else tr("Warranty until")) + ": " + shortDate(t.warranty),
                        color = if (!ended && t.warranty <= LocalDate.now().plusDays(30).toString()) MaterialTheme.colorScheme.error else androidx.compose.ui.graphics.Color.Unspecified, modifier = Modifier.testTag("fact"))
                }
                if (t.serial.isNotEmpty()) Text(tr("Serial number") + ": " + t.serial, modifier = Modifier.testTag("fact"))
                if (t.tags.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (g in t.tags) Text(g, style = MaterialTheme.typography.labelMedium, modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 8.dp, vertical = 4.dp))
                }
                if (t.notes.isNotBlank()) Text(t.notes, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp).testTag("notes"))
            }
            Section(tr("Who has it"), "secLent")
            if (t.lent.isEmpty()) Text(tr("At home"), modifier = Modifier.padding(horizontal = 20.dp))
            else Text(tr("Lent to {name}", "name" to t.lent) + (if (t.lentOn.isNotEmpty()) " " + tr("on {date}", "date" to shortDate(t.lentOn)) else ""),
                color = MaterialTheme.colorScheme.tertiary, modifier = Modifier.padding(horizontal = 20.dp).testTag("lentLine"))
            FlowRow(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { moving = true }, modifier = Modifier.heightIn(min = 48.dp).testTag("moveThing")) { Text(tr("Move")) }
                if (t.lent.isEmpty()) OutlinedButton(onClick = { lending = true }, modifier = Modifier.heightIn(min = 48.dp).testTag("lendThing")) { Text(tr("Lend")) }
                else OutlinedButton(onClick = {
                    val (who, day) = t.lent to t.lentOn
                    runCatching { node.lendThing(list.id, t.id, "", "") }.onSuccess {
                        env.changed()
                        undoable(tr("{name} is back home", "name" to t.name)) { node.lendThing(list.id, t.id, who, day) }
                    }.onFailure { say(homeError(it)) }
                }, modifier = Modifier.heightIn(min = 48.dp).testTag("returnedThing")) { Text(tr("It's back")) }
            }
            Spacer(Modifier.size(32.dp))
        }
    }
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text(if (sharedWith.isNotEmpty()) tr("Delete {name} for everyone?", "name" to t.name) else tr("Delete {name}?", "name" to t.name)) },
        text = {
            Text(if (sharedWith.isNotEmpty()) tr("{others} lose it too. You can put it back from ⋮ › Recently deleted.", "others" to sharedWith)
            else tr("You can put it back from ⋮ › Recently deleted."))
        },
        confirmButton = { TextButton(onClick = { asking = false; onDelete() }, modifier = Modifier.testTag("confirmDelete")) { Text(tr("Delete"), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { asking = false }) { Text(tr("Cancel")) } },
    )
    if (moving) {
        val places = remember(node, env.version, list.id) { runCatching { node.places(list.id) }.getOrDefault(emptyList()) }
        PlaceChooser(places, title = tr("Move {name} to…", "name" to t.name), current = t.place, onClose = { moving = false }) { to ->
            moving = false
            val was = t.place
            runCatching { node.moveThing(list.id, t.id, to) }.onSuccess {
                env.changed()
                val where = places.find { it.id == to }?.path ?: tr("no place")
                undoable(tr("Moved to {place}", "place" to where)) { node.moveThing(list.id, t.id, was) }
            }.onFailure { say(homeError(it)) }
        }
    }
    if (lending) LendDialog(t.name, onClose = { lending = false }) { who, day ->
        lending = false
        runCatching { node.lendThing(list.id, t.id, who, day) }.onSuccess {
            env.changed()
            undoable(tr("Lent to {name}", "name" to who)) { node.lendThing(list.id, t.id, "", "") }
        }.onFailure { say(homeError(it)) }
    }
}

/** Who borrows it and since when (today unless changed). */
@Composable
private fun LendDialog(name: String, onClose: () -> Unit, onLend: (String, String) -> Unit) {
    var who by rememberSaveable { mutableStateOf("") }
    var day by rememberSaveable { mutableStateOf(today()) }
    var picking by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (who.isBlank()) onClose() },
        title = { Text(tr("Lend {name}", "name" to name)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(who, { who = it }, singleLine = true, label = { Text(tr("To whom")) },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words), modifier = Modifier.fillMaxWidth().testTag("lendTo"))
                TextButton(onClick = { picking = true }, modifier = Modifier.heightIn(min = 48.dp).testTag("lendDay")) { Text(tr("On {date}", "date" to shortDate(day))) }
            }
        },
        confirmButton = { TextButton(onClick = { if (who.isNotBlank()) onLend(who.trim(), day) }, enabled = who.isNotBlank(), modifier = Modifier.testTag("lendOk")) { Text(tr("Lend")) } },
        dismissButton = { TextButton(onClick = onClose) { Text(tr("Cancel")) } },
    )
    if (picking) PickDateDialog(day, onPicked = { day = it }, onClose = { picking = false })
}

/** The same name already in the home (two people adding the drill): open that one, or save another (rule 297). */
@Composable
private fun SameThingDialog(name: String, same: ThingItem, onClose: () -> Unit, onNew: () -> Unit, onOpen: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(tr("Already in the home?")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(tr("There is already “{name}” here.", "name" to name.trim()))
                thingLine(same).takeIf { it.isNotEmpty() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                TextButton(onClick = onOpen, modifier = Modifier.heightIn(min = 48.dp).testTag("sameOpen")) { Text(tr("Open that one")) }
            }
        },
        confirmButton = { TextButton(onClick = onNew, modifier = Modifier.testTag("sameNew")) { Text(tr("Save another one")) } },
        dismissButton = { TextButton(onClick = onClose) { Text(tr("Back to editing")) } },
    )
}

// ---- places ----------------------------------------------------------------------------------

/** Above this many places the chooser and the Places dialog get a search field (U-C23). */
const val PLACE_SEARCH_FROM = 15

/** The places whose name or path has every typed word (accents and case ignored); all of them when nothing is typed. */
fun placeMatches(places: List<PlaceItem>, q: String): List<PlaceItem> {
    val words = foldLocal(q).split(' ').filter { it.isNotEmpty() }
    if (words.isEmpty()) return places
    return places.filter { p -> val hay = foldLocal(p.path.ifEmpty { p.name }); words.all { it in hay } }
}

/** Indent per level, stopping at 4 levels so a deep box keeps room for its name on a small phone (U-C23). */
fun placeIndent(depth: Int): Int = depth.coerceIn(0, 4) * 16

/** What a row shows under a place's name: where it is, when the indent no longer says it (deep or a search hit). */
fun placeWhere(p: PlaceItem, searching: Boolean): String? =
    p.path.substringBeforeLast(" › ", "").takeIf { it.isNotEmpty() && (searching || p.depth.toInt() > 4) }

@Composable
private fun PlaceSearch(q: String, onQ: (String) -> Unit) {
    OutlinedTextField(q, onQ, singleLine = true, placeholder = { Text(tr("Find a place")) }, leadingIcon = { Icon(Ic.Search, null) },
        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp).testTag("placeSearch"))
}

@Composable
private fun PlaceName(p: PlaceItem, searching: Boolean, bold: Boolean = false) {
    Column(Modifier.fillMaxWidth()) {
        Text(p.name, fontWeight = if (bold) FontWeight.SemiBold else null)
        placeWhere(p, searching)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
    }
}

/** Pick a place: every place indented under the one it is in, and "No place". */
@Composable
fun PlaceChooser(places: List<PlaceItem>, title: String, current: String, onClose: () -> Unit, onPick: (String) -> Unit) {
    var q by rememberSaveable { mutableStateOf("") }
    val shown = placeMatches(places, q)
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = {
            Column {
            if (places.size > PLACE_SEARCH_FROM) PlaceSearch(q) { q = it }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                if (q.isBlank()) item {
                    TextButton(onClick = { onPick("") }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("pickNoPlace")) {
                        Text(tr("No place"), Modifier.fillMaxWidth(), fontWeight = if (current.isEmpty()) FontWeight.SemiBold else null)
                    }
                }
                items(shown, key = { it.id }) { p ->
                    TextButton(onClick = { onPick(p.id) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = (if (q.isBlank()) placeIndent(p.depth.toInt()) else 0).dp).testTag("pick-" + p.name)) {
                        PlaceName(p, q.isNotBlank(), bold = p.id == current)
                    }
                }
                if (places.isNotEmpty() && shown.isEmpty()) item { Text(tr("No place is called that."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                if (places.isEmpty()) item { Text(tr("No places yet. Add rooms and boxes in ⋮ › Places."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onClose) { Text(tr("Cancel")) } },
    )
}

/** Rooms, shelves and boxes: add, rename, put inside another, delete (what was in it moves up, with Undo). */
@Composable
private fun PlacesDialog(env: Env, list: ListItem, onClose: () -> Unit, onOpen: (String) -> Unit, say: (String) -> Unit, undoable: (String, () -> Unit) -> Unit) {
    val node = env.node
    val places = remember(node, env.version, list.id) { runCatching { node.places(list.id) }.getOrDefault(emptyList()) }
    var editing by remember { mutableStateOf<PlaceItem?>(null) }
    var adding by remember { mutableStateOf<String?>(null) } // the place a new one goes inside
    var q by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(tr("Places")) },
        text = {
            Column {
                Text(tr("Rooms, shelves and boxes. A place can be inside another: House › Garage › Box 3."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (places.size > PLACE_SEARCH_FROM) PlaceSearch(q) { q = it }
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
                    items(placeMatches(places, q), key = { it.id }) { p ->
                        Row(Modifier.fillMaxWidth().padding(start = (if (q.isBlank()) placeIndent(p.depth.toInt()) else 0).dp), verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { onOpen(p.id) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("openPlace-" + p.name)) { PlaceName(p, q.isNotBlank()) }
                            IconButton(onClick = { adding = p.id }, modifier = Modifier.testTag("addInside-" + p.name)) { Icon(Ic.Add, tr("Add a place inside {name}", "name" to p.name)) }
                            IconButton(onClick = { editing = p }, modifier = Modifier.testTag("editPlace-" + p.name)) { Icon(Ic.Edit, tr("Edit {name}", "name" to p.name)) }
                        }
                    }
                }
                TextButton(onClick = { adding = "" }, modifier = Modifier.heightIn(min = 48.dp).testTag("addPlace")) { Icon(Ic.Add, null); Spacer(Modifier.width(6.dp)); Text(tr("Add a room or place")) }
            }
        },
        confirmButton = { TextButton(onClick = onClose, modifier = Modifier.testTag("placesDone")) { Text(tr("Done")) } },
    )
    adding?.let { inside ->
        PlaceEditDialog(places, null, inside, onClose = { adding = null }, onDelete = null) { name, into ->
            runCatching { node.setPlace(list.id, null, name, into) }.onSuccess { adding = null; env.changed() }.onFailure { say(homeError(it)) }
        }
    }
    editing?.let { p ->
        PlaceEditDialog(places, p, p.inside, onClose = { editing = null }, onDelete = {
            editing = null
            runCatching { node.deletePlace(list.id, p.id) }.onSuccess { moved ->
                env.changed()
                undoable(tr("Deleted {name}; what was in it is now in {place}", "name" to p.name, "place" to (places.find { it.id == p.inside }?.name ?: tr("no place")))) { node.undoDeletePlace(list.id, p.id, moved) }
            }.onFailure { say(homeError(it)) }
        }) { name, into ->
            runCatching { node.setPlace(list.id, p.id, name, into) }.onSuccess { editing = null; env.changed() }.onFailure { say(homeError(it)) }
        }
    }
}

@Composable
private fun PlaceEditDialog(places: List<PlaceItem>, start: PlaceItem?, inside: String, onClose: () -> Unit, onDelete: (() -> Unit)?, onSave: (String, String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(start?.name.orEmpty()) }
    var into by rememberSaveable { mutableStateOf(inside) }
    var choosing by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    // a place can't go inside itself or inside one of its own boxes
    val allowed = if (start == null) places else places.filter { it.id != start.id && !it.path.startsWith(start.path + " › ") }
    AlertDialog(
        onDismissRequest = { if (name == start?.name.orEmpty()) onClose() },
        title = { Text(if (start == null) tr("New place") else tr("Edit {name}", "name" to start.name)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(tr("Name (Kitchen, Shelf 2, Box 3)")) },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), modifier = Modifier.fillMaxWidth().testTag("placeName"))
                TextButton(onClick = { choosing = true }, modifier = Modifier.heightIn(min = 48.dp).testTag("placeInside")) {
                    Text(tr("Inside: {place}", "place" to (places.find { it.id == into }?.path ?: tr("nothing (a room)"))))
                }
                onDelete?.let { TextButton(onClick = { asking = true }, modifier = Modifier.heightIn(min = 48.dp).testTag("deletePlace")) { Text(tr("Delete this place"), color = MaterialTheme.colorScheme.error) } }
            }
        },
        confirmButton = { TextButton(onClick = { if (name.isNotBlank()) onSave(name.trim(), into) }, enabled = name.isNotBlank(), modifier = Modifier.testTag("placeSave")) { Text(tr("Save")) } },
        dismissButton = { TextButton(onClick = onClose) { Text(tr("Cancel")) } },
    )
    if (choosing) PlaceChooser(allowed, tr("Put it inside…"), into, onClose = { choosing = false }) { into = it; choosing = false }
    if (asking && onDelete != null) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text(tr("Delete {name}?", "name" to start?.name.orEmpty())) },
        text = { Text(tr("Nothing is lost: what is in it moves to the place it is in.")) },
        confirmButton = { TextButton(onClick = { asking = false; onDelete() }, modifier = Modifier.testTag("confirmDeletePlace")) { Text(tr("Delete"), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { asking = false }) { Text(tr("Cancel")) } },
    )
}

// ---- the editor ------------------------------------------------------------------------------

@Composable
private fun ThingEditor(
    start: ThingDraft, isNew: Boolean, restored: Boolean, places: List<PlaceItem>,
    onChange: (ThingDraft) -> Unit, onCancel: () -> Unit,
    /** Make a place right here (name, inside): its id, or null when it failed. */
    onNewPlace: (String, String) -> String?,
    /** A new thing's photo, held until Save (U-C2). */
    photo: ByteArray? = null,
    onPhoto: (ByteArray?) -> Unit = {},
    pick: ((onPicked: (ByteArray) -> Unit) -> Unit)? = null,
    take: ((onPicked: (ByteArray) -> Unit) -> Unit)? = null,
    /** The draft, and true for "Save and add another". */
    onSave: (ThingDraft, Boolean) -> Unit,
) {
    var name by remember { mutableStateOf(start.name) }
    var place by remember { mutableStateOf(start.place) }
    var qty by remember { mutableStateOf(start.qty.coerceAtLeast(1).toString()) }
    var value by remember { mutableStateOf(moneyField(start.value)) }
    var cur by remember { mutableStateOf(start.cur.ifEmpty { homeCurrency() }) }
    var bought by remember { mutableStateOf(start.bought) }
    var warranty by remember { mutableStateOf(start.warranty) }
    var serial by remember { mutableStateOf(start.serial) }
    var tags by remember { mutableStateOf(start.tags.joinToString(", ")) }
    var notes by remember { mutableStateOf(start.notes) }
    var noName by remember { mutableStateOf(false) }
    var badValue by remember { mutableStateOf(false) }
    var asked by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    var newPlace by remember { mutableStateOf(false) }
    var pickBought by remember { mutableStateOf(false) }
    var pickWarranty by remember { mutableStateOf(false) }
    fun now() = ThingDraft(name.trim(), place, qty.toLongOrNull()?.coerceIn(1, 1_000_000) ?: 1, parseMoney(value) ?: 0, cur.trim().uppercase(), bought, warranty, serial.trim(),
        notes.trim(), tags.split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() })
    // a draft brought back after the app closed counts as changed: closing it asks, never drops it silently
    val changed = restored || now() != start.copy(name = start.name.trim(), qty = start.qty.coerceAtLeast(1), cur = start.cur.ifEmpty { homeCurrency() })
    fun save(again: Boolean = false) {
        noName = name.isBlank()
        badValue = parseMoney(value) == null
        if (!noName && !badValue) onSave(now(), again)
    }
    LaunchedEffect(name, place, qty, value, cur, bought, warranty, serial, tags, notes) { onChange(now()) }
    val leave = { if (changed) asked = true else onCancel() }
    LocalBack.current?.invoke(true) { leave() }
    HomeKeys.key?.let { k -> LaunchedEffect(k) { HomeKeys.key = null; if (k == "save") save() else if (k == "back") leave() } }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = leave, modifier = Modifier.testTag("editorClose")) { Icon(Ic.Close, tr("Close")) }
            Text(if (isNew) tr("New thing") else tr("Edit"), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).semantics { heading() })
            Button(onClick = { save() }, modifier = Modifier.heightIn(min = 48.dp).testTag("saveThing")) { Text(tr("Save")) }
        }
        if (restored) Text(tr("This is what you were writing when the app closed."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 20.dp).testTag("restoredDraft"))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(name, { name = it; noName = false }, singleLine = true, label = { Text(tr("What is it")) }, isError = noName,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), modifier = Modifier.fillMaxWidth().testTag("thingName"))
            if (noName) Text(tr("Write a name."), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            if (isNew && (pick != null || take != null)) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (photo != null) {
                    Text(tr("Photo added"), color = MaterialTheme.colorScheme.primary, modifier = Modifier.align(Alignment.CenterVertically).testTag("editorPhotoAdded"))
                    TextButton(onClick = { onPhoto(null) }, modifier = Modifier.heightIn(min = 48.dp).testTag("editorPhotoRemove")) { Text(tr("Remove the photo")) }
                } else {
                    take?.let { t -> OutlinedButton(onClick = { t { onPhoto(it) } }, modifier = Modifier.heightIn(min = 48.dp).testTag("editorTakePhoto")) { Text(tr("Take a photo")) } }
                    pick?.let { p -> OutlinedButton(onClick = { p { onPhoto(it) } }, modifier = Modifier.heightIn(min = 48.dp).testTag("editorChoosePhoto")) { Text(tr("Choose a photo")) } }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { choosing = true }, modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("thingPlace")) {
                    Text(tr("Where: {place}", "place" to (places.find { it.id == place }?.path ?: tr("not said"))), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                TextButton(onClick = { newPlace = true }, modifier = Modifier.heightIn(min = 48.dp).testTag("newPlaceHere")) { Text(tr("New place")) }
            }
            // U-C11: the value gets the whole width (a 360 dp phone with big text cut it)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(qty, { qty = it.filter(Char::isDigit).take(7) }, singleLine = true, label = { Text(tr("How many")) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f).testTag("thingQty"))
                OutlinedTextField(cur, { cur = it.filter(Char::isLetter).take(3).uppercase() }, singleLine = true, label = { Text(tr("Currency")) },
                    modifier = Modifier.weight(1f).testTag("thingCur"))
            }
            OutlinedTextField(value, { value = it.take(20); badValue = false }, singleLine = true, label = { Text(tr("Value each")) }, isError = badValue,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth().testTag("thingValue"))
            if (badValue) Text(tr("Write the value as a number up to 100,000,000,000, like 12.50."), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            DayButton(tr("Bought"), bought, "thingBought", Modifier.fillMaxWidth(), onPick = { pickBought = true }) { bought = "" }
            DayButton(tr("Warranty until"), warranty, "thingWarranty", Modifier.fillMaxWidth(), onPick = { pickWarranty = true }) { warranty = "" }
            OutlinedTextField(serial, { serial = it }, singleLine = true, label = { Text(tr("Serial or model number")) }, modifier = Modifier.fillMaxWidth().testTag("thingSerial"))
            OutlinedTextField(tags, { tags = it }, singleLine = true, label = { Text(tr("Tags, with commas (tools, camping)")) }, modifier = Modifier.fillMaxWidth().testTag("thingTags"))
            OutlinedTextField(notes, { notes = it }, minLines = 3, label = { Text(tr("Notes (where it came from, how to use it)")) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), modifier = Modifier.fillMaxWidth().testTag("notesField"))
            if (isNew) OutlinedButton(onClick = { save(again = true) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("saveAndAdd")) { Text(tr("Save and add another")) }
            Spacer(Modifier.size(24.dp))
        }
    }
    if (asked) AlertDialog(
        onDismissRequest = { asked = false },
        title = { Text(tr("Save this thing?")) },
        confirmButton = { TextButton(onClick = { asked = false; save() }, modifier = Modifier.testTag("askSave")) { Text(tr("Save")) } },
        dismissButton = { TextButton(onClick = { asked = false; onCancel() }, modifier = Modifier.testTag("askDiscard")) { Text(tr("Discard")) } },
    )
    if (choosing) PlaceChooser(places, tr("Where is it?"), place, onClose = { choosing = false }) { place = it; choosing = false }
    if (newPlace) PlaceEditDialog(places, null, place, onClose = { newPlace = false }, onDelete = null) { n, into -> onNewPlace(n, into)?.let { place = it; newPlace = false } }
    if (pickBought) PickDateDialog(bought, onPicked = { bought = cleanDay(it) }, onClose = { pickBought = false })
    if (pickWarranty) PickDateDialog(warranty, onPicked = { warranty = cleanDay(it) }, onClose = { pickWarranty = false })
}

/** A day field: tap to pick on a calendar, × to clear. */
@Composable
private fun DayButton(label: String, day: String, tag: String, modifier: Modifier, onPick: () -> Unit, onClear: () -> Unit) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = onPick, modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag(tag)) {
            Text(if (day.isEmpty()) label else "$label: ${shortDate(day)}", maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (day.isNotEmpty()) IconButton(onClick = onClear, modifier = Modifier.testTag("$tag-clear")) { Icon(Ic.Close, tr("Clear the date: {what}", "what" to label)) }
    }
}

/**
 * The thing being written, kept in a small file per home on every change (U-O3, APP-RULE 237): Android may close
 * the app while the person looks something up in another app. Removed on Save and Discard.
 */
object ThingDrafts {
    private fun file(dataDir: String, listId: String) = java.io.File(dataDir, "ui-draft-" + listId.filter { it.isLetterOrDigit() || it == '-' })

    fun save(dataDir: String, listId: String, e: ThingEdit) = runCatching {
        val p = java.util.Properties()
        val d = e.draft
        p["id"] = e.id.orEmpty(); p["name"] = d.name; p["place"] = d.place; p["qty"] = d.qty.toString(); p["value"] = d.value.toString(); p["cur"] = d.cur
        p["bought"] = d.bought; p["warranty"] = d.warranty; p["serial"] = d.serial; p["notes"] = d.notes; p["tags"] = d.tags.joinToString("\n")
        e.start?.let { s ->
            p["s.on"] = "1"; p["s.name"] = s.name; p["s.place"] = s.place; p["s.qty"] = s.qty.toString(); p["s.value"] = s.value.toString(); p["s.cur"] = s.cur
            p["s.bought"] = s.bought; p["s.warranty"] = s.warranty; p["s.serial"] = s.serial; p["s.notes"] = s.notes; p["s.tags"] = s.tags.joinToString("\n")
        }
        val f = file(dataDir, listId)
        val tmp = java.io.File(f.path + ".tmp")
        tmp.writer(Charsets.UTF_8).use { p.store(it, null) }
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }

    fun load(dataDir: String, listId: String): ThingEdit? = runCatching {
        val f = file(dataDir, listId)
        if (!f.exists()) return null
        val p = java.util.Properties().apply { f.reader(Charsets.UTF_8).use { load(it) } }
        fun g(k: String) = p.getProperty(k).orEmpty()
        if (g("name").isEmpty() && g("notes").isEmpty()) return null // nothing written yet
        fun d(x: String) = ThingDraft(g(x + "name"), g(x + "place"), g(x + "qty").toLongOrNull() ?: 1, g(x + "value").toLongOrNull() ?: 0, g(x + "cur"), g(x + "bought"), g(x + "warranty"), g(x + "serial"), g(x + "notes"),
            g(x + "tags").lines().filter { it.isNotBlank() })
        ThingEdit(g("id").ifEmpty { null }, d(""), if (g("s.on") == "1") d("s.") else null)
    }.getOrNull()

    fun clear(dataDir: String, listId: String) { runCatching { file(dataDir, listId).delete() } }
}

// ---- import and deleted ----------------------------------------------------------------------

/** A file picked after Android closed the app (its callback was lost): the home screen opens the import from here (U-R22). */
object PendingImport {
    var bytes by mutableStateOf<ByteArray?>(null)
}

/** What an import did, in words. */
fun importedText(r: HomeImported): String {
    val main = when {
        r.added == 0u && r.same > 0u -> tr("Nothing new: those things are already here")
        r.added == 0u -> tr("No things found in that file.")
        r.added == 1u -> tr("Added 1 thing")
        else -> tr("Added {n} things", "n" to r.added)
    }
    val more = listOfNotNull(if (r.added > 0u && r.same > 0u) tr("{n} were already here", "n" to r.same) else null)
    return (listOf(main) + more).joinToString(". ")
}

/** Importing a file: read first, then "N things in this file; add them to this home (shared with ...)?", Undo after (rule 297). */
@Composable
fun ImportDialog(
    env: Env, list: ListItem, bytes: ByteArray, sharedWith: String, onClose: () -> Unit,
    /** "As a new home" (APP-RULE 308): the file goes into a home of its own, which then opens. Null hides the choice. */
    onNewTree: ((ListItem) -> Unit)? = null,
    onDone: (String, (() -> Unit)?) -> Unit,
) {
    val node = env.node
    val scope = rememberCoroutineScope()
    val peek by produceState<Result<FilePeek>?>(null, bytes) { value = withContext(Dispatchers.Default) { runCatching { node.homePeekFile(list.id, bytes) } } }
    var working by remember { mutableStateOf(false) }
    // the name of the new home while it is being chosen; null = adding to this one
    var naming by remember { mutableStateOf<String?>(null) }
    // offered only when this home already has something: an empty one is already new
    val hasContent = remember(list.id) { runCatching { node.things(list.id).isNotEmpty() }.getOrDefault(false) }
    val p = peek?.getOrNull()
    fun intoNew(name: String) {
        working = true
        scope.launch {
            val r = withContext(Dispatchers.Default) {
                runCatching {
                    val l = node.createList(null, name)
                    runCatching { node.setListStyle(l.id, homeHue(node.lists().size - 1), 1u, null) }
                    l to node.homeImportFile(l.id, bytes)
                }
            }
            r.fold({ (l, x) ->
                onNewTree?.invoke(l)
                onDone(tr("New home “{name}”:", "name" to l.name) + " " + importedText(x), { node.deleteList(l.id) })
            }, { onDone(homeError(it), null) })
        }
    }
    AlertDialog(
        onDismissRequest = { if (!working) onClose() },
        title = { if (naming != null) Text(tr("As a new home")) else Text(tr("Import things")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag("importPeek")) {
                when {
                    naming != null && !working -> {
                        Text(tr("The things in the file go into a home of their own; “{name}” stays as it is.", "name" to list.name))
                        androidx.compose.material3.OutlinedTextField(
                            naming!!, { naming = it }, singleLine = true, label = { Text(tr("Name of the new home")) },
                            modifier = Modifier.fillMaxWidth().testTag("importNewName"),
                        )
                    }
                    peek == null || working -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(20.dp)); Spacer(Modifier.width(12.dp))
                        Text(if (working) tr("Adding them…") else tr("Reading the file…"))
                    }
                    p == null -> Text(homeError(peek!!.exceptionOrNull() ?: Exception()))
                    else -> {
                        val things = if (p.things == 1u) tr("1 thing") else tr("{n} things", "n" to p.things)
                        val places = if (p.places == 1u) tr("1 place") else tr("{n} places", "n" to p.places)
                        Text(tr("{things} and {places} in this file.", "things" to things, "places" to places))
                        when {
                            p.newThings == 0u -> Text(tr("All of them are already in this home."))
                            p.newThings < p.things -> Text(tr("{n} of them are new here; the others are already in this home.", "n" to p.newThings))
                            else -> {}
                        }
                        if (p.newThings > 0u) Text(tr("Add them to “{home}”?", "home" to list.name) + if (sharedWith.isNotEmpty()) " " + tr("It is shared with {others}: they get them too.", "others" to sharedWith) else "")
                    }
                }
            }
        },
        confirmButton = {
            if (naming != null && !working) TextButton(onClick = { naming?.trim()?.takeIf { it.isNotEmpty() }?.let(::intoNew) },
                enabled = naming!!.isNotBlank(), modifier = Modifier.testTag("importNewGo")) { Text(tr("Create and add")) }
            else if (p != null && p.newThings > 0u && !working) TextButton(onClick = {
                working = true
                scope.launch {
                    val r = withContext(Dispatchers.Default) { runCatching { node.homeImportFile(list.id, bytes) } }
                    r.fold({ x -> onDone(importedText(x), if (x.added > 0u || x.places > 0u) ({ node.undoImport(list.id, x.thingIds, x.placeIds) }) else null) }, { onDone(homeError(it), null) })
                }
            }, modifier = Modifier.testTag("importAdd")) { Text(tr("Add")) }
        },
        dismissButton = {
            if (!working) Row {
                if (naming == null && onNewTree != null && hasContent && p != null && p.things > 0u)
                    TextButton(onClick = { naming = tr("Imported home") }, modifier = Modifier.testTag("importAsNew")) { Text(tr("As a new home")) }
                TextButton(onClick = { if (naming != null) naming = null else onClose() }, modifier = Modifier.testTag("importCancel")) {
                    Text(if (naming != null) tr("Back") else if (p != null && p.newThings == 0u) tr("Close") else tr("Cancel"))
                }
            }
        },
    )
}

/** Deleted things and places, newest first, each with Put back (U-R8: Undo lasts a few seconds). */
@Composable
fun DeletedDialog(env: Env, list: ListItem, onClose: () -> Unit, onBack: (String) -> Unit) {
    val node = env.node
    val gone = remember(env.version) { runCatching { node.deletedItems(list.id) }.getOrDefault(emptyList()) }
    val fmt = java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM).withLocale(Lang.locale)
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(tr("Recently deleted")) },
        text = {
            if (gone.isEmpty()) Text(tr("Nothing was deleted from this home."), modifier = Modifier.testTag("noDeleted"))
            else LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                items(gone, key = { it.kind + it.id }) { g ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(g.name)
                            Text(listOf(if (g.kind == "place") tr("place") else "", tr("deleted {date}", "date" to fromMillis(g.deletedMs.toLong()).format(fmt))).filter { it.isNotBlank() }.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = {
                            runCatching { if (g.kind == "place") node.undoDeletePlace(list.id, g.id, emptyList()) else node.deleteThing(list.id, g.id, true) }
                                .onSuccess { env.changed(); onBack(g.name) }
                        }, modifier = Modifier.heightIn(min = 48.dp).testTag("putBack-" + g.name)) { Text(tr("Put back")) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(tr("Close")) } },
    )
}

// ---- printing --------------------------------------------------------------------------------

private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

private const val PAGE_STYLE = "<style>body{font-family:sans-serif;font-size:12px}h1{font-size:18px}h2{font-size:14px;margin:14px 0 4px}" +
    "table{border-collapse:collapse;width:100%}td,th{border-bottom:1px solid #ccc;padding:3px 6px;text-align:left;vertical-align:top}td.n{text-align:right}" +
    ".label{display:inline-block;border:1px dashed #999;padding:10px;margin:6px;width:220px;text-align:center;vertical-align:top}" +
    ".label b{display:block;font-size:16px;margin-top:6px}.foot{margin-top:18px;font-size:10px;color:#777}</style>"

private fun page(title: String, body: String): String {
    val foot = tr("Printed on {date} from Cosas.", "date" to shortDate(LocalDate.now().toString()))
    return "<html><head><meta charset=\"utf-8\">$PAGE_STYLE</head><body><h1>${esc(title)}</h1>$body<p class=\"foot\">${esc(foot)}</p></body></html>"
}

/**
 * The things in a place (and the places inside it) as a page for the insurer or a move: name, where, how many,
 * value, bought, warranty, serial; totals per currency at the end. Never notes or who borrowed what.
 */
fun listHtml(title: String, things: List<ThingItem>, homeCur: String): String {
    // room by room, as an insurer's form goes (U-C17): each top place its own table and subtotal, no place last
    val rooms = things.groupBy { it.path.substringBefore(" › ") }.toList()
        .sortedWith(compareBy({ it.first.isEmpty() }, { it.first.lowercase(Lang.locale) }))
    val sb = StringBuilder()
    val head = listOf(tr("Name"), tr("Place"), tr("How many"), tr("Value each"), tr("Value of all"), tr("Bought"), tr("Warranty until"), tr("Serial number"))
    for ((room, list) in rooms) {
        if (rooms.size > 1) sb.append("<h2>").append(esc(room.ifEmpty { tr("No place") })).append("</h2>")
        sb.append("<table><tr>")
        for (h in head) sb.append("<th>").append(esc(h)).append("</th>")
        sb.append("</tr>")
        for (t in list.sortedWith(compareBy({ it.path.lowercase(Lang.locale) }, { it.name.lowercase(Lang.locale) }))) {
            val cur = t.cur.ifEmpty { homeCur }
            val each = if (t.value > 0) moneyText(t.value, cur) else ""
            val all = if (t.value > 0) moneyText(times(t.value, t.qty), cur) else ""
            sb.append("<tr><td>").append(esc(t.name)).append("</td><td>").append(esc(t.path)).append("</td><td class=\"n\">").append(t.qty)
                .append("</td><td class=\"n\">").append(esc(each)).append("</td><td class=\"n\">").append(esc(all))
                .append("</td><td>").append(esc(if (t.bought.isEmpty()) "" else shortDate(t.bought))).append("</td><td>").append(esc(if (t.warranty.isEmpty()) "" else shortDate(t.warranty)))
                .append("</td><td>").append(esc(t.serial)).append("</td></tr>")
        }
        sb.append("</table>")
        if (rooms.size > 1) for ((cur, cents) in sums(list, homeCur)) sb.append("<p><b>").append(esc(tr("Subtotal: {sum}", "sum" to moneyText(cents, cur)))).append("</b></p>")
    }
    if (things.isEmpty()) sb.append("<p>").append(esc(tr("Nothing here yet"))).append("</p>")
    for ((cur, cents) in sums(things, homeCur)) sb.append("<h2>").append(esc(tr("Total: {sum}", "sum" to moneyText(cents, cur)))).append("</h2>")
    return page(title, sb.toString())
}

/** Value × how many, added per currency (never wraps negative). */
private fun sums(things: List<ThingItem>, homeCur: String): Map<String, Long> =
    things.filter { it.value > 0 }.groupBy { it.cur.ifEmpty { homeCur } }.mapValues { (_, v) -> v.fold(0L) { a, x -> val s = a + times(x.value, x.qty); if (s < a) Long.MAX_VALUE else s } }

/** A QR code as an SVG drawing (no image files: the page prints anywhere). */
fun qrSvg(text: String, px: Int = 140): String {
    val m = runCatching { com.jurisgames.cosas.core.qrMatrix(text) }.getOrNull() ?: return ""
    val n = m.size.toInt()
    val sb = StringBuilder("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"$px\" height=\"$px\" viewBox=\"-2 -2 ${n + 4} ${n + 4}\" shape-rendering=\"crispEdges\"><rect x=\"-2\" y=\"-2\" width=\"${n + 4}\" height=\"${n + 4}\" fill=\"#fff\"/>")
    for (y in 0 until n) for (x in 0 until n) if (m.dark[y * n + x]) sb.append("<rect x=\"$x\" y=\"$y\" width=\"1\" height=\"1\"/>")
    return sb.append("</svg>").toString()
}

/** Box labels to cut out and stick on: a QR code (scan it in Cosas: ⋮ › Scan a box label), the name and the path. */
fun labelsHtml(home: String, places: List<PlaceItem>): String {
    val sb = StringBuilder()
    for (p in places) sb.append("<div class=\"label\">").append(qrSvg(BOX_LINK + p.id)).append("<b>").append(esc(p.name)).append("</b>").append(esc(p.path)).append("</div>")
    if (places.isEmpty()) sb.append("<p>").append(esc(tr("No places yet. Add rooms and boxes in ⋮ › Places."))).append("</p>")
    return page(tr("Box labels: {home}", "home" to home), sb.toString())
}

/** What to print: the list here (or of the whole home), or labels for this place and the ones inside it. */
@Composable
private fun PrintDialog(env: Env, list: ListItem, place: String, onClose: () -> Unit) {
    val node = env.node
    val print = env.onPrint ?: return
    val places = remember(node, env.version, list.id) { runCatching { node.places(list.id) }.getOrDefault(emptyList()) }
    val here = places.find { it.id == place }
    val within = if (here == null) places else places.filter { it.id == here.id || it.path.startsWith(here.path + " › ") }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(tr("Print")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(tr("The list has names, places, values and warranties; never notes or who borrowed what."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = {
                    onClose()
                    val things = runCatching { node.searchThings(list.id, "", place) }.getOrDefault(emptyList())
                    val title = if (here != null) "${list.name} › ${here.path}" else list.name
                    print(title, listHtml(title, things, homeCurrency()))
                }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("printList")) { Text(if (here != null) tr("The list of {place}", "place" to here.name) else tr("The list of the whole home")) }
                TextButton(onClick = { onClose(); print(tr("Box labels: {home}", "home" to list.name), labelsHtml(list.name, within)) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("printLabels")) { Text(if (here != null) tr("Labels for {place} and what is inside it", "place" to here.name) else tr("Labels for every place")) }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onClose) { Text(tr("Cancel")) } },
    )
}

// ---- photos (U-R24) ---------------------------------------------------------------------------

/** Which things have a photo, and how to get its bytes (off the main thread). `version` reloads after a change. */
class Photos(val ids: Set<String>, val version: Int, val load: (String) -> ByteArray?)

val LocalPhotos = androidx.compose.runtime.staticCompositionLocalOf<Photos?> { null }

/** A thing's photo in a rounded square of a fixed size (rule 190: the icon holds the place until it loads). */
@Composable
fun ThingPhoto(t: ThingItem, size: Dp) {
    val photos = LocalPhotos.current
    val decode = LocalImageDecoder.current
    val has = photos != null && decode != null && t.id in photos.ids
    val img by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, t.id, has, photos?.version) {
        value = if (has) withContext(Dispatchers.IO) { photos!!.load(t.id)?.let { decode!!(it) } } else null
    }
    Box(Modifier.size(size).clip(RoundedCornerShape(size / 5)).background(MaterialTheme.colorScheme.surfaceVariant).testTag("thumb"), contentAlignment = Alignment.Center) {
        val shown = img
        if (shown != null) androidx.compose.foundation.Image(shown, null, Modifier.fillMaxSize().testTag("photo"), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        else Icon(Ic.Image, null, Modifier.size(size * 0.55f), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The thing page's photo: tap it to add, change or remove one. Shown only where a photo can be picked. */
@Composable
fun PhotoHeader(env: Env, list: ListItem, t: ThingItem, say: (String) -> Unit, undoable: (String, () -> Unit) -> Unit) {
    val pick = env.onPickImage ?: return
    val has = LocalPhotos.current?.ids?.contains(t.id) == true
    var menu by remember { mutableStateOf(false) }
    fun choose() = pick { bytes ->
        runCatching { env.node.setThingPhoto(list.id, t.id, bytes) }.fold({ env.changed() }, { say(userError(it, tr("Couldn't save. Try again."))) })
    }
    Box(Modifier.padding(start = 20.dp, top = 4.dp, bottom = 8.dp)) {
        Box(Modifier.clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button,
            onClickLabel = if (has) tr("Change the photo") else tr("Add a photo")) { if (has) menu = true else choose() }
            .semantics { contentDescription = if (has) tr("Photo of {name}", "name" to t.name) else tr("Add a photo") }.testTag("photoButton")) {
            ThingPhoto(t, 120.dp)
        }
        if (!has) Text(tr("Add a photo"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.align(Alignment.CenterStart).padding(start = 132.dp))
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem(text = { Text(tr("Change the photo")) }, onClick = { menu = false; choose() }, modifier = Modifier.testTag("photoChange"))
            env.onTakePhoto?.let { take -> DropdownMenuItem(text = { Text(tr("Take a photo")) }, onClick = { menu = false; take { bytes -> runCatching { env.node.setThingPhoto(list.id, t.id, bytes) }.fold({ env.changed() }, { say(userError(it, tr("Couldn't save. Try again."))) }) } }, modifier = Modifier.testTag("photoTake")) }
            DropdownMenuItem(text = { Text(tr("Remove the photo")) }, onClick = {
                menu = false
                val old = runCatching { env.node.thingPhoto(list.id, t.id) }.getOrNull()
                runCatching { env.node.setThingPhoto(list.id, t.id, null) }
                env.changed()
                if (old != null) undoable(tr("Photo removed")) { env.node.setThingPhoto(list.id, t.id, old) }
            }, modifier = Modifier.testTag("photoRemove"))
        }
    }
}

// ---- the first screen ------------------------------------------------------------------------

/** Nothing here yet: start a home, join the household's, or link this device to another of one's own. */
@Composable
fun FirstHome(env: Env, onLinkThis: () -> Unit, onJoin: () -> Unit, onMenu: (() -> Unit)?, open: (ListItem) -> Unit) {
    fun start() {
        val node = env.node
        val l = runCatching { node.createList(null, tr("Our home")) }.getOrNull() ?: return
        runCatching { node.setListStyle(l.id, homeHue(0), 1u, null) }
        open(l)
        env.changed()
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onMenu != null) IconButton(onClick = onMenu, modifier = Modifier.testTag("menu")) { Icon(Ic.Menu, tr("Menu")) } else Spacer(Modifier.width(16.dp))
            Text("Cosas", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.testTag("title"))
        }
        Column(Modifier.weight(1f).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(tr("What you have at home and where it is, shared with everyone who lives there."), style = MaterialTheme.typography.titleMedium)
            Text(tr("Everyone adds and finds things from their own phone or computer. No account, no ads, no limit on things. It works offline."),
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = ::start, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("firstStart")) { Text(tr("Start a home")) }
            OutlinedButton(onClick = onJoin, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("firstJoin")) { Text(tr("Join a home")) }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onLinkThis, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("firstLink")) { Text(tr("Enter a link code")) }
            env.onRestore?.let { r -> TextButton(onClick = r, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("firstRestore")) { Text(tr("Restore from a backup file")) } }
        }
    }
}

/** A new home's color: teal first, then the next of a few distinct hues (changeable in ⋮ › Color). */
fun homeHue(index: Int): Double = listOf(190.0, 30.0, 120.0, 280.0, 340.0)[Math.floorMod(index, 5)]

/** The shared home's sync line and whether it is a warning; null before the first sync round has said anything (U-T4). */
internal fun syncLine(s: com.jurisgames.cosas.core.GroupSync, firstRoundDone: Boolean): Pair<String, Boolean>? {
    if (s.onlyHere) return tr("Not sent yet: your newest changes are only on this device.") to true
    if (!firstRoundDone) return null
    val fmt = java.time.format.DateTimeFormatter.ofLocalizedDateTime(java.time.format.FormatStyle.SHORT).withLocale(Lang.locale)
    val others = s.othersLastMs?.let { tr("the others last synced {when}", "when" to fromMillis(it.toLong()).format(fmt)) }
        ?: tr("the others haven't synced yet")
    return tr("Sent") + " · " + others to false
}
