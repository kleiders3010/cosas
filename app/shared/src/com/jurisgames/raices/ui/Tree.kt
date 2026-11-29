package com.jurisgames.raices.ui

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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.unit.dp
import com.jurisgames.raices.core.FamilyItem
import com.jurisgames.raices.core.ListItem
import com.jurisgames.raices.core.RelativeDraft
import com.jurisgames.raices.core.RelativeItem
import com.jurisgames.raices.core.accentColor
import com.jurisgames.raices.core.cleanWhen
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter

// ---- days ------------------------------------------------------------------------------------

fun today(): String = LocalDate.now().toString()

private fun date(d: String): LocalDate? = runCatching { LocalDate.parse(d) }.getOrNull()

/** "Nov 15" (this year) or "Nov 15, 2025". */
fun shortDate(d: String): String {
    val x = date(d) ?: return d
    val p = if (x.year == LocalDate.now().year) (if (Lang.spanish) "d MMM" else "MMM d") else (if (Lang.spanish) "d MMM yyyy" else "MMM d, yyyy")
    return shortName(DateTimeFormatter.ofPattern(p, Lang.locale).format(x))
}

/** A kept tree date in words: "about 1950", "Mar 1950", "14 Mar 1950" / "Mar 14, 1950"; "" stays "". */
fun whenText(w: String): String {
    if (w.isBlank()) return ""
    val about = w.startsWith("~")
    val v = w.removePrefix("~")
    val parts = v.split('-')
    val text = when (parts.size) {
        3 -> date(v)?.let { shortName(DateTimeFormatter.ofPattern(if (Lang.spanish) "d MMM yyyy" else "MMM d, yyyy", Lang.locale).format(it)) } ?: v
        2 -> runCatching { shortName(DateTimeFormatter.ofPattern("MMM yyyy", Lang.locale).format(LocalDate.of(parts[0].toInt(), parts[1].toInt(), 1))) }.getOrDefault(v)
        else -> v
    }
    return if (about) tr("about {date}", "date" to text) else text
}

private fun yearText(w: String): String = w.removePrefix("~").take(4).let { if (w.startsWith("~")) "~$it" else it }

/** Under a name: "1950 – 2010", "1950", "1950 – ?", "†" (what is known). */
fun lifeLine(p: RelativeItem): String {
    val b = yearText(p.born)
    val d = yearText(p.died)
    return when {
        b.isEmpty() && d.isEmpty() -> if (p.dead) "†" else ""
        d.isNotEmpty() -> "${b.ifEmpty { "?" }} – $d"
        p.dead -> "$b – †"
        else -> b
    }
}

fun fullName(p: RelativeItem): String = listOf(p.given, p.family).filter { it.isNotBlank() }.joinToString(" ").ifBlank { tr("No name") }

/** How old someone turns on `on` (null when the birth day isn't known or they have died). */
fun turnsOn(p: RelativeItem, on: LocalDate): Int? {
    if (p.dead || p.died.isNotBlank() || p.born.startsWith("~")) return null
    val b = date(p.born) ?: return null
    if (b.monthValue != on.monthValue || b.dayOfMonth != on.dayOfMonth) return null
    return (on.year - b.year).takeIf { it in 0..130 }
}

/** The day's reminder: whose birthday it is ("Birthdays today: Rosa (80), Juan (12)"); null = nobody's. */
fun birthdaysToday(people: List<Pair<String, Int>>): String? {
    val v = people.distinct()
    if (v.isEmpty()) return null
    val names = v.map { (n, age) -> "$n ($age)" }
    val list = if (names.size <= 4) names.joinToString(", ") else names.take(3).joinToString(", ") + " " + tr("and {n} more", "n" to names.size - 3) // n>=2: shown from 5 names
    return if (v.size == 1) tr("Birthday today: {names}", "names" to list) else tr("Birthdays today: {names}", "names" to list)
}

/** An exact day is picked on a calendar. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PickDateDialog(initial: String, onPicked: (String) -> Unit, onClose: () -> Unit) {
    val start = date(initial) ?: LocalDate.now()
    val utc = java.time.ZoneOffset.UTC
    val ds = rememberDatePickerState(initialSelectedDateMillis = start.atStartOfDay().toInstant(utc).toEpochMilli(), yearRange = 1000..LocalDate.now().year)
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

/** The core's words about a change to the tree, in the app's words with what to do next. */
fun treeError(e: Throwable): String = when ((e as? com.jurisgames.raices.core.KtException.Failed)?.msg) {
    "name" -> tr("Write a name, or at least a surname.")
    "date" -> tr("A date isn't right. Write the year with four digits; day and month are optional.")
    "loop" -> tr("That can't be: they would be their own ancestor.")
    "two parents already" -> tr("They already have two parents.")
    "too many people" -> tr("This tree is full. Start another tree for this branch.")
    "not a GEDCOM file" -> tr("That isn't a GEDCOM file. Export one from the other program and try again.")
    else -> tr("Couldn't save. Try again.")
}

// ---- the tree screen -------------------------------------------------------------------------

/** Keyboard requests from the window (Esc, Ctrl+F/S/N) to whichever part of the tree takes them (U-O13). */
object TreeKeys {
    var key by mutableStateOf<String?>(null)
}

/** Android's Back for full screens inside the tree (set by the caller through Env.backHandler). */
val LocalBack = androidx.compose.runtime.staticCompositionLocalOf<(@Composable (Boolean, () -> Unit) -> Unit)?> { null }

/** What a new person will be to someone once saved. */
data class Link(val kind: String, val to: String, val other: String = "") // kind: parent | partner | child

private fun blank(family: String = "") = RelativeDraft("", family, "", "", "", "", "", false, "")
private fun RelativeItem.toDraft() = RelativeDraft(given, family, sex, born, bornPlace, died, diedPlace, dead, notes)

