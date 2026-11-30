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
import androidx.compose.ui.semantics.contentDescription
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

/** A year as a short row shows it: "1940", "c. 1940" for about (U-R17: "~" meant nothing to many and was read aloud as "tilde"). */
private fun yearText(w: String): String = w.removePrefix("~").take(4).let { if (w.startsWith("~") && it.isNotEmpty()) tr("c. {year}", "year" to it) else it }

/** Under a name: "1950 – 2010", "1950", "1950 – ?" (has died, date not known), "Has died" (what is known). */
fun lifeLine(p: RelativeItem): String {
    val b = yearText(p.born)
    val d = yearText(p.died)
    return when {
        b.isEmpty() && d.isEmpty() -> if (p.dead) tr("Has died") else ""
        d.isNotEmpty() -> "${b.ifEmpty { "?" }} – $d"
        p.dead -> "$b – ?"
        else -> b
    }
}

/** The life line in words, for screen readers: "born about 1940, died 2010". */
fun lifeWords(p: RelativeItem): String = listOfNotNull(
    p.born.takeIf { it.isNotBlank() }?.let { tr("born {date}", "date" to whenText(it)) },
    if (p.died.isNotBlank()) tr("died {date}", "date" to whenText(p.died)) else if (p.dead) tr("has died") else null,
).joinToString(", ")

fun fullName(p: RelativeItem): String = listOf(p.given, p.family).filter { it.isNotBlank() }.joinToString(" ").ifBlank { tr("No name") }

/** How old someone turns on `on` (null when the birth day isn't known, they have died, or they were born more than
 * 110 years ago: an imported ancestor with no death record is not alive, U-R14). */
fun turnsOn(p: RelativeItem, on: LocalDate): Int? {
    if (p.dead || p.died.isNotBlank() || p.born.startsWith("~")) return null
    val b = date(p.born) ?: return null
    if (b.monthValue != on.monthValue || b.dayOfMonth != on.dayOfMonth) return null
    return (on.year - b.year).takeIf { it in 0..110 }
}

/** Someone a birthday reminder is for: living, born less than 110 years ago, with the full day known. */
fun hasBirthday(p: RelativeItem): Boolean =
    !p.dead && p.died.isBlank() && !p.born.startsWith("~") && date(p.born)?.let { LocalDate.now().year - it.year in 0..110 } == true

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
    "not a GEDCOM file", "not a tree file" -> tr("That isn't a GEDCOM file or a Raíces file. Export one from the other program and try again.")
    "same" -> tr("That's the same person.")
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

internal fun blank(family: String = "") = RelativeDraft("", family, "", "", "", "", "", false, "", "")
private fun RelativeItem.toDraft() = RelativeDraft(given, family, sex, born, bornPlace, died, diedPlace, dead, notes, aka)

private fun firstWord(s: String) = s.trim().split(Regex("\\s+")).firstOrNull().orEmpty()

/**
 * The surname a new child starts with (U-R11). Spanish: the father's first surname and the mother's first surname
 * ("García López"); English: the father's surname (or the one parent's). With one parent known, Spanish starts with
 * only that parent's first surname, for the person to finish.
 */
fun childSurname(me: RelativeItem?, other: RelativeItem?): String {
    if (me == null) return ""
    val two = listOfNotNull(me, other)
    val father = two.firstOrNull { it.sex == "m" }
    val mother = two.firstOrNull { it.sex == "f" }
    val (first, second) = when {
        father != null && mother != null -> father to mother
        father != null -> father to two.firstOrNull { it != father }
        mother != null -> two.firstOrNull { it != mother } to mother
        else -> me to other
    }
    if (!Lang.spanish) return (first ?: second)?.family.orEmpty()
    return listOfNotNull(first, second).map { firstWord(it.family) }.filter { it.isNotEmpty() }.joinToString(" ")
}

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
    // who has a photo, once per change; rows load only those (U-R24)
    val ids = remember(env.node, env.version, list.id) { runCatching { env.node.relativesWithPhoto(list.id).toSet() }.getOrDefault(emptySet()) }
    val photos = remember(ids, env.version, list.id) { Photos(ids, env.version) { id -> runCatching { env.node.relativePhoto(list.id, id) }.getOrNull() } }
    androidx.compose.runtime.CompositionLocalProvider(LocalPhotos provides photos) { TreePaneInner(env, list, onMenu, listMenu, snackbar, keyAdd, chips) }
}

