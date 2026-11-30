package com.jurisgames.raices.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.jurisgames.raices.core.FilePeek
import com.jurisgames.raices.core.ListItem
import com.jurisgames.raices.core.RelationItem
import com.jurisgames.raices.core.RelativeDraft
import com.jurisgames.raices.core.RelativeItem
import com.jurisgames.raices.core.TreeImported
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A file picked after Android closed the app (its callback was lost): the tree screen opens the import from here (U-R22). */
object PendingImport {
    var bytes by mutableStateOf<ByteArray?>(null)
}

private fun short(p: RelativeItem) = listOf(lifeLine(p), p.bornPlace).filter { it.isNotBlank() }.joinToString(" · ")

/** What an entry in the tree gets from what was just typed: only the fields it doesn't have yet (notes joined). */
fun fillFrom(p: RelativeItem, d: RelativeDraft): RelativeDraft = RelativeDraft(
    p.given.ifBlank { d.given }, p.family.ifBlank { d.family }, p.sex.ifBlank { d.sex }, p.born.ifBlank { d.born }, p.bornPlace.ifBlank { d.bornPlace },
    p.died.ifBlank { d.died }, p.diedPlace.ifBlank { d.diedPlace }, p.dead || d.dead,
    listOf(p.notes, d.notes).filter { it.isNotBlank() }.distinct().joinToString("\n\n"),
    listOf(p.aka, d.aka).filter { it.isNotBlank() }.distinct().joinToString(", "),
)

/** Someone new who may already be in the tree (U-R3): use the one there, or save as someone else. */
@Composable
fun SameDialog(draft: RelativeDraft, same: List<RelativeItem>, onClose: () -> Unit, onNew: () -> Unit, onUse: (RelativeItem) -> Unit) {
    val name = listOf(draft.given, draft.family).filter { it.isNotBlank() }.joinToString(" ")
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(tr("Already in the tree?")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(tr("{name} may already be in the tree. Two relatives often add the same person.", "name" to name))
                for (p in same.take(3)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(fullName(p))
                            short(p).takeIf { it.isNotEmpty() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                        TextButton(onClick = { onUse(p) }, modifier = Modifier.heightIn(min = 48.dp).testTag("useSame-" + fullName(p))) { Text(tr("Use this one")) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onNew, modifier = Modifier.testTag("sameNew")) { Text(tr("It's someone else")) } },
        dismissButton = { TextButton(onClick = onClose) { Text(tr("Back to editing")) } },
    )
}

/** A new partner of someone with children whose other parent isn't known: are they the partner's children too? (U-R2) */
@Composable
fun KidsQuestion(me: RelativeItem?, partner: RelativeItem?, kids: List<RelativeItem>, onClose: () -> Unit, onAnswer: (Boolean) -> Unit) {
    val names = kids.joinToString { it.given.ifBlank { fullName(it) } }
    val meName = me?.let(::fullName).orEmpty()
    val pName = partner?.let(::fullName).orEmpty()
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(tr("Are {kids} also {name}'s children?", "kids" to names, "name" to pName)) },
        text = { Text(tr("In the tree, {kids} have {me} as a parent and no other parent yet.", "kids" to names, "me" to meName)) },
        confirmButton = { TextButton(onClick = { onAnswer(true) }, modifier = Modifier.testTag("kidsYes")) { Text(tr("Yes, {name}'s too", "name" to pName)) } },
        dismissButton = { TextButton(onClick = { onAnswer(false) }, modifier = Modifier.testTag("kidsNo")) { Text(tr("No, only {me}'s", "me" to meName)) } },
    )
}

/** What an import did, in words. */
fun importedText(r: TreeImported): String {
    val main = when {
        r.added == 0u && r.same > 0u -> tr("Nothing new: those people are already here")
        r.added == 0u -> tr("No people found in that file.")
        r.added == 1u -> tr("Added 1 person")
        else -> tr("Added {n} people", "n" to r.added)
    }
    val more = listOfNotNull(
        if (r.added > 0u && r.same > 0u) tr("{n} were already here", "n" to r.same) else null,
        if (r.sources > 0u || r.photos > 0u) tr("Not brought in: {s} sources, {p} photos", "s" to r.sources, "p" to r.photos) else null,
    )
    return (listOf(main) + more).joinToString(". ")
}

/**
 * Importing a file: read first, then "N people in this file; add them to this tree (shared with ...)?", added off
 * the main thread, and Undo after (U-R4). A GEDCOM file imported again adds only the people who are new.
 */