/**
 * A tree: title bar, People (everyone, searchable) and a person's page (parents, brothers and sisters, partners and
 * children), their ancestors and their descendants. Back goes one step back. [chips] goes under the title bar
 * (phones: the other trees).
 */
@Composable
fun TreePane(
    env: Env,
    list: ListItem,
    onMenu: (() -> Unit)?,
    listMenu: ListActions,
    snackbar: SnackbarHostState,
    /** Ctrl+N on desktop: a new person. */
    keyAdd: androidx.compose.runtime.MutableState<String?>? = null,
    chips: (@Composable () -> Unit)? = null,
) {
    val node = env.node
    val scope = rememberCoroutineScope()
    val look = LocalLook.current
    val accent = argb(accentColor(look.themeId, list.hue, list.vivid, look.dark))
    val groups = remember(node, env.version) { node.groups() }
    val shared = groups.find { it.id == list.groupId }?.personal == false
    val members = remember(node, env.version, list.id) { if (shared) runCatching { node.people(list.id) }.getOrDefault(emptyList()) else emptyList() }
    // the way back: person pages and views opened one after another (Back takes one off)
    var trail by rememberSaveable(list.id) { mutableStateOf(listOf<String>()) } // "p:<id>" | "up:<id>" | "down:<id>"
    val left = remember(list.id) { TreeDrafts.load(node.dataDir(), list.id) }
    var editing by remember(list.id) { mutableStateOf(left) }
    var restored by remember(list.id) { mutableStateOf(left != null) }
    var menuOpen by remember { mutableStateOf(false) }
    var reminders by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf<Link?>(null) }
    keyAdd?.value?.let { k -> LaunchedEffect(k) { editing = TreeDraft(null, blank(), null); keyAdd.value = null } }
    TreeKeys.key?.let { k ->
        LaunchedEffect(k) {
            if (editing != null) return@LaunchedEffect
            when (k) {
                "back" -> { TreeKeys.key = null; trail = trail.dropLast(1) }
                "find" -> trail = emptyList() // People focuses its search
                "save" -> TreeKeys.key = null
            }
        }
    }
    env.backHandler?.invoke(trail.isNotEmpty() || editing != null) { if (editing != null) editing = null else trail = trail.dropLast(1) }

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
    fun openPerson(id: String) { trail = trail + "p:$id" }
    fun link(l: Link, id: String) {
        runCatching {
            when (l.kind) {
                "parent" -> node.addParent(list.id, l.to, id)
                "partner" -> node.addPartner(list.id, l.to, id)
                else -> node.addChild(list.id, l.to, l.other, id)
            }
        }.onFailure { say(treeError(it)) }
    }

    editing?.let { e ->
        androidx.compose.runtime.CompositionLocalProvider(LocalBack provides env.backHandler) {
            PersonEditor(e.draft, isNew = e.id == null, restored = restored, title = e.link?.let { linkTitle(env, list, it) },
                onChange = { TreeDrafts.save(node.dataDir(), list.id, e.copy(draft = it)) },
                onCancel = { TreeDrafts.clear(node.dataDir(), list.id); editing = null; restored = false }) { saved ->
                runCatching { node.setRelative(list.id, e.id, saved) }
                    .onSuccess { newId ->
                        e.link?.let { link(it, newId) }
                        TreeDrafts.clear(node.dataDir(), list.id); editing = null; restored = false
                        if (e.id == null && e.link == null) openPerson(newId)
                        env.changed()
                    }
                    .onFailure { say(treeError(it)) }
            }
        }
        return
    }

    val top = trail.lastOrNull()
    if (top != null) {
        val (kind, id) = top.split(':', limit = 2).let { it[0] to it[1] }
        val back = { trail = trail.dropLast(1) }
        val page = remember(node, env.version, list.id, id) { runCatching { node.relativePage(list.id, id) }.getOrNull() }
        if (page == null) {
            LaunchedEffect(top) { trail = trail.filter { !it.endsWith(":$id") } } // deleted here or on another device
            return
        }
        when (kind) {
            "up" -> AncestorsView(env, list, page.person, onBack = back, onOpen = ::openPerson, onAdd = { choosing = it })
            "down" -> DescendantsView(env, list, page.person, onBack = back, onOpen = ::openPerson)
            else -> PersonView(env, list, page, accent, onBack = back, onOpen = ::openPerson,
                onEdit = { editing = TreeDraft(page.person.id, page.person.toDraft(), null) },
                onAncestors = { trail = trail + "up:$id" }, onDescendants = { trail = trail + "down:$id" },
                onAdd = { choosing = it }, say = ::say, undoable = ::undoable,
                onDelete = {
                    trail = trail.filter { !it.endsWith(":$id") }
                    runCatching { node.deleteRelative(list.id, id, false) }
                    env.changed()
                    undoable(tr("Deleted {name}", "name" to fullName(page.person))) { node.deleteRelative(list.id, id, true) }
                })
        }
        choosing?.let { l ->
            ChooseDialog(env, list, l, onClose = { choosing = null },
                onNew = { d -> choosing = null; editing = TreeDraft(null, d, l) },
                onPick = { other -> choosing = null; link(l, other); env.changed() })
        }
        return
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onMenu != null) IconButton(onClick = onMenu, modifier = Modifier.testTag("menu")) { Icon(Ic.Menu, tr("Menu")) } else Spacer(Modifier.width(16.dp))
            Text(list.name, style = MaterialTheme.typography.headlineSmall, color = accent, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).testTag("title"))
            Row(horizontalArrangement = Arrangement.spacedBy((-6).dp)) { for (p in members.filter { !it.isMe }.take(4)) Avatar(p) }
            IconButton(onClick = listMenu.share, modifier = Modifier.testTag("share")) { Icon(Ic.PersonAdd, if (shared) tr("Invite") else tr("Share")) }
            Box {
                IconButton(onClick = { menuOpen = true }, modifier = Modifier.testTag("listMenu")) { Icon(Ic.More, tr("More")) }
                DropdownMenu(menuOpen, { menuOpen = false }) {
                    @Composable
                    fun item(label: String, tag: String, act: () -> Unit) {
                        DropdownMenuItem(text = { Text(label) }, onClick = { menuOpen = false; act() }, modifier = Modifier.testTag(tag))
                    }
                    item(if (shared) tr("Invite someone") else tr("Share with family…"), "menuShare", listMenu.share)
                    if (PhoneHooks.askNotifications != null) item(tr("Birthday reminders"), "menuReminders") { reminders = true }
                    item(tr("Rename"), "menuRename", listMenu.rename)
                    item(tr("Color and icon"), "styleOpen", listMenu.style)
                    env.onExport?.let { ex ->
                        item(tr("Export for other tree programs (GEDCOM)"), "exportGedcom") {
                            runCatching { ex(com.jurisgames.raices.core.exportFileStem("Raices " + list.name) + ".ged", "text/plain", node.treeExportGedcom(list.id).toByteArray(Charsets.UTF_8)) }
                                .onFailure { say(tr("Couldn't export. Try again.")) }
                        }
                        item(tr("Export as a Raíces file (JSON, not encrypted)"), "exportJson") {
                            runCatching { ex(com.jurisgames.raices.core.exportFileStem("Raices " + list.name) + ".json", "application/json", node.treeExportJson(list.id).toByteArray(Charsets.UTF_8)) }
                                .onFailure { say(tr("Couldn't export. Try again.")) }
                        }
                    }
                    env.onImport?.let { im ->
                        item(tr("Import people (GEDCOM or Raíces file)"), "importFile") {
                            im { bytes -> say(importInto(env, list, bytes)) }
                        }
                    }
                    if (shared && members.size > 1) item(tr("Undo someone's changes…"), "menuUndo", listMenu.undo)
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text(tr("Delete tree"), color = MaterialTheme.colorScheme.error) },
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
            }
        }
        if (shared && members.size > 1) {
            Text(
                tr("Shared with ") + members.filter { !it.isMe }.joinToString { personLabel(it, members) },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = pad.testTag("sharedWith"),
            )
            val sync by androidx.compose.runtime.produceState<com.jurisgames.raices.core.GroupSync?>(null, node, list.groupId, env.version) {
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
            PeopleList(env, list, accent, onOpen = ::openPerson, onAdd = { editing = TreeDraft(null, blank(), null) })
        }
    }
    if (reminders) RemindersDialog(env, onClose = { reminders = false })
}