@Composable
private fun TreePaneInner(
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
    // the way back: person pages and views opened one after another (Back takes one off)
    var trail by rememberSaveable(list.id) { mutableStateOf(listOf<String>()) } // "p:<id>" | "up:<id>" | "down:<id>"
    val left = remember(list.id) { TreeDrafts.load(node.dataDir(), list.id) }
    var editing by remember(list.id) { mutableStateOf(left) }
    var restored by remember(list.id) { mutableStateOf(left != null) }
    var menuOpen by remember { mutableStateOf(false) }
    var reminders by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf<Link?>(null) }
    var askKids by remember { mutableStateOf<Triple<Link, String, List<RelativeItem>>?>(null) }
    var sameAs by remember { mutableStateOf<Triple<TreeDraft, RelativeDraft, List<RelativeItem>>?>(null) }
    var picking by remember { mutableStateOf<Pair<String, RelativeItem>?>(null) } // "merge" | "relate", and who for
    var merging by remember { mutableStateOf<Pair<String, String>?>(null) }
    var relating by remember { mutableStateOf<Pair<String, String>?>(null) }
    var importing by remember { mutableStateOf<ByteArray?>(null) }
    var exportAsk by remember { mutableStateOf(false) }
    var deletedOpen by remember { mutableStateOf(false) }
    var dupOpen by remember { mutableStateOf(false) }
    // a file picked after Android closed the app comes back through PendingImport (U-R22)
    PendingImport.bytes?.let { b -> LaunchedEffect(b) { PendingImport.bytes = null; importing = b } }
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
    fun who(id: String) = runCatching { node.relative(list.id, id) }.getOrNull()
    val others = members.filter { !it.isMe }.joinToString { personLabel(it, members) }

    /** Link `id` to the person in [l], with a message saying what changed and an Undo (U-R12). */
    fun link(l: Link, id: String, theirKids: Boolean) {
        val me = who(l.to)
        val them = who(id)
        val name = them?.let(::fullName).orEmpty()
        val to = me?.let(::fullName).orEmpty()
        runCatching {
            when (l.kind) {
                "parent" -> {
                    val was = me?.parentsFamily.orEmpty()
                    val fam = if (was.isEmpty()) null else node.family(list.id, was)
                    node.addParent(list.id, l.to, id)
                    val word = when (them?.sex) { "f" -> tr("{name} is now {who}'s mother", "name" to name, "who" to to); "m" -> tr("{name} is now {who}'s father", "name" to name, "who" to to); else -> tr("{name} is now {who}'s parent", "name" to name, "who" to to) }
                    undoable(word) { if (fam != null) node.setFamily(list.id, fam) else node.setParents(list.id, l.to, "") }
                }
                "partner" -> {
                    val page = node.relativePage(list.id, l.to)
                    if (page?.partners?.any { it.partner?.id == id } == true) { say(tr("{name} is already {who}'s partner", "name" to name, "who" to to)); return@runCatching }
                    val solo = page?.partners?.firstOrNull { it.partner == null && it.children.isNotEmpty() }?.family
                    val f = node.addPartner(list.id, l.to, id, theirKids)
                    undoable(tr("{name} is now {who}'s partner", "name" to name, "who" to to)) {
                        if (theirKids && solo != null) node.setFamily(list.id, solo) else node.deleteFamily(list.id, f, false)
                    }
                }
                else -> {
                    val was = them?.parentsFamily.orEmpty()
                    node.addChild(list.id, l.to, l.other, id)
                    val word = when (them?.sex) { "f" -> tr("{name} is now {who}'s daughter", "name" to name, "who" to to); "m" -> tr("{name} is now {who}'s son", "name" to name, "who" to to); else -> tr("{name} is now {who}'s child", "name" to name, "who" to to) }
                    undoable(word) { node.setParents(list.id, id, was) }
                }
            }
        }.onFailure { say(treeError(it)) }
        env.changed()
    }

    /** A new partner of someone with children whose other parent isn't known: asked whether those children are the
     * partner's too, never assumed (U-R2). */
    fun startLink(l: Link, id: String) {
        if (l.kind == "partner") {
            val kids = runCatching { node.relativePage(list.id, l.to) }.getOrNull()?.partners?.filter { it.partner == null }?.flatMap { it.children }.orEmpty()
            if (kids.isNotEmpty()) { askKids = Triple(l, id, kids); return }
        }
        link(l, id, false)
    }

    fun saved(e: TreeDraft, d: RelativeDraft) {
        runCatching { node.setRelative(list.id, e.id, d) }
            .onSuccess { newId ->
                TreeDrafts.clear(node.dataDir(), list.id); editing = null; restored = false
                e.link?.let { startLink(it, newId) }
                if (e.id == null && e.link == null) openPerson(newId)
                env.changed()
            }
            .onFailure { say(treeError(it)) }
    }

    editing?.let { e ->
        androidx.compose.runtime.CompositionLocalProvider(LocalBack provides env.backHandler) {
            PersonEditor(e.draft, isNew = e.id == null, restored = restored, title = e.link?.let { linkTitle(env, list, it) },
                onChange = { TreeDrafts.save(node.dataDir(), list.id, e.copy(draft = it)) },
                onCancel = { TreeDrafts.clear(node.dataDir(), list.id); editing = null; restored = false }) { draft ->
                // someone new who may already be in the tree (two relatives adding grandma): asked first (U-R3)
                val same = if (e.id == null) runCatching { node.likelySame(list.id, draft, "") }.getOrDefault(emptyList()) else emptyList()
                if (same.isNotEmpty()) sameAs = Triple(e, draft, same) else saved(e, draft)
            }
        }
        sameAs?.let { (e2, draft, same) ->
            SameDialog(draft, same, onClose = { sameAs = null }, onNew = { sameAs = null; saved(e2, draft) }, onUse = { p ->
                sameAs = null
                // what was typed fills what the entry in the tree doesn't have yet
                runCatching { node.setRelative(list.id, p.id, fillFrom(p, draft)) }
                TreeDrafts.clear(node.dataDir(), list.id); editing = null; restored = false
                e2.link?.let { startLink(it, p.id) } ?: openPerson(p.id)
                env.changed()
            })
        }
        return
    }

    askKids?.let { (l, id, kids) ->
        KidsQuestion(who(l.to), who(id), kids, onClose = { askKids = null }) { theirs -> askKids = null; link(l, id, theirs) }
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
                onAdd = { choosing = it }, say = ::say, undoable = ::undoable, sharedWith = if (shared) others else "",
                onPickFor = { picking = it to page.person },
                onDelete = {
                    trail = trail.filter { !it.endsWith(":$id") }
                    runCatching { node.deleteRelative(list.id, id, false) }
                    env.changed()
                    undoable(tr("Deleted {name}", "name" to fullName(page.person))) { node.deleteRelative(list.id, id, true) }
                })
        }
        choosing?.let { l ->
            ChooseDialog(env, list, l, title = linkTitle(env, list, l), onClose = { choosing = null },
                onNew = { d -> choosing = null; editing = TreeDraft(null, d, l) },
                onPick = { other -> choosing = null; startLink(l, other) })
        }
        picking?.let { (what, me) ->
            ChooseDialog(env, list, Link(what, me.id), title = if (what == "merge") tr("Who is the same person as {name}?", "name" to fullName(me)) else tr("How is {name} related to…", "name" to fullName(me)),
                onClose = { picking = null }, onNew = null, onPick = { other -> picking = null; if (what == "merge") merging = me.id to other else relating = me.id to other })
        }
        merging?.let { (keep, drop) ->
            MergeDialog(env, list, keep, drop, onClose = { merging = null }) { undo, name ->
                merging = null
                trail = trail.filter { !it.endsWith(":$drop") }
                env.changed()
                undoable(tr("Merged into {name}", "name" to name)) { node.undoMerge(list.id, undo) }
            }
        }
        relating?.let { (a, b) -> RelationDialog(env, list, a, b, onClose = { relating = null }, onOpen = { relating = null; openPerson(it) }) }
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
                    if (env.onExport != null) {
                        item(tr("Export for other tree programs (GEDCOM, not encrypted)"), "exportGedcom") { exportAsk = true }
                        item(tr("Export as a Raíces file (JSON, not encrypted)"), "exportJson") {
                            runCatching { env.onExport?.invoke(exportName(list) + ".json", "application/json", node.treeExportJson(list.id).toByteArray(Charsets.UTF_8)) }
                                .onFailure { say(tr("Couldn't export. Try again.")) }
                        }
                    }
                    env.onImport?.let { im -> item(tr("Import people (GEDCOM or Raíces file)"), "importFile") { im { bytes -> importing = bytes } } }
                    item(tr("Deleted people"), "menuDeleted") { deletedOpen = true }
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
                tr("Shared with ") + others,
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
            PeopleList(env, list, accent, onOpen = ::openPerson, onAdd = { editing = TreeDraft(null, blank(), null) },
                onImport = env.onImport?.let { im -> { im { bytes -> importing = bytes } } }, onDuplicates = { dupOpen = true })
        }
    }
    if (reminders) RemindersDialog(env, onClose = { reminders = false })
    importing?.let { b ->
        ImportDialog(env, list, b, sharedWith = if (shared) others else "", onClose = { importing = null }) { message, undo ->
            importing = null
            env.changed()
            if (undo != null) undoable(message, undo) else say(message)
        }
    }
    if (exportAsk) ExportDialog(onClose = { exportAsk = false }) { private ->
        exportAsk = false
        runCatching { env.onExport?.invoke(exportName(list) + ".ged", "text/plain", node.treeExportGedcom(list.id, private).toByteArray(Charsets.UTF_8)) }
            .onFailure { say(tr("Couldn't export. Try again.")) }
    }
    if (deletedOpen) DeletedPeopleDialog(env, list, onClose = { deletedOpen = false }) { p -> say(tr("{name} is back in the tree", "name" to fullName(p))) }
    if (dupOpen) DuplicatesDialog(env, list, onClose = { dupOpen = false }) { undo, name ->
        env.changed()
        undoable(tr("Merged into {name}", "name" to name)) { node.undoMerge(list.id, undo) }
    }
}