@Composable
fun ImportDialog(env: Env, list: ListItem, bytes: ByteArray, sharedWith: String, onClose: () -> Unit, onDone: (String, (() -> Unit)?) -> Unit) {
    val node = env.node
    val scope = rememberCoroutineScope()
    val peek by produceState<Result<FilePeek>?>(null, bytes) { value = withContext(Dispatchers.Default) { runCatching { node.treePeekFile(list.id, bytes) } } }
    var working by remember { mutableStateOf(false) }
    val p = peek?.getOrNull()
    AlertDialog(
        onDismissRequest = { if (!working) onClose() },
        title = { Text(tr("Import people")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag("importPeek")) {
                when {
                    peek == null || working -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(20.dp)); Spacer(Modifier.width(12.dp))
                        Text(if (working) tr("Adding them…") else tr("Reading the file…"))
                    }
                    p == null -> Text(treeError(peek!!.exceptionOrNull() ?: Exception()))
                    else -> {
                        val people = if (p.people == 1u) tr("1 person") else tr("{n} people", "n" to p.people)
                        val fams = if (p.families == 1u) tr("1 family") else tr("{n} families", "n" to p.families)
                        Text(tr("{people} and {families} in this file.", "people" to people, "families" to fams))
                        when {
                            p.newPeople == 0u -> Text(tr("All of them are already in this tree."))
                            p.newPeople < p.people -> Text(tr("{n} of them are new here; the others are already in this tree.", "n" to p.newPeople))
                            else -> {}
                        }
                        if (p.newPeople > 0u) Text(tr("Add them to “{tree}”?", "tree" to list.name) + if (sharedWith.isNotEmpty()) " " + tr("It is shared with {others}: they get them too.", "others" to sharedWith) else "")
                    }
                }
            }
        },
        confirmButton = {
            if (p != null && p.newPeople > 0u && !working) TextButton(onClick = {
                working = true
                scope.launch {
                    val r = withContext(Dispatchers.Default) { runCatching { node.treeImportFile(list.id, bytes, Lang.spanish) } }
                    r.fold({ x -> onDone(importedText(x), if (x.added > 0u) ({ node.undoImport(list.id, x.peopleIds, x.familyIds) }) else null) }, { onDone(treeError(it), null) })
                }
            }, modifier = Modifier.testTag("importAdd")) { Text(tr("Add")) }
        },
        dismissButton = { if (!working) TextButton(onClick = onClose, modifier = Modifier.testTag("importCancel")) { Text(if (p != null && p.newPeople == 0u) tr("Close") else tr("Cancel")) } },
    )
}

/** Before a GEDCOM export: it isn't encrypted, so living relatives' details can be left out (U-R10). */
@Composable
fun ExportDialog(onClose: () -> Unit, onPick: (Boolean) -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(tr("Export for other tree programs (GEDCOM)")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("The file isn't encrypted: anyone who gets it can read it. For a genealogy site or sharing online, leave out the details of living relatives (not marked as died, born less than 100 years ago): only their names go."))
                TextButton(onClick = { onPick(true) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("exportPrivate")) { Text(tr("Living relatives: names only")) }
                TextButton(onClick = { onPick(false) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("exportAll")) { Text(tr("Everything")) }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onClose) { Text(tr("Cancel")) } },
    )
}

/** Deleted people, newest first, each with Put back (U-R8: Undo lasted a few seconds and then there was no way back). */
@Composable
fun DeletedPeopleDialog(env: Env, list: ListItem, onClose: () -> Unit, onBack: (RelativeItem) -> Unit) {
    val node = env.node
    val gone = remember(env.version) { runCatching { node.deletedRelatives(list.id) }.getOrDefault(emptyList()) }
    val fmt = java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM).withLocale(Lang.locale)
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(tr("Deleted people")) },
        text = {
            if (gone.isEmpty()) Text(tr("Nobody was deleted from this tree."), modifier = Modifier.testTag("noDeleted"))
            else LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                items(gone, key = { it.person.id }) { g ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(fullName(g.person))
                            Text(listOf(short(g.person), tr("deleted {date}", "date" to fromMillis(g.deletedMs.toLong()).format(fmt))).filter { it.isNotBlank() }.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = {
                            runCatching { node.deleteRelative(list.id, g.person.id, true) }.onSuccess { env.changed(); onBack(g.person) }
                        }, modifier = Modifier.heightIn(min = 48.dp).testTag("putBack-" + fullName(g.person))) { Text(tr("Put back")) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(tr("Close")) } },
    )
}