/** A GEDCOM file (from any tree program) or a Raices JSON file, added to this tree; what happened, in words. */
fun importInto(env: Env, list: ListItem, bytes: ByteArray): String {
    val text = bytes.toString(Charsets.UTF_8).removePrefix("﻿")
    val gedcom = text.trimStart().startsWith("0 HEAD")
    val r = runCatching { if (gedcom) env.node.treeImportGedcom(list.id, text) else env.node.treeImportJson(list.id, text) }
    env.changed()
    return r.fold({ x ->
        when {
            x.added == 0u && x.same > 0u -> tr("Nothing new: those people are already here")
            x.added == 0u -> tr("No people found in that file.")
            x.added == 1u -> tr("Added 1 person")
            else -> tr("Added {n} people", "n" to x.added)
        }
    }, { if (gedcom) treeError(it) else tr("That isn't a GEDCOM file or a Raíces file.") })
}

private fun linkTitle(env: Env, list: ListItem, l: Link): String {
    val name = runCatching { env.node.relative(list.id, l.to) }.getOrNull()?.let(::fullName).orEmpty()
    return when (l.kind) {
        "parent" -> tr("A parent of {name}", "name" to name)
        "partner" -> tr("A partner of {name}", "name" to name)
        else -> tr("A child of {name}", "name" to name)
    }
}

// ---- people ----------------------------------------------------------------------------------

@Composable
private fun PeopleList(env: Env, list: ListItem, accent: Color, onOpen: (String) -> Unit, onAdd: () -> Unit) {
    val node = env.node
    var query by rememberSaveable(list.id) { mutableStateOf("") }
    val all = remember(node, env.version, list.id) { runCatching { node.relatives(list.id) }.getOrDefault(emptyList()) }
    val shown = remember(node, env.version, list.id, query) {
        if (query.isBlank()) all else runCatching { node.searchRelatives(list.id, query) }.getOrDefault(emptyList())
    }
    val focus = remember { FocusRequester() }
    TreeKeys.key?.let { k -> if (k == "find") LaunchedEffect(k) { TreeKeys.key = null; runCatching { focus.requestFocus() } } }
    if (all.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(tr("Start with yourself, or with the oldest relative you know."), style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("emptyTree"))
            Text(tr("Then add their parents, partners and children from their page. Everyone you share the tree with can add the relatives they know."),
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = onAdd, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("addFirst")) { Text(tr("Add the first person")) }
            env.onImport?.let { im ->
                OutlinedButton(onClick = { im { bytes -> importInto(env, list, bytes) } }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("importFirst")) {
                    Text(tr("Import a GEDCOM file"))
                }
            }
        }
        return
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(query, { query = it }, singleLine = true, placeholder = { Text(tr("Find a name, place or year")) },
                leadingIcon = { Icon(Ic.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Ic.Close, tr("Clear")) } },
                modifier = Modifier.weight(1f).focusRequester(focus).testTag("search"))
        }
        val count = if (query.isBlank()) (if (all.size == 1) tr("1 person") else tr("{n} people", "n" to all.size))
        else if (shown.isEmpty()) tr("Nobody matches \"{q}\"", "q" to query.trim()) else if (shown.size == 1) tr("1 match") else tr("{n} matches", "n" to shown.size)
        Text(count, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp).semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite }.testTag("peopleCount"))
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(shown, key = { it.id }) { p -> PersonRow(p, null) { onOpen(p.id) } }
            item { Spacer(Modifier.size(80.dp)) }
        }
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.End) {
            FilledTonalButton(onClick = onAdd, modifier = Modifier.heightIn(min = 48.dp).testTag("addPerson")) {
                Icon(Ic.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(tr("Add a person"))
            }
        }
    }
}