/** An export's file name: the app, the tree and the day ("Raices Our family 2026-11-29", APP-RULE 220). */
private fun exportName(list: ListItem) = com.jurisgames.raices.core.exportFileStem("Raices " + list.name + " " + today())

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
@OptIn(ExperimentalLayoutApi::class)
private fun PeopleList(env: Env, list: ListItem, accent: Color, onOpen: (String) -> Unit, onAdd: () -> Unit, onImport: (() -> Unit)?, onDuplicates: () -> Unit) {
    val node = env.node
    var query by rememberSaveable(list.id) { mutableStateOf("") }
    var recent by rememberSaveable(list.id) { mutableStateOf(false) }
    // read off the main thread: every sync change re-reads the tree, and a big one takes a while (U-R21)
    val all by androidx.compose.runtime.produceState<List<RelativeItem>?>(null, node, env.version, list.id) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { runCatching { node.relatives(list.id) }.getOrDefault(emptyList()) }
    }
    val found by androidx.compose.runtime.produceState<List<RelativeItem>?>(null, all, query) {
        value = if (query.isBlank()) null else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { runCatching { node.searchRelatives(list.id, query) }.getOrDefault(emptyList()) }
    }
    val dups by androidx.compose.runtime.produceState(0, node, env.version, list.id) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { runCatching { node.duplicates(list.id).size }.getOrDefault(0) }
    }
    val focus = remember { FocusRequester() }
    TreeKeys.key?.let { k -> if (k == "find") LaunchedEffect(k) { TreeKeys.key = null; runCatching { focus.requestFocus() } } }
    // Back clears a search first, instead of closing the app with it typed (U-R22, rule 146)
    env.backHandler?.invoke(query.isNotEmpty() || recent) { query = ""; recent = false }
    val everyone = all ?: return // the first read, a moment
    if (everyone.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(tr("Start with yourself, or with the oldest relative you know."), style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("emptyTree"))
            Text(tr("Then add their parents, partners and children from their page. Everyone you share the tree with can add the relatives they know."),
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = onAdd, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("addFirst")) { Text(tr("Add the first person")) }
            onImport?.let { im ->
                OutlinedButton(onClick = im, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("importFirst")) { Text(tr("Import a GEDCOM file")) }
            }
        }
        return
    }
    val searching = query.isNotBlank()
    val shown = when {
        searching -> found ?: emptyList()
        recent -> everyone.sortedByDescending { it.createdMs }.take(30)
        else -> everyone
    }
    Column(Modifier.fillMaxSize()) {
        // the birthday offer, once someone living has a full birth date (U-R14)
        if (everyone.any(::hasBirthday)) ReminderOffer(env)
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(query, { query = it }, singleLine = true, placeholder = { Text(tr("Find a name, place or year")) },
                leadingIcon = { Icon(Ic.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Ic.Close, tr("Clear")) } },
                modifier = Modifier.weight(1f).focusRequester(focus).testTag("search"))
        }
        if (!searching && everyone.size > 10) FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            androidx.compose.material3.FilterChip(!recent, { recent = false }, label = { Text(tr("Everyone")) }, modifier = Modifier.testTag("chipAll"))
            androidx.compose.material3.FilterChip(recent, { recent = true }, label = { Text(tr("Recently added")) }, modifier = Modifier.testTag("chipRecent"))
        }
        val count = when {
            !searching && recent -> tr("The 30 people added last")
            !searching -> if (everyone.size == 1) tr("1 person") else tr("{n} people", "n" to everyone.size)
            found == null -> ""
            shown.isEmpty() -> tr("Nobody matches \"{q}\"", "q" to query.trim())
            shown.size == 1 -> tr("1 match")
            else -> tr("{n} matches", "n" to shown.size)
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(count, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f).padding(vertical = 2.dp).semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite }.testTag("peopleCount"))
            if (dups > 0 && !searching) TextButton(onClick = onDuplicates, modifier = Modifier.heightIn(min = 48.dp).testTag("duplicates")) {
                Text(tr("Maybe the same person ({n})", "n" to dups))
            }
        }
        // a long list is grouped by surname, with counts ("Fernández (80)")
        val groups = !searching && !recent && everyone.size > 30
        val sizes = if (groups) shown.groupingBy { it.family.trim().lowercase() }.eachCount() else emptyMap()
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            var last: String? = null
            for (p in shown) {
                val g = p.family.trim().lowercase()
                if (groups && g != last) {
                    last = g
                    item(key = "g:$g") {
                        Text(tr("{surname} ({n})", "surname" to p.family.trim().ifEmpty { tr("No surname") }, "n" to (sizes[g] ?: 0)),
                            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 20.dp, top = 12.dp, bottom = 2.dp).semantics { heading() })
                    }
                }
                item(key = p.id) { PersonRow(p, null) { onOpen(p.id) } }
            }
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
        PersonAvatar(p, 40.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(fullName(p), style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val sub = listOfNotNull(role, lifeLine(p).takeIf { it.isNotEmpty() }, p.bornPlace.takeIf { it.isNotBlank() }).joinToString(" · ")
            // read aloud in words ("born about 1940"), not "tilde 1940" (U-R17)
            val spoken = listOfNotNull(role, lifeWords(p).takeIf { it.isNotEmpty() }, p.bornPlace.takeIf { it.isNotBlank() }).joinToString(", ")
            if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { contentDescription = spoken })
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

/** "married 1950" / "married on 14 Mar 1950" / "married about 1950" (U-R19: the Spanish read "se casaron en hacia 1950"). */
fun marriedText(wed: String): String = when {
    wed.isBlank() -> ""
    wed.startsWith("~") -> tr("married about {date}", "date" to whenText(wed.removePrefix("~")))
    wed.length == 10 -> tr("married on {date}", "date" to whenText(wed))
    else -> tr("married {date}", "date" to whenText(wed))
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun PersonView(
    env: Env, list: ListItem, page: com.jurisgames.raices.core.RelativePage, accent: Color,
    onBack: () -> Unit, onOpen: (String) -> Unit, onEdit: () -> Unit, onAncestors: () -> Unit, onDescendants: () -> Unit,
    onAdd: (Link) -> Unit, say: (String) -> Unit, undoable: (String, () -> Unit) -> Unit,
    /** The others a shared tree is shared with ("" = not shared): a delete says they lose the person too (U-R8). */
    sharedWith: String,
    /** "merge" | "relate": pick another person for this one. */
    onPickFor: (String) -> Unit,
    onDelete: () -> Unit,
) {
    val node = env.node
    val p = page.person
    var more by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    var wrongParents by remember { mutableStateOf(false) }
    var couple by remember { mutableStateOf<FamilyItem?>(null) }
    Column(Modifier.fillMaxSize()) {
        BackBar(fullName(p), onBack) {
            IconButton(onClick = onEdit, modifier = Modifier.testTag("editPerson")) { Icon(Ic.Edit, tr("Edit")) }
            Box {
                IconButton(onClick = { more = true }, modifier = Modifier.testTag("personMenu")) { Icon(Ic.More, tr("More")) }
                DropdownMenu(more, { more = false }) {
                    DropdownMenuItem(text = { Text(tr("How are they related to…")) }, onClick = { more = false; onPickFor("relate") }, modifier = Modifier.testTag("relateTo"))
                    DropdownMenuItem(text = { Text(tr("Same person as… (merge)")) }, onClick = { more = false; onPickFor("merge") }, modifier = Modifier.testTag("mergeWith"))
                    HorizontalDivider()
                    DropdownMenuItem(text = { Text(tr("Delete {name}", "name" to fullName(p)), color = MaterialTheme.colorScheme.error) },
                        leadingIcon = { Icon(Ic.Delete, null, tint = MaterialTheme.colorScheme.error) },
                        onClick = { more = false; asking = true }, modifier = Modifier.testTag("deletePerson"))
                }
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            PhotoHeader(env, list, p, say, undoable)
            val facts = buildList {
                if (p.born.isNotBlank() || p.bornPlace.isNotBlank()) add(tr("Born") + ": " + listOf(whenText(p.born), p.bornPlace).filter { it.isNotBlank() }.joinToString(", "))
                if (p.died.isNotBlank() || p.diedPlace.isNotBlank()) add(tr("Died") + ": " + listOf(whenText(p.died), p.diedPlace).filter { it.isNotBlank() }.joinToString(", "))
                else if (p.dead) add(tr("Has died"))
            }
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (p.aka.isNotBlank()) Text(tr("Also known as {names}", "names" to p.aka), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("aka"))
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
            FlowRow(Modifier.padding(horizontal = 12.dp)) {
                if (page.parents.size < 2) TextButton(onClick = { onAdd(Link("parent", p.id)) }, modifier = Modifier.heightIn(min = 48.dp).testTag("addParent")) {
                    Text(if (page.parents.isEmpty()) tr("Add a parent") else tr("Add the other parent"))
                }
                if (page.parents.isNotEmpty()) TextButton(onClick = { wrongParents = true }, modifier = Modifier.heightIn(min = 48.dp).testTag("notTheirChild")) { Text(tr("Wrong parents")) }
            }

            if (page.siblings.isNotEmpty()) {
                Section(tr("Brothers and sisters"), "secSiblings")
                for (x in page.siblings) PersonRow(x, siblingWord(x)) { onOpen(x.id) }
            }

            Section(tr("Partners and children"), "secPartners")
            for (f in page.partners) {
                val partner = f.partner
                if (partner != null) PersonRow(partner, partnerWord(f.family) + (marriedText(f.family.wed).takeIf { it.isNotEmpty() }?.let { " · $it" } ?: "")) { onOpen(partner.id) }
                else Text(tr("Other parent not known"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                Column(Modifier.padding(start = 24.dp)) {
                    for (c in f.children) PersonRow(c, childWord(c)) { onOpen(c.id) }
                }
                FlowRow(Modifier.padding(start = 36.dp)) {
                    TextButton(onClick = { onAdd(Link("child", p.id, partner?.id.orEmpty())) }, modifier = Modifier.heightIn(min = 48.dp).testTag("addChildWith")) {
                        Text(if (partner != null) tr("Add a child with {name}", "name" to partner.given.ifBlank { fullName(partner) }) else tr("Add a child"))
                    }
                    if (partner != null) TextButton(onClick = { couple = f.family }, modifier = Modifier.heightIn(min = 48.dp).testTag("coupleDetails")) { Text(tr("Details")) }
                }
                HorizontalDivider(Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            }
            FlowRow(Modifier.padding(horizontal = 12.dp)) {
                TextButton(onClick = { onAdd(Link("partner", p.id)) }, modifier = Modifier.heightIn(min = 48.dp).testTag("addPartner")) { Text(tr("Add a partner")) }
                // a child whose other parent isn't known, also once there is a partner (U-R13)
                if (page.partners.none { it.partner == null }) TextButton(onClick = { onAdd(Link("child", p.id)) }, modifier = Modifier.heightIn(min = 48.dp).testTag("addChild")) {
                    Text(if (page.partners.isEmpty()) tr("Add a child") else tr("Add a child (other parent not known)"))
                }
            }
            Spacer(Modifier.size(32.dp))
        }
    }
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text(if (sharedWith.isNotEmpty()) tr("Delete {name} for everyone?", "name" to fullName(p)) else tr("Delete {name}?", "name" to fullName(p))) },
        text = {
            Text(if (sharedWith.isNotEmpty()) tr("{others} lose them too. Their parents, partners and children stay in the tree. You can put them back from ⋮ › Deleted people.", "others" to sharedWith)
            else tr("Their parents, partners and children stay in the tree. You can put them back from ⋮ › Deleted people."))
        },
        confirmButton = { TextButton(onClick = { asking = false; onDelete() }, modifier = Modifier.testTag("confirmDelete")) { Text(tr("Delete"), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { asking = false }) { Text(tr("Cancel")) } },
    )
    // one wrong parent comes off alone; the other parent, brothers and sisters stay (U-R12)
    if (wrongParents) AlertDialog(
        onDismissRequest = { wrongParents = false },
        title = { Text(tr("Who isn't {name}'s parent?", "name" to fullName(p))) },
        text = {
            Column {
                for (x in page.parents) TextButton(onClick = {
                    wrongParents = false
                    val was = page.parentsFamily
                    runCatching { node.removeParent(list.id, p.id, x.id) }.onSuccess {
                        env.changed()
                        undoable(tr("{parent} is no longer {name}'s parent", "parent" to fullName(x), "name" to fullName(p))) { node.setParents(list.id, p.id, was) }
                    }.onFailure { say(treeError(it)) }
                }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("notParent-" + fullName(x))) { Text(tr("Not {name}", "name" to fullName(x))) }
                if (page.parents.size == 2) TextButton(onClick = {
                    wrongParents = false
                    val was = page.parentsFamily
                    runCatching { node.setParents(list.id, p.id, "") }.onSuccess {
                        env.changed()
                        undoable(tr("{name} is no longer their child", "name" to fullName(p))) { node.setParents(list.id, p.id, was) }
                    }.onFailure { say(treeError(it)) }
                }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("notEither")) { Text(tr("Neither of them")) }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { wrongParents = false }) { Text(tr("Cancel")) } },
    )
    couple?.let { f -> CoupleDialog(env, list, f, onClose = { couple = null }, say = say, undoable = undoable) }
}

/** A couple's details: when and where they married, whether it ended; or "not a couple" (children stay). */
@Composable
private fun CoupleDialog(env: Env, list: ListItem, f: FamilyItem, onClose: () -> Unit, say: (String) -> Unit, undoable: (String, () -> Unit) -> Unit) {
    val node = env.node
    // kept through rotation; a tap outside doesn't drop what was typed (U-R16)
    var wed by rememberSaveable(f.id) { mutableStateOf(f.wed) }
    var place by rememberSaveable(f.id) { mutableStateOf(f.place) }
    var ended by rememberSaveable(f.id) { mutableStateOf(f.ended) }
    var bad by remember { mutableStateOf(false) }
    var whose by remember { mutableStateOf(false) }
    val a = remember(f.a) { runCatching { node.relative(list.id, f.a) }.getOrNull() }
    val b = remember(f.b) { runCatching { node.relative(list.id, f.b) }.getOrNull() }
    val kids = remember(f.id, env.version) { runCatching { node.relativePage(list.id, f.a.ifEmpty { f.b }) }.getOrNull()?.partners?.firstOrNull { it.family.id == f.id }?.children.orEmpty() }
    val changed = wed != f.wed || place != f.place || ended != f.ended
    fun leave(keep: String) {
        onClose()
        runCatching { node.leaveCouple(list.id, f.id, keep) }.onSuccess { stayed ->
            env.changed()
            val left = if (keep == f.a) b else a
            val kept = if (keep == f.a) a else b
            val msg = if (!stayed) tr("{a} and {b} are no longer a couple", "a" to (a?.let(::fullName) ?: "?"), "b" to (b?.let(::fullName) ?: "?"))
            else tr("{left} is no longer {kept}'s partner; the children stay {kept}'s", "left" to (left?.let(::fullName) ?: "?"), "kept" to (kept?.let(::fullName) ?: "?"))
            undoable(msg) { if (stayed) node.setFamily(list.id, f) else node.deleteFamily(list.id, f.id, true) }
        }.onFailure { say(treeError(it)) }
    }
    AlertDialog(
        onDismissRequest = { if (!changed) onClose() },
        title = { Text(tr("The couple")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DateFields(tr("Married"), wed, bad, "wed") { wed = it; bad = false }
                OutlinedTextField(place, { place = it }, singleLine = true, label = { Text(tr("Where")) },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words), modifier = Modifier.fillMaxWidth().testTag("wedPlace"))
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(ended, role = Role.Checkbox, onValueChange = { ended = it }).testTag("ended"), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(ended, null); Spacer(Modifier.width(8.dp)); Text(tr("Separated or divorced"))
                }
                TextButton(onClick = { if (kids.isEmpty()) leave(f.a.ifEmpty { f.b }) else whose = true }, modifier = Modifier.heightIn(min = 48.dp).testTag("removeCouple")) {
                    Text(tr("Not a couple: take it out"), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (wed.isNotBlank() && cleanWhen(wed).isEmpty()) { bad = true; return@TextButton }
                runCatching { node.setFamily(list.id, f.copy(wed = wed, place = place.trim(), ended = ended)) }
                    .onSuccess { onClose(); env.changed() }.onFailure { say(treeError(it)) }
            }, modifier = Modifier.testTag("coupleSave")) { Text(tr("Save")) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(tr("Cancel")) } },
    )
    // with children: whose children they are decides who stays in their family (U-R2)
    if (whose) AlertDialog(
        onDismissRequest = { whose = false },
        title = { Text(tr("Whose children are {names}?", "names" to kids.joinToString { it.given.ifBlank { fullName(it) } })) },
        text = {
            Column {
                for (x in listOfNotNull(a, b)) TextButton(onClick = { whose = false; leave(x.id) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("onlyOf-" + fullName(x))) {
                    Text(tr("Only {name}'s", "name" to fullName(x)))
                }
                TextButton(onClick = {
                    whose = false
                    runCatching { node.setFamily(list.id, f.copy(wed = wed, place = place.trim(), ended = true)) }.onSuccess { onClose(); env.changed() }.onFailure { say(treeError(it)) }
                }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("bothSeparated")) { Text(tr("Both of theirs: they separated")) }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { whose = false }) { Text(tr("Cancel")) } },
    )
}

/**
 * Someone already in the tree (searched first: the same grandma added twice is the usual mistake, U-R3) or someone
 * new ([onNew] null: only someone already in the tree, for merge and "how related").
 */
@Composable
private fun ChooseDialog(env: Env, list: ListItem, l: Link, title: String, onClose: () -> Unit, onNew: ((RelativeDraft) -> Unit)?, onPick: (String) -> Unit) {
    val node = env.node
    var query by rememberSaveable { mutableStateOf("") }
    val me = remember { runCatching { node.relative(list.id, l.to) }.getOrNull() }
    val other = remember { if (l.other.isEmpty()) null else runCatching { node.relative(list.id, l.other) }.getOrNull() }
    val all = remember(query, env.version) {
        (if (query.isBlank()) runCatching { node.relatives(list.id) } else runCatching { node.searchRelatives(list.id, query) }).getOrDefault(emptyList())
            .filter { it.id != l.to && it.id != l.other }
    }
    val found = all.take(100)
    AlertDialog(
        onDismissRequest = { if (query.isBlank()) onClose() },
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (all.isNotEmpty() || query.isNotBlank()) {
                    if (onNew != null) Text(tr("Someone already in the tree:"), style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(query, { query = it }, singleLine = true, placeholder = { Text(tr("Find a name")) }, modifier = Modifier.fillMaxWidth().testTag("chooseSearch"))
                    if (all.size > found.size) Text(tr("Showing {n} of {all}: type to find someone", "n" to found.size, "all" to all.size), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("chooseCut"))
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 260.dp)) {
                        items(found, key = { it.id }) { p ->
                            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { onPick(p.id) }.padding(horizontal = 8.dp, vertical = 6.dp).testTag("choose-" + fullName(p)),
                                verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(fullName(p))
                                    // years and birthplace: two "José Fernández" can be told apart (U-R12)
                                    val sub = listOf(lifeLine(p), p.bornPlace).filter { it.isNotBlank() }.joinToString(" · ")
                                    if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
                if (onNew != null) FilledTonalButton(onClick = { onNew(blank(if (l.kind == "child") childSurname(me, other) else "")) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("chooseNew")) { Text(tr("Someone new")) }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onClose) { Text(tr("Cancel")) } },
    )
}

// ---- ancestors and descendants ---------------------------------------------------------------

/**
 * What Ahnentafel number `n` is to number 1: "Father", "Mother's mother", "Great-grandmother · father's side". The
 * word follows the person's own sex ([sexOf]: "f" | "m" | "" = not said; null = nobody there, then the place's: 2n
 * father, 2n+1 mother) and the side follows the sex of the parent the line goes through (U-R1: the words came from
 * the order people were added in, so a mother added first was called "Father").
 */
fun ancestorWord(n: Long, sexOf: (Long) -> String? = { null }): String {
    if (n < 2) return ""
    val gen = 63 - java.lang.Long.numberOfLeadingZeros(n) // 1 = parents
    val line = n shr (gen - 1) // 2 = through the father, 3 = through the mother
    fun sex(x: Long) = sexOf(x) ?: if (x % 2 == 0L) "m" else "f"
    val own = sex(n)
    val lineSex = sex(line)
    fun pick(f: String, m: String, u: String) = when (own) { "f" -> f; "m" -> m; else -> u }
    val side = when (lineSex) { "f" -> tr("mother's side"); "m" -> tr("father's side"); else -> null }
    return when (gen) {
        1 -> pick(tr("Mother"), tr("Father"), tr("Parent"))
        2 -> when (lineSex) {
            "f" -> pick(tr("Mother's mother"), tr("Mother's father"), tr("Mother's parent"))
            "m" -> pick(tr("Father's mother"), tr("Father's father"), tr("Father's parent"))
            else -> pick(tr("Grandmother"), tr("Grandfather"), tr("Grandparent"))
        }
        else -> {
            val who = when (gen) {
                3 -> pick(tr("Great-grandmother"), tr("Great-grandfather"), tr("Great-grandparent"))
                4 -> pick(tr("Great-great-grandmother"), tr("Great-great-grandfather"), tr("Great-great-grandparent"))
                else -> tr("Ancestor, {n} generations back", "n" to gen)
            }
            if (side != null) "$who · $side" else who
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
    // four generations shown; the fifth is only counted, for the "further back" line (U-R18)
    val slots = remember(node, env.version, list.id, p.id) { runCatching { node.pedigree(list.id, p.id, 6u) }.getOrDefault(emptyList()) }
    val byN = slots.associate { it.n.toLong() to it.person }
    val sexOf = { n: Long -> byN[n]?.sex }
    Column(Modifier.fillMaxSize()) {
        BackBar(tr("{name}'s ancestors", "name" to fullName(p)), onBack) { env.onPrint?.let { pr -> TextButton(onClick = { pr(tr("{name}'s ancestors", "name" to fullName(p)), ancestorsHtml(p, byN)) }, modifier = Modifier.heightIn(min = 48.dp).testTag("print")) { Text(tr("Print")) } } }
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
                        if (who != null) PersonRow(who, ancestorWord(n, sexOf)) { onOpen(who.id) }
                        else {
                            val child = byN.getValue(n / 2)
                            val known2 = byN[n xor 1L]
                            // whose parent is missing, by name: four "Great-grandfather: not known" rows can't be told
                            // apart; "other parent" when the known one's sex isn't said
                            val whose = when {
                                known2 != null && known2.sex.isEmpty() -> tr("{name}'s other parent", "name" to fullName(child))
                                n % 2 == 0L -> tr("{name}'s father", "name" to fullName(child))
                                else -> tr("{name}'s mother", "name" to fullName(child))
                            }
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
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(20.dp).testTag("furtherBack")) }
            item { Spacer(Modifier.size(32.dp)) }
        }
    }
}

@Composable
private fun DescendantsView(env: Env, list: ListItem, p: RelativeItem, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val node = env.node
    val all = remember(node, env.version, list.id, p.id) { runCatching { node.descendants(list.id, p.id, 30u) }.getOrDefault(emptyList()) }
    Column(Modifier.fillMaxSize()) {
        BackBar(tr("{name}'s descendants", "name" to fullName(p)), onBack) { env.onPrint?.let { pr -> TextButton(onClick = { pr(tr("{name}'s descendants", "name" to fullName(p)), descendantsHtml(p, all)) }, modifier = Modifier.heightIn(min = 48.dp).testTag("print")) { Text(tr("Print")) } } }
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

// ---- printing (U-R24) -------------------------------------------------------------------------

private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

private const val PAGE_STYLE = "<style>body{font-family:sans-serif;font-size:12px}h1{font-size:18px}h2{font-size:14px;margin:14px 0 4px}" +
    "p{margin:2px 0}.who{font-size:11px;color:#555}.foot{margin-top:18px;font-size:10px;color:#777}</style>"

/** One person on a printed page: "Ana García Ruiz (1950 – 2010), born in Lugo · Grandmother". Never notes. */
private fun printLine(x: RelativeItem, word: String?, indent: Int = 0): String {
    val years = lifeLine(x).let { if (it.isEmpty()) "" else " ($it)" }
    val place = listOfNotNull(
        x.bornPlace.takeIf { it.isNotBlank() }?.let { tr("born in {place}", "place" to it) },
        x.diedPlace.takeIf { it.isNotBlank() }?.let { tr("died in {place}", "place" to it) },
    ).joinToString(", ").let { if (it.isEmpty()) "" else ", $it" }
    val who = word?.let { " <span class=\"who\">· ${esc(it)}</span>" } ?: ""
    return "<p style=\"margin-left:${indent * 18}px\"><b>${esc(fullName(x))}</b>${esc(years + place)}$who</p>"
}

private fun page(title: String, body: String) = "<html><head><meta charset=\"utf-8\">$PAGE_STYLE</head><body><h1>${esc(title)}</h1>$body" +
    "<p class=\"foot\">${esc(tr("Printed on {date} from the family tree in Raíces.", "date" to java.time.LocalDate.now().toString()))}</p></body></html>"

/** The Ancestors screen as a page: one section per generation, the people known in it (U-R24). */
fun ancestorsHtml(p: RelativeItem, byN: Map<Long, RelativeItem>): String {
    val sexOf = { n: Long -> byN[n]?.sex }
    val sb = StringBuilder(printLine(p, null))
    for (gen in 1..4) {
        val first = 1L shl gen
        val known = (first until (first shl 1)).filter { byN.containsKey(it) }
        if (known.isEmpty()) continue
        sb.append("<h2>").append(esc(generationTitle(gen))).append("</h2>")
        for (n in known) sb.append(printLine(byN.getValue(n), ancestorWord(n, sexOf)))
    }
    if (byN.size <= 1) sb.append("<p>").append(esc(tr("No parents in the tree yet."))).append("</p>")
    return page(tr("{name}'s ancestors", "name" to fullName(p)), sb.toString())
}

/** The Descendants screen as a page: indented by generation, in the screen's order (U-R24). */
fun descendantsHtml(p: RelativeItem, all: List<com.jurisgames.raices.core.DescendantItem>): String {
    val sb = StringBuilder(printLine(p, null))
    for (d in all) sb.append(printLine(d.person, descendantWord(d.person, d.generation.toInt()), d.generation.toInt().coerceAtMost(6)))
    if (all.isEmpty()) sb.append("<p>").append(esc(tr("No children in the tree yet."))).append("</p>")
    return page(tr("{name}'s descendants", "name" to fullName(p)), sb.toString())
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

/** What is wrong with a date typed in parts, in words; null = nothing (U-R20: month 13 was told "four digits"). */
fun dateProblem(y: String, m: String, d: String): String? {
    val mi = m.toIntOrNull()
    return when {
        y.isEmpty() && (m.isNotEmpty() || d.isNotEmpty()) -> tr("Write the year too; day and month are optional.")
        y.isNotEmpty() && y.length != 4 -> tr("Write the year with four digits.")
        m.isNotEmpty() && (mi == null || mi !in 1..12) -> tr("Months go from 1 to 12.")
        d.isNotEmpty() && m.isEmpty() -> tr("Write the month too, or leave the day empty.")
        d.isNotEmpty() && mi != null && y.length == 4 -> {
            val max = runCatching { java.time.YearMonth.of(y.toInt(), mi).lengthOfMonth() }.getOrDefault(31)
            if (d.toIntOrNull()?.let { it in 1..max } == true) null else tr("That month has {n} days.", "n" to max)
        }
        else -> null
    }
}

/** A date as three short boxes (day, month, year: any may be left empty but the year) and "about". [problem]: what the
 * editor found wrong with it as a whole (in the future, before the birth). */
@Composable
fun DateFields(label: String, value: String, bad: Boolean, tag: String, problem: String? = null, onChange: (String) -> Unit) {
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
                OutlinedTextField(d, { d = it.filter(Char::isDigit).take(2); put() }, singleLine = true, label = { Text(tr("Day")) }, keyboardOptions = num, isError = bad || problem != null,
                    modifier = Modifier.width(72.dp).testTag("$tag-d"))
            }
            val monthBox = @Composable {
                OutlinedTextField(m, { m = it.filter(Char::isDigit).take(2); put() }, singleLine = true, label = { Text(tr("Month")) }, keyboardOptions = num, isError = bad || problem != null,
                    modifier = Modifier.width(80.dp).testTag("$tag-m"))
            }
            // the order people write a date in: day first in Spanish, month first in US English
            if (Lang.spanish || java.util.Locale.getDefault().country != "US") { dayBox(); monthBox() } else { monthBox(); dayBox() }
            OutlinedTextField(y, { y = it.filter(Char::isDigit).take(4); put() }, singleLine = true, label = { Text(tr("Year")) }, keyboardOptions = num, isError = bad || problem != null,
                modifier = Modifier.width(96.dp).testTag("$tag-y"))
            IconButton(onClick = { picking = true }, modifier = Modifier.testTag("$tag-cal")) { Icon(Ic.Event, tr("Pick on a calendar")) }
        }
        Row(Modifier.heightIn(min = 48.dp).toggleable(ab, role = Role.Checkbox, onValueChange = { ab = it; put() }).testTag("$tag-about"), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(ab, null); Spacer(Modifier.width(4.dp)); Text(tr("About (not sure)"))
        }
        val why = problem ?: if (bad) dateProblem(y.trim(), m.trim(), d.trim()) ?: tr("Write the year with four digits; day and month are optional.") else null
        if (why != null) Text(why, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("$tag-problem"))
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
    var aka by remember { mutableStateOf(start.aka) }
    var bornWhy by remember { mutableStateOf<String?>(null) }
    var diedWhy by remember { mutableStateOf<String?>(null) }
    var badBorn by remember { mutableStateOf(false) }
    var badDied by remember { mutableStateOf(false) }
    var noName by remember { mutableStateOf(false) }
    var asked by remember { mutableStateOf(false) }
    fun now() = RelativeDraft(given.trim(), family.trim(), sex, born, bornPlace.trim(), if (dead) died else "", if (dead) diedPlace.trim() else "", dead, notes.trim(), aka.trim())
    // a draft brought back after the app closed counts as changed: closing it asks, never drops it silently
    val changed = restored || now() != start.copy(given = start.given.trim(), family = start.family.trim(), aka = start.aka.trim())
    fun save() {
        badBorn = born.isNotBlank() && cleanWhen(born).isEmpty()
        badDied = dead && died.isNotBlank() && cleanWhen(died).isEmpty()
        noName = given.isBlank() && family.isBlank()
        // a birth in the future, or a death before the birth, is a typing slip (U-R20)
        val thisYear = LocalDate.now().year
        val by = cleanWhen(born).removePrefix("~").take(4).toIntOrNull()
        val dy = if (dead) cleanWhen(died).removePrefix("~").take(4).toIntOrNull() else null
        bornWhy = if (!badBorn && by != null && by > thisYear) tr("That's in the future.") else null
        diedWhy = when {
            badDied || dy == null -> null
            dy > thisYear -> tr("That's in the future.")
            by != null && dy < by -> tr("That's before they were born.")
            else -> null
        }
        if (!badBorn && !badDied && !noName && bornWhy == null && diedWhy == null) onSave(now())
    }
    LaunchedEffect(given, family, sex, born, bornPlace, dead, died, diedPlace, notes, aka) { onChange(now()) }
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
            // married names and nicknames, searched like the name (U-R11)
            OutlinedTextField(aka, { aka = it }, singleLine = true, label = { Text(tr("Also known as (married name, nickname)")) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words), modifier = Modifier.fillMaxWidth().testTag("aka"))
            Row(verticalAlignment = Alignment.CenterVertically) {
                for ((v, label) in listOf("f" to tr("Woman"), "m" to tr("Man"), "" to tr("Not said"))) {
                    Row(Modifier.heightIn(min = 48.dp).selectable(sex == v, role = Role.RadioButton) { sex = v }.padding(end = 12.dp).testTag("sex-" + v.ifEmpty { "none" }),
                        verticalAlignment = Alignment.CenterVertically) { RadioButton(sex == v, null); Text(label) }
                }
            }
            DateFields(tr("Born"), born, badBorn, "born", bornWhy) { born = it; badBorn = false; bornWhy = null }
            OutlinedTextField(bornPlace, { bornPlace = it }, singleLine = true, label = { Text(tr("Where they were born")) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words), modifier = Modifier.fillMaxWidth().testTag("bornPlace"))
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(dead, role = Role.Switch, onValueChange = { dead = it }).testTag("dead"), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Has died"), Modifier.weight(1f)); Switch(dead, null)
            }
            if (dead) {
                DateFields(tr("Died"), died, badDied, "died", diedWhy) { died = it; badDied = false; diedWhy = null }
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
        p["died"] = d.died; p["diedPlace"] = d.diedPlace; p["dead"] = d.dead.toString(); p["notes"] = d.notes; p["aka"] = d.aka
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
        TreeDraft(g("id").ifEmpty { null }, RelativeDraft(g("given"), g("family"), g("sex"), g("born"), g("bornPlace"), g("died"), g("diedPlace"), g("dead") == "true", g("notes"), g("aka")),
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