/** One person entered twice: pick whose name and details lead, then one entry with everyone's links (U-R3). */
@Composable
fun MergeDialog(env: Env, list: ListItem, a: String, b: String, onClose: () -> Unit, onDone: (String, String) -> Unit) {
    val node = env.node
    val pa = remember(a) { runCatching { node.relative(list.id, a) }.getOrNull() }
    val pb = remember(b) { runCatching { node.relative(list.id, b) }.getOrNull() }
    var keep by remember { mutableStateOf(a) }
    var error by remember { mutableStateOf<String?>(null) }
    if (pa == null || pb == null) { onClose(); return }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(tr("One person, entered twice?")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(tr("Keep the name and details of:"), style = MaterialTheme.typography.bodySmall)
                for (p in listOf(pa, pb)) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(keep == p.id, role = Role.RadioButton) { keep = p.id }.testTag("keep-" + p.id), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(keep == p.id, null)
                        Column(Modifier.padding(start = 8.dp)) {
                            Text(fullName(p))
                            short(p).takeIf { it.isNotEmpty() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                }
                Text(tr("Their parents, partners and children are joined in one person. What one is missing comes from the other, and both notes are kept. You can undo this right after."))
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val drop = if (keep == a) b else a
                runCatching { node.mergeRelatives(list.id, keep, drop) }
                    .onSuccess { undo -> onDone(undo, fullName(if (keep == a) pa else pb)) }
                    .onFailure { error = treeError(it) }
            }, modifier = Modifier.testTag("mergeOk")) { Text(tr("Merge")) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(tr("Cancel")) } },
    )
}