/** One person in a list: name, life line, and what they are to the person on screen ([role]). */
@Composable
fun PersonRow(p: RelativeItem, role: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 20.dp, vertical = 8.dp).testTag("person-" + fullName(p)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Ic.Person, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(fullName(p), style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val sub = listOfNotNull(role, lifeLine(p).takeIf { it.isNotEmpty() }, p.bornPlace.takeIf { it.isNotBlank() }).joinToString(" · ")
            if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Ic.Right, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun parentWord(p: RelativeItem) = when (p.sex) { "f" -> tr("Mother"); "m" -> tr("Father"); else -> tr("Parent") }
private fun childWord(p: RelativeItem) = when (p.sex) { "f" -> tr("Daughter"); "m" -> tr("Son"); else -> tr("Child") }
private fun siblingWord(p: RelativeItem) = when (p.sex) { "f" -> tr("Sister"); "m" -> tr("Brother"); else -> tr("Sibling") }
private fun partnerWord(f: FamilyItem) = if (f.ended) tr("Former partner") else tr("Partner")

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

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun PersonView(
    env: Env, list: ListItem, page: com.jurisgames.raices.core.RelativePage, accent: Color,
    onBack: () -> Unit, onOpen: (String) -> Unit, onEdit: () -> Unit, onAncestors: () -> Unit, onDescendants: () -> Unit,
    onAdd: (Link) -> Unit, say: (String) -> Unit, undoable: (String, () -> Unit) -> Unit, onDelete: () -> Unit,
) {
    val node = env.node
    val p = page.person
    var more by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    var couple by remember { mutableStateOf<FamilyItem?>(null) }
    Column(Modifier.fillMaxSize()) {
        BackBar(fullName(p), onBack) {
            IconButton(onClick = onEdit, modifier = Modifier.testTag("editPerson")) { Icon(Ic.Edit, tr("Edit")) }
            Box {
                IconButton(onClick = { more = true }, modifier = Modifier.testTag("personMenu")) { Icon(Ic.More, tr("More")) }
                DropdownMenu(more, { more = false }) {
                    DropdownMenuItem(text = { Text(tr("Delete {name}", "name" to fullName(p)), color = MaterialTheme.colorScheme.error) },
                        leadingIcon = { Icon(Ic.Delete, null, tint = MaterialTheme.colorScheme.error) },
                        onClick = { more = false; asking = true }, modifier = Modifier.testTag("deletePerson"))
                }
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            val facts = buildList {
                if (p.born.isNotBlank() || p.bornPlace.isNotBlank()) add(tr("Born") + ": " + listOf(whenText(p.born), p.bornPlace).filter { it.isNotBlank() }.joinToString(", "))
                if (p.died.isNotBlank() || p.diedPlace.isNotBlank()) add(tr("Died") + ": " + listOf(whenText(p.died), p.diedPlace).filter { it.isNotBlank() }.joinToString(", "))
                else if (p.dead) add(tr("Has died"))
            }
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                for (f in facts) Text(f, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("fact"))
                if (p.notes.isNotBlank()) Text(p.notes, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp).testTag("notes"))
                if (facts.isEmpty() && p.notes.isBlank()) TextButton(onClick = onEdit, modifier = Modifier.heightIn(min = 48.dp).testTag("addFacts")) { Text(tr("Add dates, places and notes")) }
            }
            FlowRow(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onAncestors, modifier = Modifier.heightIn(min = 48.dp).testTag("showAncestors")) { Text(tr("Ancestors")) }
                OutlinedButton(onClick = onDescendants, modifier = Modifier.heightIn(min = 48.dp).testTag("showDescendants")) { Text(tr("Descendants")) }
            }

            Section(tr("Parents"), "secParents")
            for (x in page.parents) PersonRow(x, parentWord(x)) { onOpen(x.id) }
            if (page.parents.isEmpty()) Text(tr("Not known yet"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp))
            Row(Modifier.padding(horizontal = 12.dp)) {
                if (page.parents.size < 2) TextButton(onClick = { onAdd(Link("parent", p.id)) }, modifier = Modifier.heightIn(min = 48.dp).testTag("addParent")) {
                    Text(if (page.parents.isEmpty()) tr("Add a parent") else tr("Add the other parent"))
                }
                if (page.parentsFamily.isNotEmpty()) TextButton(onClick = {
                    val was = page.parentsFamily
                    runCatching { node.setParents(list.id, p.id, "") }.onSuccess {
                        env.changed()
                        undoable(tr("{name} is no longer their child", "name" to fullName(p))) { node.setParents(list.id, p.id, was) }
                    }.onFailure { say(treeError(it)) }
                }, modifier = Modifier.heightIn(min = 48.dp).testTag("notTheirChild")) { Text(tr("Wrong parents")) }
            }

            if (page.siblings.isNotEmpty()) {
                Section(tr("Brothers and sisters"), "secSiblings")
                for (x in page.siblings) PersonRow(x, siblingWord(x)) { onOpen(x.id) }
            }

            Section(tr("Partners and children"), "secPartners")
            for (f in page.partners) {
                val partner = f.partner
                if (partner != null) PersonRow(partner, partnerWord(f.family) + (f.family.wed.takeIf { it.isNotBlank() }?.let { " · " + tr("married {date}", "date" to whenText(it)) } ?: "")) { onOpen(partner.id) }
                else Text(tr("Other parent not known"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                Column(Modifier.padding(start = 24.dp)) {
                    for (c in f.children) PersonRow(c, childWord(c)) { onOpen(c.id) }
                }
                Row(Modifier.padding(start = 36.dp)) {
                    TextButton(onClick = { onAdd(Link("child", p.id, partner?.id.orEmpty())) }, modifier = Modifier.heightIn(min = 48.dp).testTag("addChildWith")) {
                        Text(if (partner != null) tr("Add a child with {name}", "name" to partner.given.ifBlank { fullName(partner) }) else tr("Add a child"))
                    }
                    TextButton(onClick = { couple = f.family }, modifier = Modifier.heightIn(min = 48.dp).testTag("coupleDetails")) { Text(tr("Details")) }
                }
                HorizontalDivider(Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            }
            Row(Modifier.padding(horizontal = 12.dp)) {
                TextButton(onClick = { onAdd(Link("partner", p.id)) }, modifier = Modifier.heightIn(min = 48.dp).testTag("addPartner")) { Text(tr("Add a partner")) }
                if (page.partners.isEmpty()) TextButton(onClick = { onAdd(Link("child", p.id)) }, modifier = Modifier.heightIn(min = 48.dp).testTag("addChild")) { Text(tr("Add a child")) }
            }
            Spacer(Modifier.size(32.dp))
        }
    }
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text(tr("Delete {name}?", "name" to fullName(p))) },
        text = { Text(tr("Their parents, partners and children stay in the tree. You can undo this right after.")) },
        confirmButton = { TextButton(onClick = { asking = false; onDelete() }, modifier = Modifier.testTag("confirmDelete")) { Text(tr("Delete"), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { asking = false }) { Text(tr("Cancel")) } },
    )
    couple?.let { f -> CoupleDialog(env, list, f, onClose = { couple = null }, say = say, undoable = undoable) }
}

/** A couple's details: when and where they married, whether it ended; or taking the couple out (children stay). */
@Composable
private fun CoupleDialog(env: Env, list: ListItem, f: FamilyItem, onClose: () -> Unit, say: (String) -> Unit, undoable: (String, () -> Unit) -> Unit) {
    var wed by remember { mutableStateOf(f.wed) }
    var place by remember { mutableStateOf(f.place) }
    var ended by remember { mutableStateOf(f.ended) }
    var bad by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(tr("The couple")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DateFields(tr("Married"), wed, bad, "wed") { wed = it; bad = false }
                OutlinedTextField(place, { place = it }, singleLine = true, label = { Text(tr("Where")) },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words), modifier = Modifier.fillMaxWidth().testTag("wedPlace"))
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(ended, role = Role.Checkbox, onValueChange = { ended = it }).testTag("ended"), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(ended, null); Spacer(Modifier.width(8.dp)); Text(tr("Separated or divorced"))
                }
                TextButton(onClick = {
                    onClose()
                    runCatching { env.node.deleteFamily(list.id, f.id, false) }.onSuccess {
                        env.changed()
                        undoable(tr("The couple was taken out; the children stayed")) { env.node.deleteFamily(list.id, f.id, true) }
                    }.onFailure { say(treeError(it)) }
                }, modifier = Modifier.heightIn(min = 48.dp).testTag("removeCouple")) { Text(tr("Not a couple: take it out"), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (wed.isNotBlank() && cleanWhen(wed).isEmpty()) { bad = true; return@TextButton }
                runCatching { env.node.setFamily(list.id, f.copy(wed = wed, place = place.trim(), ended = ended)) }
                    .onSuccess { onClose(); env.changed() }.onFailure { say(treeError(it)) }
            }, modifier = Modifier.testTag("coupleSave")) { Text(tr("Save")) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(tr("Cancel")) } },
    )
}

/** Someone new or someone already in the tree, as a parent, partner or child of the person on screen. */
@Composable
private fun ChooseDialog(env: Env, list: ListItem, l: Link, onClose: () -> Unit, onNew: (RelativeDraft) -> Unit, onPick: (String) -> Unit) {
    val node = env.node
    var query by remember { mutableStateOf("") }
    val me = remember { runCatching { node.relative(list.id, l.to) }.getOrNull() }
    val found = remember(query, env.version) {
        (if (query.isBlank()) runCatching { node.relatives(list.id) } else runCatching { node.searchRelatives(list.id, query) }).getOrDefault(emptyList())
            .filter { it.id != l.to && it.id != l.other }
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(linkTitle(env, list, l)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onNew(blank(if (l.kind == "child") me?.family.orEmpty() else "")) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("chooseNew")) {
                    Text(tr("Someone new"))
                }
                if (found.isNotEmpty() || query.isNotBlank()) {
                    Text(tr("Or someone already in the tree:"), style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(query, { query = it }, singleLine = true, placeholder = { Text(tr("Find a name")) }, modifier = Modifier.fillMaxWidth().testTag("chooseSearch"))
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
                        items(found.take(100), key = { it.id }) { p ->
                            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { onPick(p.id) }.padding(horizontal = 8.dp, vertical = 6.dp).testTag("choose-" + fullName(p)),
                                verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(fullName(p))
                                    lifeLine(p).takeIf { it.isNotEmpty() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onClose) { Text(tr("Cancel")) } },
    )
}

// ---- ancestors and descendants ---------------------------------------------------------------

/** What Ahnentafel number `n` is to number 1: "Father", "Mother's mother"... (by the line it comes through). */
fun ancestorWord(n: Long): String {
    if (n < 2) return ""
    val gen = 63 - java.lang.Long.numberOfLeadingZeros(n) // 1 = parents
    val mothersLine = (n shr (gen - 1)) and 1L == 1L // the first step from the person: father (even) or mother (odd)
    val female = n % 2 == 1L
    return when (gen) {
        1 -> if (female) tr("Mother") else tr("Father")
        2 -> when {
            mothersLine && female -> tr("Mother's mother")
            mothersLine -> tr("Mother's father")
            female -> tr("Father's mother")
            else -> tr("Father's father")
        }
        else -> {
            val side = if (mothersLine) tr("mother's side") else tr("father's side")
            val who = if (gen == 3) (if (female) tr("Great-grandmother") else tr("Great-grandfather"))
            else tr("Ancestor, {n} generations back", "n" to gen)
            "$who · $side"
        }
    }
}

private fun generationTitle(gen: Int) = when (gen) {
    1 -> tr("Parents")
    2 -> tr("Grandparents")
    3 -> tr("Great-grandparents")
    else -> tr("Great-great-grandparents")
}

@Composable
private fun AncestorsView(env: Env, list: ListItem, p: RelativeItem, onBack: () -> Unit, onOpen: (String) -> Unit, onAdd: (Link) -> Unit) {
    val node = env.node
    val slots = remember(node, env.version, list.id, p.id) { runCatching { node.pedigree(list.id, p.id, 5u) }.getOrDefault(emptyList()) }
    val byN = slots.associate { it.n.toLong() to it.person }
    Column(Modifier.fillMaxSize()) {
        BackBar(tr("{name}'s ancestors", "name" to fullName(p)), onBack)
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            for (gen in 1..4) {
                val first = 1L shl gen
                val known = (first until (first shl 1)).filter { byN.containsKey(it) }
                // a slot with nobody shows only when the child in it is known (that is where a parent can be added)
                val open = (first until (first shl 1)).filter { !byN.containsKey(it) && byN.containsKey(it / 2) }
                if (known.isEmpty() && open.isEmpty()) break
                item(key = "h$gen") { Section(generationTitle(gen), "gen$gen") }
                for (n in (known + open).sorted()) {
                    val who = byN[n]
                    item(key = "n$n") {
                        if (who != null) PersonRow(who, ancestorWord(n)) { onOpen(who.id) }
                        else {
                            val child = byN.getValue(n / 2)
                            // whose parent is missing, by name: four "Great-grandfather: not known" rows can't be told apart
                            val whose = if (n % 2 == 0L) tr("{name}'s father", "name" to fullName(child)) else tr("{name}'s mother", "name" to fullName(child))
                            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(whose + ": " + tr("not known"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f).padding(start = 8.dp))
                                TextButton(onClick = { onAdd(Link("parent", child.id)) }, modifier = Modifier.heightIn(min = 48.dp).testTag("addAt$n")) { Text(tr("Add")) }
                            }
                        }
                    }
                }
            }
            val deeper = slots.count { it.n >= 32uL }
            if (deeper > 0) item { Text(tr("Further back: {n} more people. Open an ancestor to see theirs.", "n" to deeper), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(20.dp)) }
            item { Spacer(Modifier.size(32.dp)) }
        }
    }
}