/** Pairs that may be one person entered twice, each to merge or mark as different people. */
@Composable
fun DuplicatesDialog(env: Env, list: ListItem, onClose: () -> Unit, onMerged: (String, String) -> Unit) {
    val node = env.node
    val pairs = remember(env.version) { runCatching { node.duplicates(list.id) }.getOrDefault(emptyList()) }
    var merging by remember { mutableStateOf<Pair<String, String>?>(null) }
    merging?.let { (a, b) ->
        MergeDialog(env, list, a, b, onClose = { merging = null }) { undo, name -> merging = null; onMerged(undo, name) }
        return
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(tr("Maybe the same person")) },
        text = {
            if (pairs.isEmpty()) Text(tr("No more people who look the same."))
            else LazyColumn(Modifier.fillMaxWidth().heightIn(max = 400.dp)) {
                items(pairs, key = { it.a.id + it.b.id }) { d ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        for (p in listOf(d.a, d.b)) {
                            Text(fullName(p))
                            short(p).takeIf { it.isNotEmpty() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                        Row {
                            TextButton(onClick = { merging = d.a.id to d.b.id }, modifier = Modifier.heightIn(min = 48.dp).testTag("dupMerge")) { Text(tr("Same person: merge")) }
                            TextButton(onClick = { runCatching { node.markDifferent(list.id, d.a.id, d.b.id) }; env.changed() }, modifier = Modifier.heightIn(min = 48.dp).testTag("dupDifferent")) {
                                Text(tr("Different people"))
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(tr("Close")) } },
    )
}

// ---- how two people are related (U-R9) ------------------------------------------------------

/** A relation word in the person's language, by their sex ("f" | "m" | ""). */
private class W(val en: String, val esF: String, val esM: String, val esU: String, val enF: String = en, val enM: String = en) {
    fun say(sex: String) = if (Lang.spanish) when (sex) { "f" -> esF; "m" -> esM; else -> esU } else when (sex) { "f" -> enF; "m" -> enM; else -> en }
}

private fun gendered(enF: String, enM: String, enU: String, esF: String, esM: String, esU: String) = W(enU, esF, esM, esU, enF, enM)

/**
 * What b is to a, from the generations each is below their nearest shared ancestor: (0, 2) grandchild, (1, 1)
 * sibling, (2, 2) first cousin, (2, 3) first cousin once removed... null past third cousins (said in a sentence instead).
 */
fun bloodWord(upA: Int, upB: Int, sex: String): String? {
    val w: W? = when {
        upA == 0 -> when (upB) {
            1 -> gendered("daughter", "son", "child", "hija", "hijo", "hijo o hija")
            2 -> gendered("granddaughter", "grandson", "grandchild", "nieta", "nieto", "nieto o nieta")
            3 -> gendered("great-granddaughter", "great-grandson", "great-grandchild", "bisnieta", "bisnieto", "bisnieto o bisnieta")
            4 -> gendered("great-great-granddaughter", "great-great-grandson", "great-great-grandchild", "tataranieta", "tataranieto", "tataranieto o tataranieta")
            else -> null
        }
        upB == 0 -> when (upA) {
            1 -> gendered("mother", "father", "parent", "madre", "padre", "padre o madre")
            2 -> gendered("grandmother", "grandfather", "grandparent", "abuela", "abuelo", "abuelo o abuela")
            3 -> gendered("great-grandmother", "great-grandfather", "great-grandparent", "bisabuela", "bisabuelo", "bisabuelo o bisabuela")
            4 -> gendered("great-great-grandmother", "great-great-grandfather", "great-great-grandparent", "tatarabuela", "tatarabuelo", "tatarabuelo o tatarabuela")
            else -> null
        }
        upA == 1 && upB == 1 -> gendered("sister", "brother", "sibling", "hermana", "hermano", "hermano o hermana")
        upA == 1 && upB == 2 -> gendered("niece", "nephew", "niece or nephew", "sobrina", "sobrino", "sobrino o sobrina")
        upA == 1 && upB == 3 -> gendered("grandniece", "grandnephew", "grandniece or grandnephew", "sobrina nieta", "sobrino nieto", "sobrino nieto o sobrina nieta")
        upA == 2 && upB == 1 -> gendered("aunt", "uncle", "aunt or uncle", "tía", "tío", "tío o tía")
        upA == 3 && upB == 1 -> gendered("great-aunt", "great-uncle", "great-aunt or great-uncle", "tía abuela", "tío abuelo", "tío abuelo o tía abuela")
        upA >= 2 && upB >= 2 -> when (minOf(upA, upB) - 1) {
            1 -> W("first cousin", "prima hermana", "primo hermano", "primo o prima hermana")
            2 -> W("second cousin", "prima segunda", "primo segundo", "primo o prima segunda")
            3 -> W("third cousin", "prima tercera", "primo tercero", "primo o prima tercera")
            else -> null
        }
        else -> null
    }
    val word = w?.say(sex) ?: return null
    val removed = if (upA >= 2 && upB >= 2) kotlin.math.abs(upA - upB) else 0
    return when (removed) {
        0 -> word
        1 -> word + if (Lang.spanish) ", con una generación de diferencia" else " once removed"
        2 -> word + if (Lang.spanish) ", con dos generaciones de diferencia" else " twice removed"
        else -> word + if (Lang.spanish) ", con $removed generaciones de diferencia" else " $removed times removed"
    }
}

/** "Marta is Ana's second cousin", or the nearest the tree can say. */
fun relationText(r: RelationItem?, a: RelativeItem, b: RelativeItem): String {
    val an = fullName(a)
    val bn = fullName(b)
    if (r == null) return tr("{a} and {b} aren't linked in this tree yet.", "a" to an, "b" to bn)
    val via = r.via
    return when (r.kind) {
        "partner" -> tr("{b} is {a}'s partner", "a" to an, "b" to bn)
        "partner_of_relative" -> bloodWord(r.upA.toInt(), r.upB.toInt(), via?.sex.orEmpty())?.let { tr("{b} is the partner of {via}, {a}'s {word}", "a" to an, "b" to bn, "via" to (via?.let(::fullName) ?: "?"), "word" to it) }
            ?: tr("{b} is the partner of {via}, a relative of {a}", "a" to an, "b" to bn, "via" to (via?.let(::fullName) ?: "?"))
        "relative_of_partner" -> bloodWord(r.upA.toInt(), r.upB.toInt(), b.sex)?.let { tr("{b} is the {word} of {via}, {a}'s partner", "a" to an, "b" to bn, "via" to (via?.let(::fullName) ?: "?"), "word" to it) }
            ?: tr("{b} is a relative of {via}, {a}'s partner", "a" to an, "b" to bn, "via" to (via?.let(::fullName) ?: "?"))
        else -> bloodWord(r.upA.toInt(), r.upB.toInt(), b.sex)?.let { tr("{b} is {a}'s {word}", "a" to an, "b" to bn, "word" to it) }
            ?: tr("{a} and {b} are related through {name}, {n} generations back", "a" to an, "b" to bn, "name" to (r.common.firstOrNull()?.let(::fullName) ?: "?"), "n" to maxOf(r.upA, r.upB))
    }
}

@Composable
fun RelationDialog(env: Env, list: ListItem, a: String, b: String, onClose: () -> Unit, onOpen: (String) -> Unit) {
    val node = env.node
    val pa = remember(a) { runCatching { node.relative(list.id, a) }.getOrNull() }
    val pb = remember(b) { runCatching { node.relative(list.id, b) }.getOrNull() }
    val r = remember(a, b, env.version) { runCatching { node.relation(list.id, a, b) }.getOrNull() }
    if (pa == null || pb == null) { onClose(); return }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(tr("How they are related")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(relationText(r, pa, pb), style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("relationText"))
                if (r != null && r.common.isNotEmpty() && r.upA > 0u && r.upB > 0u) Text(tr("Shared ancestors: {names}", "names" to r.common.joinToString(" & ") { fullName(it) }),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (r != null && r.path.size > 2) {
                    Text(tr("The way through the tree:"), style = MaterialTheme.typography.bodySmall)
                    for (p in r.path) PersonRow(p, null) { onOpen(p.id) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(tr("Close")) } },
    )
}

// ---- photos (U-R24) ---------------------------------------------------------------------------

/** Who in the tree has a photo, and how to get its bytes (off the main thread). `version` reloads after a change. */
class Photos(val ids: Set<String>, val version: Int, val load: (String) -> ByteArray?)

val LocalPhotos = androidx.compose.runtime.staticCompositionLocalOf<Photos?> { null }

/** A person's photo in a circle of a fixed size (rule 190: the person icon holds the place until it loads). */
@Composable
fun PersonAvatar(p: RelativeItem, size: androidx.compose.ui.unit.Dp) {
    val photos = LocalPhotos.current
    val decode = LocalImageDecoder.current
    val has = photos != null && decode != null && p.id in photos.ids
    val img by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, p.id, has, photos?.version) {
        value = if (has) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { photos!!.load(p.id)?.let { decode!!(it) } } else null
    }
    Box(Modifier.size(size).clip(androidx.compose.foundation.shape.CircleShape).background(MaterialTheme.colorScheme.surfaceVariant).testTag("avatar"),
        contentAlignment = Alignment.Center) {
        val shown = img
        if (shown != null) androidx.compose.foundation.Image(shown, null, Modifier.fillMaxSize().testTag("photo"), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        else Icon(Ic.Person, null, Modifier.size(size * 0.6f), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The person page's photo: tap it to add, change or remove one. Shown only where a photo can be picked. */
@Composable
fun PhotoHeader(env: Env, list: ListItem, p: RelativeItem, say: (String) -> Unit, undoable: (String, () -> Unit) -> Unit) {
    val pick = env.onPickImage ?: return
    val has = LocalPhotos.current?.ids?.contains(p.id) == true
    var menu by remember { mutableStateOf(false) }
    fun choose() = pick { bytes ->
        runCatching { env.node.setRelativePhoto(list.id, p.id, bytes) }.fold({ env.changed() }, { say(userError(it, tr("Couldn't save. Try again."))) })
    }
    Box(Modifier.padding(start = 20.dp, top = 4.dp, bottom = 8.dp)) {
        Box(Modifier.clip(androidx.compose.foundation.shape.CircleShape).clickable(role = androidx.compose.ui.semantics.Role.Button,
            onClickLabel = if (has) tr("Change the photo") else tr("Add a photo")) { if (has) menu = true else choose() }.testTag("photoButton")) {
            PersonAvatar(p, 72.dp)
        }
        if (!has) Text(tr("Add a photo"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.align(Alignment.CenterStart).padding(start = 84.dp))
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem(text = { Text(tr("Change the photo")) }, onClick = { menu = false; choose() }, modifier = Modifier.testTag("photoChange"))
            DropdownMenuItem(text = { Text(tr("Remove the photo")) }, onClick = {
                menu = false
                val old = runCatching { env.node.relativePhoto(list.id, p.id) }.getOrNull()
                runCatching { env.node.setRelativePhoto(list.id, p.id, null) }
                env.changed()
                if (old != null) undoable(tr("Photo removed")) { env.node.setRelativePhoto(list.id, p.id, old) }
            }, modifier = Modifier.testTag("photoRemove"))
        }
    }
}