@Composable
private fun DescendantsView(env: Env, list: ListItem, p: RelativeItem, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val node = env.node
    val all = remember(node, env.version, list.id, p.id) { runCatching { node.descendants(list.id, p.id, 30u) }.getOrDefault(emptyList()) }
    Column(Modifier.fillMaxSize()) {
        BackBar(tr("{name}'s descendants", "name" to fullName(p)), onBack)
        if (all.isEmpty()) Text(tr("No children in the tree yet. Add them from {name}'s page.", "name" to p.given.ifBlank { fullName(p) }),
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(20.dp).testTag("noDescendants"))
        val counts = all.groupingBy { it.generation }.eachCount()
        if (all.isNotEmpty()) Text(counts.toSortedMap().entries.joinToString(" · ") { (g, n) -> generationWord(g.toInt(), n) },
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp).testTag("descCounts"))
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(all, key = { it.person.id + ":" + it.familyId }) { d ->
                Box(Modifier.padding(start = (16 * (d.generation.toInt() - 1).coerceAtMost(6)).dp)) { PersonRow(d.person, descendantWord(d.person, d.generation.toInt())) { onOpen(d.person.id) } }
            }
            item { Spacer(Modifier.size(32.dp)) }
        }
    }
}

/** "2 children", "1 grandchild", "3 great-grandchildren", "4 in generation 5". */
fun generationWord(g: Int, n: Int): String = when (g) {
    1 -> if (n == 1) tr("1 child") else tr("{n} children", "n" to n)
    2 -> if (n == 1) tr("1 grandchild") else tr("{n} grandchildren", "n" to n)
    3 -> if (n == 1) tr("1 great-grandchild") else tr("{n} great-grandchildren", "n" to n)
    else -> tr("{n} in generation {g}", "n" to n, "g" to g)
}

/** What a descendant is to the person on screen, as a row's label: "Daughter", "Grandson", "Generation 5". */
fun descendantWord(p: RelativeItem, g: Int): String = when (g) {
    1 -> childWord(p)
    2 -> when (p.sex) { "f" -> tr("Granddaughter"); "m" -> tr("Grandson"); else -> tr("Grandchild") }
    3 -> when (p.sex) { "f" -> tr("Great-granddaughter"); "m" -> tr("Great-grandson"); else -> tr("Great-grandchild") }
    else -> tr("Generation {g}", "g" to g)
}

// ---- the editor ------------------------------------------------------------------------------

/** A date as three short boxes (day, month, year: any may be left empty but the year) and "about". */
@Composable
fun DateFields(label: String, value: String, bad: Boolean, tag: String, onChange: (String) -> Unit) {
    val about = value.startsWith("~")
    val parts = value.removePrefix("~").split('-')
    var y by remember { mutableStateOf(parts.getOrNull(0).orEmpty()) }
    var m by remember { mutableStateOf(parts.getOrNull(1).orEmpty().trimStart('0')) }
    var d by remember { mutableStateOf(parts.getOrNull(2).orEmpty().trimStart('0')) }
    var ab by remember { mutableStateOf(about) }
    var picking by remember { mutableStateOf(false) }
    fun put() {
        val yy = y.trim()
        val out = if (yy.isEmpty()) "" else buildString {
            if (ab) append('~')
            append(yy)
            if (m.isNotBlank()) { append('-'); append(m.trim().padStart(2, '0')); if (d.isNotBlank()) { append('-'); append(d.trim().padStart(2, '0')) } }
        }
        onChange(if (out.isEmpty() && (m.isNotBlank() || d.isNotBlank())) "?" else out) // a day with no year is not a date
    }
    Column {
        Text(label, style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            val num = KeyboardOptions(keyboardType = KeyboardType.Number)
            val dayBox = @Composable {
                OutlinedTextField(d, { d = it.filter(Char::isDigit).take(2); put() }, singleLine = true, label = { Text(tr("Day")) }, keyboardOptions = num, isError = bad,
                    modifier = Modifier.width(72.dp).testTag("$tag-d"))
            }
            val monthBox = @Composable {
                OutlinedTextField(m, { m = it.filter(Char::isDigit).take(2); put() }, singleLine = true, label = { Text(tr("Month")) }, keyboardOptions = num, isError = bad,
                    modifier = Modifier.width(80.dp).testTag("$tag-m"))
            }
            // the order people write a date in: day first in Spanish, month first in US English
            if (Lang.spanish || java.util.Locale.getDefault().country != "US") { dayBox(); monthBox() } else { monthBox(); dayBox() }
            OutlinedTextField(y, { y = it.filter(Char::isDigit).take(4); put() }, singleLine = true, label = { Text(tr("Year")) }, keyboardOptions = num, isError = bad,
                modifier = Modifier.width(96.dp).testTag("$tag-y"))
            IconButton(onClick = { picking = true }, modifier = Modifier.testTag("$tag-cal")) { Icon(Ic.Event, tr("Pick on a calendar")) }
        }
        Row(Modifier.heightIn(min = 48.dp).toggleable(ab, role = Role.Checkbox, onValueChange = { ab = it; put() }).testTag("$tag-about"), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(ab, null); Spacer(Modifier.width(4.dp)); Text(tr("About (not sure)"))
        }
        if (bad) Text(tr("Write the year with four digits; day and month are optional."), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
    if (picking) PickDateDialog(value.removePrefix("~").takeIf { it.length == 10 } ?: "", onPicked = { iso ->
        val p = iso.split('-'); y = p[0]; m = p[1].trimStart('0'); d = p[2].trimStart('0'); put()
    }, onClose = { picking = false })
}

@Composable
private fun PersonEditor(start: RelativeDraft, isNew: Boolean, restored: Boolean, title: String?, onChange: (RelativeDraft) -> Unit, onCancel: () -> Unit, onSave: (RelativeDraft) -> Unit) {
    var given by remember { mutableStateOf(start.given) }
    var family by remember { mutableStateOf(start.family) }
    var sex by remember { mutableStateOf(start.sex) }
    var born by remember { mutableStateOf(start.born) }
    var bornPlace by remember { mutableStateOf(start.bornPlace) }
    var dead by remember { mutableStateOf(start.dead || start.died.isNotBlank()) }
    var died by remember { mutableStateOf(start.died) }
    var diedPlace by remember { mutableStateOf(start.diedPlace) }
    var notes by remember { mutableStateOf(start.notes) }
    var badBorn by remember { mutableStateOf(false) }
    var badDied by remember { mutableStateOf(false) }
    var noName by remember { mutableStateOf(false) }
    var asked by remember { mutableStateOf(false) }
    fun now() = RelativeDraft(given.trim(), family.trim(), sex, born, bornPlace.trim(), if (dead) died else "", if (dead) diedPlace.trim() else "", dead, notes.trim())
    // a draft brought back after the app closed counts as changed: closing it asks, never drops it silently
    val changed = restored || now() != start.copy(given = start.given.trim(), family = start.family.trim())
    fun save() {
        badBorn = born.isNotBlank() && cleanWhen(born).isEmpty()
        badDied = dead && died.isNotBlank() && cleanWhen(died).isEmpty()
        noName = given.isBlank() && family.isBlank()
        if (!badBorn && !badDied && !noName) onSave(now())
    }
    LaunchedEffect(given, family, sex, born, bornPlace, dead, died, diedPlace, notes) { onChange(now()) }
    val leave = { if (changed) asked = true else onCancel() }
    LocalBack.current?.invoke(true) { leave() }
    TreeKeys.key?.let { k -> LaunchedEffect(k) { TreeKeys.key = null; if (k == "save") save() else if (k == "back") leave() } }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = leave, modifier = Modifier.testTag("editorClose")) { Icon(Ic.Close, tr("Close")) }
            Text(title ?: if (isNew) tr("New person") else tr("Edit"), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).semantics { heading() })
            Button(onClick = ::save, modifier = Modifier.heightIn(min = 48.dp).testTag("savePerson")) { Text(tr("Save")) }
        }
        if (restored) Text(tr("This is what you were writing when the app closed."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 20.dp).testTag("restoredDraft"))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(given, { given = it; noName = false }, singleLine = true, label = { Text(tr("Given names")) }, isError = noName,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words), modifier = Modifier.fillMaxWidth().testTag("given"))
            OutlinedTextField(family, { family = it; noName = false }, singleLine = true, label = { Text(tr("Surnames (at birth)")) }, isError = noName,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words), modifier = Modifier.fillMaxWidth().testTag("family"))
            if (noName) Text(tr("Write a name, or at least a surname."), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                for ((v, label) in listOf("f" to tr("Woman"), "m" to tr("Man"), "" to tr("Not said"))) {
                    Row(Modifier.heightIn(min = 48.dp).selectable(sex == v, role = Role.RadioButton) { sex = v }.padding(end = 12.dp).testTag("sex-" + v.ifEmpty { "none" }),
                        verticalAlignment = Alignment.CenterVertically) { RadioButton(sex == v, null); Text(label) }
                }
            }
            DateFields(tr("Born"), born, badBorn, "born") { born = it; badBorn = false }
            OutlinedTextField(bornPlace, { bornPlace = it }, singleLine = true, label = { Text(tr("Where they were born")) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words), modifier = Modifier.fillMaxWidth().testTag("bornPlace"))
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(dead, role = Role.Switch, onValueChange = { dead = it }).testTag("dead"), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Has died"), Modifier.weight(1f)); Switch(dead, null)
            }
            if (dead) {
                DateFields(tr("Died"), died, badDied, "died") { died = it; badDied = false }
                OutlinedTextField(diedPlace, { diedPlace = it }, singleLine = true, label = { Text(tr("Where they died")) },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words), modifier = Modifier.fillMaxWidth().testTag("diedPlace"))
            }
            OutlinedTextField(notes, { notes = it }, minLines = 3, label = { Text(tr("Notes (stories, work, where they lived)")) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), modifier = Modifier.fillMaxWidth().testTag("notesField"))
            Spacer(Modifier.size(24.dp))
        }
    }
    if (asked) AlertDialog(
        onDismissRequest = { asked = false },
        title = { Text(tr("Save this person?")) },
        confirmButton = { TextButton(onClick = { asked = false; save() }, modifier = Modifier.testTag("askSave")) { Text(tr("Save")) } },
        dismissButton = { TextButton(onClick = { asked = false; onCancel() }, modifier = Modifier.testTag("askDiscard")) { Text(tr("Discard")) } },
    )
}

/** A person being written: their id (null = new) and what they will be to someone once saved. */
data class TreeDraft(val id: String?, val draft: RelativeDraft, val link: Link?)

/**
 * The person being written, kept in a small file per tree on every change (U-O3, APP-RULE 237): Android may close
 * the app while the person looks something up in another app. Removed on Save and Discard.
 */
object TreeDrafts {
    private fun file(dataDir: String, listId: String) = java.io.File(dataDir, "ui-draft-" + listId.filter { it.isLetterOrDigit() || it == '-' })

    fun save(dataDir: String, listId: String, e: TreeDraft) = runCatching {
        val p = java.util.Properties()
        val d = e.draft
        p["id"] = e.id.orEmpty(); p["given"] = d.given; p["family"] = d.family; p["sex"] = d.sex; p["born"] = d.born; p["bornPlace"] = d.bornPlace
        p["died"] = d.died; p["diedPlace"] = d.diedPlace; p["dead"] = d.dead.toString(); p["notes"] = d.notes
        p["linkKind"] = e.link?.kind.orEmpty(); p["linkTo"] = e.link?.to.orEmpty(); p["linkOther"] = e.link?.other.orEmpty()
        val f = file(dataDir, listId)
        val tmp = java.io.File(f.path + ".tmp")
        tmp.writer(Charsets.UTF_8).use { p.store(it, null) }
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }

    fun load(dataDir: String, listId: String): TreeDraft? = runCatching {
        val f = file(dataDir, listId)
        if (!f.exists()) return null
        val p = java.util.Properties().apply { f.reader(Charsets.UTF_8).use { load(it) } }
        fun g(k: String) = p.getProperty(k).orEmpty()
        if (g("given").isEmpty() && g("family").isEmpty() && g("notes").isEmpty()) return null // an old kitchen draft, or nothing written yet
        TreeDraft(g("id").ifEmpty { null }, RelativeDraft(g("given"), g("family"), g("sex"), g("born"), g("bornPlace"), g("died"), g("diedPlace"), g("dead") == "true", g("notes")),
            g("linkKind").takeIf { it.isNotEmpty() }?.let { Link(it, g("linkTo"), g("linkOther")) })
    }.getOrNull()

    fun clear(dataDir: String, listId: String) { runCatching { file(dataDir, listId).delete() } }
}

// ---- the first screen ------------------------------------------------------------------------

/** Nothing here yet: start a tree, join the family's, or link this device to another of one's own. */
@Composable
fun FirstHome(env: Env, onLinkThis: () -> Unit, onJoin: () -> Unit, onMenu: (() -> Unit)?, open: (ListItem) -> Unit) {
    fun start() {
        val node = env.node
        val l = runCatching { node.createList(null, tr("Our family")) }.getOrNull() ?: return
        runCatching { node.setListStyle(l.id, homeHue(0), 1u, null) }
        open(l)
        env.changed()
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onMenu != null) IconButton(onClick = onMenu, modifier = Modifier.testTag("menu")) { Icon(Ic.Menu, tr("Menu")) } else Spacer(Modifier.width(16.dp))
            Text("Raíces", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.testTag("title"))
        }
        Column(Modifier.weight(1f).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(tr("Your family tree, built together with your relatives."), style = MaterialTheme.typography.titleMedium)
            Text(tr("Everyone adds the people they know, from their own phone or computer. No account, no ads. It works offline and opens GEDCOM files from other tree programs."),
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = ::start, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("firstStart")) { Text(tr("Start a tree")) }
            OutlinedButton(onClick = onJoin, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("firstJoin")) { Text(tr("Join the family's tree")) }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onLinkThis, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("firstLink")) { Text(tr("Enter a link code")) }
            env.onRestore?.let { r -> TextButton(onClick = r, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("firstRestore")) { Text(tr("Restore from a backup file")) } }
        }
    }
}

/** A new tree's color: green first, then the next of a few distinct hues (changeable in ⋮ › Color). */
fun homeHue(index: Int): Double = listOf(120.0, 30.0, 210.0, 280.0, 340.0)[Math.floorMod(index, 5)]

/** The shared tree's sync line and whether it is a warning; null before the first sync round has said anything (U-T4). */
internal fun syncLine(s: com.jurisgames.raices.core.GroupSync, firstRoundDone: Boolean): Pair<String, Boolean>? {
    if (s.onlyHere) return tr("Not sent yet: your newest changes are only on this device.") to true
    if (!firstRoundDone) return null
    val fmt = java.time.format.DateTimeFormatter.ofLocalizedDateTime(java.time.format.FormatStyle.SHORT).withLocale(Lang.locale)
    val others = s.othersLastMs?.let { tr("the others last synced {when}", "when" to fromMillis(it.toLong()).format(fmt)) }
        ?: tr("the others haven't synced yet")
    return tr("Sent") + " · " + others to false
}
