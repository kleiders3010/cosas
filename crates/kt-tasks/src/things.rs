//! Cosas: a household's things, shared by everyone who lives there (the inventory domain on top of a list document,
//! where Raíces had its tree).
//!
//! Schema (root maps of the document):
//! - `meta`: `name` (the home)
//! - `place`: place id -> map { `name`, `in` (the place it is inside, "" = top), `created`, `gone` (ms; 0 = here) }
//!   Places nest: House > Garage > Shelf 2 > Box 3. A box is a place (it gets a QR label).
//! - `thing`: thing id -> map { `name`, `in` (its place id, "" = not said), `qty` (>= 1), `value` (cents, 0 = not
//!   said), `cur` (ISO code, "" = the home's), `bought`, `warranty` (dates "YYYY-MM-DD" or ""), `serial`, `notes`,
//!   `tags` (one per line), `lent` (to whom, "" = at home), `lentOn` (date), `photo` (an encrypted blob's reference),
//!   `created`, `edited` (ms), `gone` }
//!
//! Every field is its own plain value, written only when it changed: two people editing different fields of one thing
//! both keep theirs. Things and places are marked gone, never removed, so Undo and backups can bring them back.

use std::collections::{BTreeMap, BTreeSet};

use loro::{LoroDoc, LoroMap, LoroValue, ValueOrContainer};
use rand::RngCore;

use crate::{loro, Error, Result};

pub const MAX_NAME: usize = 200;
pub const MAX_TEXT: usize = 20_000;
pub const MAX_THINGS: usize = 50_000;
pub const MAX_PLACES: usize = 5_000;
pub const MAX_QTY: i64 = 1_000_000;
/// 100 billion in any currency, in cents (U-C8: 10 million was a car in pesos).
pub const MAX_VALUE: i64 = 10_000_000_000_000;
/// Places inside places, at most this deep (a loop can never be made).
pub const MAX_DEPTH: usize = 12;

pub fn our_id(id: &str) -> bool {
    id.len() == 16 && id.bytes().all(|b| b.is_ascii_hexdigit())
}

fn new_id() -> String {
    let mut b = [0u8; 8];
    rand::thread_rng().fill_bytes(&mut b);
    hex::encode(b)
}

fn s(m: &LoroMap, k: &str) -> String {
    match m.get(k) {
        Some(ValueOrContainer::Value(LoroValue::String(v))) => v.to_string(),
        _ => String::new(),
    }
}

fn i(m: &LoroMap, k: &str) -> i64 {
    match m.get(k) {
        Some(ValueOrContainer::Value(LoroValue::I64(v))) => v,
        Some(ValueOrContainer::Value(LoroValue::Double(v))) if v.is_finite() && v.abs() < 9e18 => v as i64,
        _ => 0,
    }
}

fn child(doc: &LoroDoc, root: &str, id: &str) -> Option<LoroMap> {
    match doc.get_map(root).get(id) {
        Some(ValueOrContainer::Container(loro::Container::Map(m))) => Some(m),
        _ => None,
    }
}

fn children(doc: &LoroDoc, root: &str) -> Vec<(String, LoroMap)> {
    let mut v = Vec::new();
    doc.get_map(root).for_each(|k, x| {
        if let ValueOrContainer::Container(loro::Container::Map(m)) = x {
            if our_id(k) {
                v.push((k.to_string(), m));
            }
        }
    });
    v
}

/// One line of text: control characters go, spaces collapse, at most `max` characters.
pub fn clean_line(t: &str, max: usize) -> String {
    t.chars().map(|c| if c.is_control() { ' ' } else { c }).collect::<String>().split_whitespace().collect::<Vec<_>>().join(" ").chars().take(max).collect()
}

/// Free text: line breaks stay, other control characters go, the end is trimmed.
pub fn clean_text(t: &str, max: usize) -> String {
    t.replace("\r\n", "\n").chars().filter(|c| *c == '\n' || !c.is_control()).collect::<String>().trim_end().chars().take(max).collect()
}

/// "2024-03-05" kept as is; anything else becomes "".
pub fn clean_date(d: &str) -> String {
    let d = d.trim();
    let ok = d.len() == 10 && d.as_bytes()[4] == b'-' && d.as_bytes()[7] == b'-' && d.chars().enumerate().all(|(n, c)| n == 4 || n == 7 || c.is_ascii_digit());
    let m: u32 = d.get(5..7).and_then(|x| x.parse().ok()).unwrap_or(0);
    let day: u32 = d.get(8..10).and_then(|x| x.parse().ok()).unwrap_or(0);
    if ok && (1..=12).contains(&m) && (1..=31).contains(&day) { d.to_string() } else { String::new() }
}

/// Accent- and case-blind text for search and "same name" checks.
pub fn fold(t: &str) -> String {
    use unicode_normalization::UnicodeNormalization;
    t.nfd().filter(|c| !unicode_normalization::char::is_combining_mark(*c)).collect::<String>().to_lowercase().split_whitespace().collect::<Vec<_>>().join(" ")
}

fn set_str(m: &LoroMap, k: &str, v: &str) -> Result<()> {
    if s(m, k) != v {
        m.insert(k, v).map_err(loro)?;
    }
    Ok(())
}

fn set_int(m: &LoroMap, k: &str, v: i64) -> Result<()> {
    if i(m, k) != v || m.get(k).is_none() {
        m.insert(k, v).map_err(loro)?;
    }
    Ok(())
}

// ---------- places ----------

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Place {
    pub id: String,
    pub name: String,
    /// The place it is inside ("" = top).
    pub inside: String,
}

/// The places here, by name.
pub fn places(doc: &LoroDoc) -> Vec<Place> {
    let mut v: Vec<Place> = children(doc, "place").into_iter().filter(|(_, m)| i(m, "gone") == 0).map(|(id, m)| Place { id, name: s(&m, "name"), inside: s(&m, "in") }).collect();
    v.sort_by(|a, b| (fold(&a.name), &a.id).cmp(&(fold(&b.name), &b.id)));
    v
}

/// The places a place is inside, outermost first, ending with itself; stops on a missing or gone place and never loops.
pub fn place_chain(all: &[Place], id: &str) -> Vec<Place> {
    let by: BTreeMap<&str, &Place> = all.iter().map(|p| (p.id.as_str(), p)).collect();
    let mut out = Vec::new();
    let mut seen = BTreeSet::new();
    let mut cur = id;
    while let Some(p) = by.get(cur) {
        if !seen.insert(cur) || out.len() > MAX_DEPTH {
            break;
        }
        out.push((*p).clone());
        cur = &p.inside;
    }
    out.reverse();
    out
}

/// "House › Garage › Box 3".
pub fn place_path(all: &[Place], id: &str) -> String {
    place_chain(all, id).iter().map(|p| p.name.as_str()).collect::<Vec<_>>().join(" › ")
}

/// Is `inner` inside `outer` (or the same)?
pub fn is_within(all: &[Place], inner: &str, outer: &str) -> bool {
    place_chain(all, inner).iter().any(|p| p.id == outer)
}

/// Add (`id` None) or change a place. `inside` = "" (top) or another place. Errors: "name", "loop" (a place inside
/// itself), "too deep".
pub fn set_place(doc: &LoroDoc, id: Option<&str>, name: &str, inside: &str, now_ms: u64) -> Result<String> {
    let name = clean_line(name, MAX_NAME);
    if name.is_empty() {
        return Err(Error::Invalid("name".into()));
    }
    let all = places(doc);
    if !inside.is_empty() {
        if !all.iter().any(|p| p.id == inside) {
            return Err(Error::NotFound);
        }
        if let Some(me) = id {
            if is_within(&all, inside, me) {
                return Err(Error::Invalid("loop".into()));
            }
        }
        if place_chain(&all, inside).len() >= MAX_DEPTH {
            return Err(Error::Invalid("too deep".into()));
        }
    }
    let id = match id {
        Some(x) => x.to_string(),
        None => {
            if all.len() >= MAX_PLACES {
                return Err(Error::Invalid("too many places".into()));
            }
            let x = new_id();
            let m = doc.get_map("place").insert_container(&x, LoroMap::new()).map_err(loro)?;
            m.insert("created", now_ms as i64).map_err(loro)?;
            x
        }
    };
    let m = child(doc, "place", &id).ok_or(Error::NotFound)?;
    set_str(&m, "name", &name)?;
    set_str(&m, "in", inside)?;
    doc.commit();
    Ok(id)
}

/// Delete a place: what was in it (things and places) moves to the place it was in. Returns what moved, for Undo
/// ([`undo_delete_place`]).
pub fn delete_place(doc: &LoroDoc, id: &str, now_ms: u64) -> Result<Vec<String>> {
    let m = child(doc, "place", id).ok_or(Error::NotFound)?;
    let up = s(&m, "in");
    let mut moved = Vec::new();
    for (root, _) in [("thing", ()), ("place", ())] {
        for (cid, cm) in children(doc, root) {
            if i(&cm, "gone") == 0 && s(&cm, "in") == id {
                cm.insert("in", up.as_str()).map_err(loro)?;
                moved.push(format!("{root}:{cid}"));
            }
        }
    }
    m.insert("gone", now_ms.max(1) as i64).map_err(loro)?;
    // what moved up is kept on the place, so "Put back" from Recently deleted, long after the Undo is gone, brings
    // its contents back too (U-C14, 2026-11-30: it came back empty)
    m.insert("moved", moved.join(",").as_str()).map_err(loro)?;
    doc.commit();
    Ok(moved)
}

/// Bring a deleted place back. `moved` = what the delete moved up (the Undo right after); empty = what the place
/// kept, and only what is still where the delete put it (something moved since stays where it was put).
pub fn undo_delete_place(doc: &LoroDoc, id: &str, moved: &[String]) -> Result<()> {
    let m = child(doc, "place", id).ok_or(Error::NotFound)?;
    m.insert("gone", 0i64).map_err(loro)?;
    let up = s(&m, "in");
    let kept: Vec<String> = s(&m, "moved").split(',').filter(|x| !x.is_empty()).map(str::to_string).collect();
    let (list, check) = if moved.is_empty() { (kept, true) } else { (moved.to_vec(), false) };
    for x in &list {
        if let Some((root, cid)) = x.split_once(':') {
            if let Some(cm) = child(doc, root, cid) {
                if !check || (s(&cm, "in") == up && i(&cm, "gone") == 0) {
                    cm.insert("in", id).map_err(loro)?;
                }
            }
        }
    }
    m.insert("moved", "").map_err(loro)?;
    doc.commit();
    Ok(())
}

// ---------- things ----------

#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct Draft {
    pub name: String,
    pub place: String,
    pub qty: i64,
    pub value: i64,
    pub cur: String,
    pub bought: String,
    pub warranty: String,
    pub serial: String,
    pub notes: String,
    pub tags: Vec<String>,
}

#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct Thing {
    pub id: String,
    pub name: String,
    pub place: String,
    pub qty: i64,
    pub value: i64,
    pub cur: String,
    pub bought: String,
    pub warranty: String,
    pub serial: String,
    pub notes: String,
    pub tags: Vec<String>,
    pub lent: String,
    pub lent_on: String,
    pub photo: bool,
    pub created: i64,
    pub edited: i64,
}

fn read_thing(id: String, m: &LoroMap) -> Option<Thing> {
    if i(m, "gone") != 0 {
        return None;
    }
    Some(Thing {
        name: s(m, "name"),
        place: s(m, "in"),
        qty: i(m, "qty").max(1),
        value: i(m, "value").clamp(0, MAX_VALUE),
        cur: s(m, "cur"),
        bought: s(m, "bought"),
        warranty: s(m, "warranty"),
        serial: s(m, "serial"),
        notes: s(m, "notes"),
        tags: s(m, "tags").lines().map(str::to_string).filter(|t| !t.is_empty()).collect(),
        lent: s(m, "lent"),
        lent_on: s(m, "lentOn"),
        photo: !s(m, "photo").is_empty(),
        created: i(m, "created"),
        edited: i(m, "edited"),
        id,
    })
}

/// The things here, by name.
pub fn things(doc: &LoroDoc) -> Vec<Thing> {
    let mut v: Vec<Thing> = children(doc, "thing").into_iter().filter_map(|(id, m)| read_thing(id, &m)).collect();
    v.sort_by(|a, b| (fold(&a.name), &a.id).cmp(&(fold(&b.name), &b.id)));
    v.truncate(MAX_THINGS);
    v
}

pub fn thing(doc: &LoroDoc, id: &str) -> Option<Thing> {
    child(doc, "thing", id).and_then(|m| read_thing(id.to_string(), &m))
}

/// Tags as kept: one line each, folded duplicates out, at most 20 of 40 characters.
pub fn clean_tags<S: AsRef<str>>(v: &[S]) -> Vec<String> {
    let mut seen = BTreeSet::new();
    v.iter().map(|t| clean_line(t.as_ref(), 40)).filter(|t| !t.is_empty() && seen.insert(fold(t))).take(20).collect()
}

/// Add (`id` None) or change a thing. Errors: "name", "place" (not found), "too many things".
pub fn set_thing(doc: &LoroDoc, id: Option<&str>, d: &Draft, now_ms: u64) -> Result<String> {
    let name = clean_line(&d.name, MAX_NAME);
    if name.is_empty() {
        return Err(Error::Invalid("name".into()));
    }
    if !d.place.is_empty() && !places(doc).iter().any(|p| p.id == d.place) {
        return Err(Error::Invalid("place".into()));
    }
    let id = match id {
        Some(x) => x.to_string(),
        None => {
            if children(doc, "thing").len() >= MAX_THINGS {
                return Err(Error::Invalid("too many things".into()));
            }
            let x = new_id();
            let m = doc.get_map("thing").insert_container(&x, LoroMap::new()).map_err(loro)?;
            m.insert("created", now_ms as i64).map_err(loro)?;
            x
        }
    };
    let m = child(doc, "thing", &id).ok_or(Error::NotFound)?;
    set_str(&m, "name", &name)?;
    set_str(&m, "in", &d.place)?;
    set_int(&m, "qty", d.qty.clamp(1, MAX_QTY))?;
    set_int(&m, "value", d.value.clamp(0, MAX_VALUE))?;
    set_str(&m, "cur", &clean_line(&d.cur, 3).to_ascii_uppercase())?;
    set_str(&m, "bought", &clean_date(&d.bought))?;
    set_str(&m, "warranty", &clean_date(&d.warranty))?;
    set_str(&m, "serial", &clean_line(&d.serial, MAX_NAME))?;
    set_str(&m, "notes", &clean_text(&d.notes, MAX_TEXT))?;
    set_str(&m, "tags", &clean_tags(&d.tags).join("\n"))?;
    m.insert("edited", now_ms as i64).map_err(loro)?;
    doc.commit();
    Ok(id)
}

/// Move a thing to another place ("" = not said): one field, so it never undoes someone else's edit.
pub fn move_thing(doc: &LoroDoc, id: &str, place: &str) -> Result<()> {
    if !place.is_empty() && !places(doc).iter().any(|p| p.id == place) {
        return Err(Error::Invalid("place".into()));
    }
    let m = child(doc, "thing", id).ok_or(Error::NotFound)?;
    set_str(&m, "in", place)?;
    doc.commit();
    Ok(())
}

/// Delete a thing (kept marked gone); `undo` brings it back.
pub fn delete_thing(doc: &LoroDoc, id: &str, now_ms: u64, undo: bool) -> Result<()> {
    let m = child(doc, "thing", id).ok_or(Error::NotFound)?;
    m.insert("gone", if undo { 0 } else { now_ms.max(1) as i64 }).map_err(loro)?;
    doc.commit();
    Ok(())
}

/// Lent to someone (`to` non-empty, on `day`), or back home (`to` = "").
pub fn lend(doc: &LoroDoc, id: &str, to: &str, day: &str) -> Result<()> {
    let m = child(doc, "thing", id).ok_or(Error::NotFound)?;
    let to = clean_line(to, MAX_NAME);
    set_str(&m, "lent", &to)?;
    set_str(&m, "lentOn", if to.is_empty() { "" } else { day })?;
    doc.commit();
    Ok(())
}

// ---------- finding and adding up ----------

/// Things whose name, tags, serial, notes, lender or place path hold every word of `query` (accents and case
/// ignored); with `place`, only things in it or in places inside it.
pub fn search(all: &[Thing], places: &[Place], query: &str, place: &str) -> Vec<Thing> {
    let words: Vec<String> = fold(query).split(' ').filter(|w| !w.is_empty()).map(str::to_string).collect();
    all.iter()
        .filter(|t| place.is_empty() || (!t.place.is_empty() && is_within(places, &t.place, place)))
        .filter(|t| {
            if words.is_empty() {
                return true;
            }
            let hay = fold(&format!("{} {} {} {} {} {}", t.name, t.tags.join(" "), t.serial, t.notes, t.lent, place_path(places, &t.place)));
            words.iter().all(|w| hay.contains(w.as_str()))
        })
        .cloned()
        .collect()
}

/// Things whose warranty ends between `today` and `days` later, soonest first.
pub fn warranty_soon(all: &[Thing], today: &str, until: &str) -> Vec<Thing> {
    let mut v: Vec<Thing> = all.iter().filter(|t| !t.warranty.is_empty() && t.warranty.as_str() >= today && t.warranty.as_str() <= until).cloned().collect();
    v.sort_by(|a, b| a.warranty.cmp(&b.warranty));
    v
}

/// What the things are worth, per top place ("" = no place) and currency: value × quantity.
pub fn totals(all: &[Thing], places: &[Place], home_cur: &str) -> BTreeMap<(String, String), i64> {
    let mut out = BTreeMap::new();
    for t in all.iter().filter(|t| t.value > 0) {
        let top = place_chain(places, &t.place).first().map(|p| p.id.clone()).unwrap_or_default();
        let cur = if t.cur.is_empty() { home_cur.to_string() } else { t.cur.clone() };
        *out.entry((top, cur)).or_insert(0) += t.value.saturating_mul(t.qty).min(MAX_VALUE * 1000);
    }
    out
}

/// A thing with this name already here (accents, case and spaces ignored), other than `except`.
pub fn same_name<'a>(all: &'a [Thing], name: &str, except: &str) -> Option<&'a Thing> {
    let f = fold(name);
    if f.is_empty() {
        return None;
    }
    all.iter().find(|t| t.id != except && fold(&t.name) == f)
}

// ---------- photos ----------

pub fn photo_of(doc: &LoroDoc, id: &str) -> Option<kt_engine::blobs::BlobRef> {
    child(doc, "thing", id).and_then(|m| kt_engine::blobs::BlobRef::parse(&s(&m, "photo")).ok())
}

/// Set (Some) or remove (None) a thing's one photo.
pub fn set_photo(doc: &LoroDoc, id: &str, photo: Option<&kt_engine::blobs::BlobRef>) -> Result<()> {
    let m = child(doc, "thing", id).ok_or(Error::NotFound)?;
    match photo {
        Some(r) => m.insert("photo", r.encode().as_str()).map_err(loro)?,
        None => m.delete("photo").map_err(loro)?,
    }
    doc.commit();
    Ok(())
}

/// Every thing with a photo (the gone ones too: Undo brings them back with it): id -> blob reference.
pub fn photos(doc: &LoroDoc) -> BTreeMap<String, kt_engine::blobs::BlobRef> {
    children(doc, "thing").into_iter().filter_map(|(id, m)| kt_engine::blobs::BlobRef::parse(&s(&m, "photo")).ok().map(|r| (id, r))).collect()
}

/// Who wrote what is not shown in an inventory: nothing to keep across a rebuild.
pub fn kept_authors(_before: &LoroDoc, _prior: &kt_engine::replica::Authors) -> Vec<u8> {
    Vec::new()
}

/// The places and things deleted, newest first (for "Recently deleted"): (kind "place"/"thing", id, name, when).
pub fn gone(doc: &LoroDoc) -> Vec<(String, String, String, i64)> {
    let mut v: Vec<(String, String, String, i64)> = ["place", "thing"]
        .iter()
        .flat_map(|root| children(doc, root).into_iter().filter(|(_, m)| i(m, "gone") != 0).map(move |(id, m)| (root.to_string(), id, s(&m, "name"), i(&m, "gone"))))
        .collect();
    v.sort_by(|a, b| b.3.cmp(&a.3));
    v
}

// ---------- JSON backup ----------

fn place_json(p: &Place) -> serde_json::Value {
    serde_json::json!({"id": p.id, "name": p.name, "in": p.inside})
}

fn thing_json(t: &Thing) -> serde_json::Value {
    serde_json::json!({"id": t.id, "name": t.name, "in": t.place, "qty": t.qty, "value": t.value, "cur": t.cur, "bought": t.bought,
        "warranty": t.warranty, "serial": t.serial, "notes": t.notes, "tags": t.tags, "lent": t.lent, "lentOn": t.lent_on,
        "created": t.created, "edited": t.edited})
}

/// The whole home as JSON: `{"app":"cosas","v":1,"places":[...],"things":[...]}` (photos are not in it).
pub fn export_json(doc: &LoroDoc) -> String {
    let ps: Vec<serde_json::Value> = places(doc).iter().map(place_json).collect();
    let ts: Vec<serde_json::Value> = things(doc).iter().map(thing_json).collect();
    serde_json::to_string_pretty(&serde_json::json!({"app": "cosas", "v": 1, "places": ps, "things": ts})).unwrap_or_default()
}

#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct Imported {
    pub added: usize,
    /// Already here (same id): left as they are.
    pub same: usize,
    pub skipped: usize,
    pub places: usize,
    /// What was added, for Undo.
    pub thing_ids: Vec<String>,
    pub place_ids: Vec<String>,
}

/// What a file would bring in.
#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct Peek {
    pub things: usize,
    pub places: usize,
    pub new_things: usize,
}

fn parse_backup(json: &str) -> Result<serde_json::Value> {
    let bad = || Error::Invalid("not a Cosas file".into());
    let v: serde_json::Value = serde_json::from_str(json).map_err(|_| bad())?;
    if v.get("app").and_then(|a| a.as_str()) != Some("cosas") || !v.get("things").is_some_and(|t| t.is_array()) {
        return Err(bad());
    }
    Ok(v)
}

fn arr<'a>(v: &'a serde_json::Value, k: &str) -> &'a [serde_json::Value] {
    v.get(k).and_then(|e| e.as_array()).map(|a| a.as_slice()).unwrap_or(&[])
}

/// Add the places and things of a Cosas backup; ones whose id is already here are left alone (a second import of the
/// same file adds nothing). A place whose parent is not in the file or here goes to the top; a thing whose place is
/// missing keeps no place. Loops in the file are cut.
pub fn import_json(doc: &LoroDoc, json: &str, now_ms: u64) -> Result<Imported> {
    let v = parse_backup(json)?;
    let st = |x: &serde_json::Value, k: &str| x.get(k).and_then(|y| y.as_str()).unwrap_or("").to_string();
    let here_p: BTreeSet<String> = children(doc, "place").into_iter().map(|(k, _)| k).collect();
    let here_t: BTreeSet<String> = children(doc, "thing").into_iter().map(|(k, _)| k).collect();
    let mut r = Imported::default();
    let mut new_places: Vec<(String, String, String)> = Vec::new();
    for x in arr(&v, "places").iter().take(MAX_PLACES) {
        let id = st(x, "id").to_ascii_lowercase();
        let name = clean_line(&st(x, "name"), MAX_NAME);
        if !our_id(&id) || here_p.contains(&id) || name.is_empty() || new_places.iter().any(|p| p.0 == id) {
            continue;
        }
        new_places.push((id, name, st(x, "in").to_ascii_lowercase()));
    }
    let known: BTreeSet<String> = here_p.iter().cloned().chain(new_places.iter().map(|p| p.0.clone())).collect();
    for (id, name, inside) in &new_places {
        let m = doc.get_map("place").insert_container(id, LoroMap::new()).map_err(loro)?;
        m.insert("name", name.as_str()).map_err(loro)?;
        m.insert("in", if known.contains(inside) && inside != id { inside.as_str() } else { "" }).map_err(loro)?;
        m.insert("created", now_ms as i64).map_err(loro)?;
        r.place_ids.push(id.clone());
        r.places += 1;
    }
    // cut loops and too-deep chains the file may hold
    let all = places(doc);
    for id in &r.place_ids {
        let chain = place_chain(&all, id);
        let top_ok = chain.first().is_some_and(|p| p.inside.is_empty());
        if !top_ok || chain.len() > MAX_DEPTH {
            if let Some(m) = child(doc, "place", id) {
                m.insert("in", "").map_err(loro)?;
            }
        }
    }
    let all = places(doc);
    for x in arr(&v, "things").iter().take(MAX_THINGS) {
        let id = st(x, "id").to_ascii_lowercase();
        if our_id(&id) && here_t.contains(&id) {
            r.same += 1;
            continue;
        }
        if clean_line(&st(x, "name"), MAX_NAME).is_empty() || children(doc, "thing").len() >= MAX_THINGS {
            r.skipped += 1;
            continue;
        }
        let place = st(x, "in").to_ascii_lowercase();
        let tags: Vec<String> = x.get("tags").and_then(|t| t.as_array()).map(|a| a.iter().filter_map(|t| t.as_str().map(str::to_string)).collect()).unwrap_or_default();
        let num = |k: &str| x.get(k).and_then(|y| y.as_i64()).unwrap_or(0);
        let d = Draft { name: st(x, "name"), place: if all.iter().any(|p| p.id == place) { place } else { String::new() }, qty: num("qty"), value: num("value"),
            cur: st(x, "cur"), bought: st(x, "bought"), warranty: st(x, "warranty"), serial: st(x, "serial"), notes: st(x, "notes"), tags };
        let id = if our_id(&id) { id } else { new_id() };
        doc.get_map("thing").insert_container(&id, LoroMap::new()).map_err(loro)?;
        let created = x.get("created").and_then(|y| y.as_i64()).filter(|c| *c > 0).unwrap_or(now_ms as i64);
        set_thing(doc, Some(&id), &d, now_ms)?;
        let m = child(doc, "thing", &id).ok_or(Error::NotFound)?;
        m.insert("created", created).map_err(loro)?;
        m.insert("edited", x.get("edited").and_then(|y| y.as_i64()).unwrap_or(created).max(created)).map_err(loro)?;
        let lent = clean_line(&st(x, "lent"), MAX_NAME);
        if !lent.is_empty() {
            lend(doc, &id, &lent, &clean_date(&st(x, "lentOn")))?;
        }
        r.thing_ids.push(id);
        r.added += 1;
    }
    doc.commit();
    Ok(r)
}

pub fn peek_json(doc: &LoroDoc, json: &str) -> Result<Peek> {
    let v = parse_backup(json)?;
    let here: BTreeSet<String> = children(doc, "thing").into_iter().map(|(k, _)| k).collect();
    let ts = arr(&v, "things");
    let new_things = ts.iter().filter(|x| !here.contains(&x.get("id").and_then(|y| y.as_str()).unwrap_or("").to_ascii_lowercase())).count();
    Ok(Peek { things: ts.len(), places: arr(&v, "places").len(), new_things })
}

/// Take back an import: what it added is marked gone.
pub fn undo_import(doc: &LoroDoc, things: &[String], places: &[String], now_ms: u64) -> Result<()> {
    for (root, ids) in [("thing", things), ("place", places)] {
        for id in ids {
            if let Some(m) = child(doc, root, id) {
                m.insert("gone", now_ms.max(1) as i64).map_err(loro)?;
            }
        }
    }
    doc.commit();
    Ok(())
}

// ---------- CSV (insurance list) ----------

fn csv_cell(t: &str, sep: char) -> String {
    // a cell starting with = + - @ would run as a formula in a spreadsheet
    let t = if t.starts_with(['=', '+', '-', '@', '\t', '\r']) { format!("'{t}") } else { t.to_string() };
    if t.contains([sep, '"', '\n', '\r']) { format!("\"{}\"", t.replace('"', "\"\"")) } else { t }
}

/// Every thing as CSV (never photos): name, place path, quantity, value each, currency, bought, warranty, serial,
/// tags, lent to, notes. `head` = the column names in the user's language. `semicolon`: ";" between cells and a
/// decimal comma, what Excel set to Spanish (and most of Europe and Latin America) reads as columns (U-C4).
pub fn export_csv(doc: &LoroDoc, head: &[&str], home_cur: &str, semicolon: bool) -> String {
    let (sep, dec) = if semicolon { (';', ',') } else { (',', '.') };
    let ps = places(doc);
    let mut out = head.iter().map(|h| csv_cell(h, sep)).collect::<Vec<_>>().join(&sep.to_string());
    out.push('\n');
    for t in things(doc) {
        let value = if t.value > 0 { format!("{}{dec}{:02}", t.value / 100, t.value % 100) } else { String::new() };
        let cur = if t.cur.is_empty() && t.value > 0 { home_cur.to_string() } else { t.cur.clone() };
        let row = [t.name.clone(), place_path(&ps, &t.place), t.qty.to_string(), value, cur, t.bought.clone(), t.warranty.clone(), t.serial.clone(), t.tags.join("; "), t.lent.clone(), t.notes.clone()];
        out.push_str(&row.iter().map(|c| csv_cell(c, sep)).collect::<Vec<_>>().join(&sep.to_string()));
        out.push('\n');
    }
    out
}

/// The CSV's column names in English and Spanish, in export order (`csvHead()` in the app); the import finds
/// columns by these names, so a sheet with columns moved, removed or added still reads.
const CSV_HEADS: [[&str; 2]; 11] = [
    ["name", "nombre"], ["place", "lugar"], ["how many", "cuantos"], ["value each", "valor de cada uno"], ["currency", "moneda"],
    ["bought", "comprado"], ["warranty until", "garantia hasta"], ["serial number", "numero de serie"], ["tags", "etiquetas"],
    ["lent to", "prestado a"], ["notes", "notas"],
];

/// Cells of a CSV text: quotes, doubled quotes and line breaks inside quotes, `sep` between cells.
fn csv_rows(text: &str, sep: char) -> Vec<Vec<String>> {
    let mut rows = Vec::new();
    let (mut row, mut cell, mut quoted, mut chars) = (Vec::new(), String::new(), false, text.chars().peekable());
    while let Some(c) = chars.next() {
        match c {
            '"' if quoted && chars.peek() == Some(&'"') => { cell.push('"'); chars.next(); }
            '"' if quoted => quoted = false,
            '"' if cell.is_empty() => quoted = true,
            c if c == sep && !quoted => row.push(std::mem::take(&mut cell)),
            '\r' if !quoted => {}
            '\n' if !quoted => { row.push(std::mem::take(&mut cell)); rows.push(std::mem::take(&mut row)); }
            c => cell.push(c),
        }
        if rows.len() > MAX_THINGS + 1 {
            break;
        }
    }
    if !cell.is_empty() || !row.is_empty() {
        row.push(cell);
        rows.push(row);
    }
    rows.retain(|r| r.iter().any(|c| !c.trim().is_empty()));
    rows
}

/// "12,50" / "1.234,50" (decimal comma) or "12.50" / "1,234.50" -> cents; anything else 0.
fn csv_money(t: &str, dec: char) -> i64 {
    let t: String = t.chars().filter(|c| !c.is_whitespace() && *c != '$' && *c != '€').collect();
    let thousands = if dec == ',' { '.' } else { ',' };
    let t = t.replace(thousands, "");
    let (whole, frac) = t.split_once(dec).unwrap_or((&t, ""));
    if whole.is_empty() && frac.is_empty() || !whole.chars().all(|c| c.is_ascii_digit()) || !frac.chars().all(|c| c.is_ascii_digit()) || frac.len() > 2 {
        return 0;
    }
    let w: i64 = whole.parse().unwrap_or(0);
    let f: i64 = format!("{frac:0<2}").parse().unwrap_or(0);
    w.checked_mul(100).and_then(|x| x.checked_add(f)).unwrap_or(0)
}

/// A spreadsheet (Cosas's own CSV export, in either language) as a Cosas file for `peek_json` / `import_json`:
/// places come from the paths (reusing the home's places with the same path), and a row whose name and place are
/// already here counts as already here, so importing the same sheet twice adds nothing (U-C21, 2026-11-30).
pub fn csv_as_backup(doc: &LoroDoc, text: &str) -> Result<String> {
    let bad = || Error::Invalid("not a Cosas file".into());
    let text = text.trim_start_matches('\u{feff}');
    let first = text.lines().next().unwrap_or("");
    let sep = if first.matches(';').count() > first.matches(',').count() { ';' } else { ',' };
    let dec = if sep == ';' { ',' } else { '.' };
    let rows = csv_rows(text, sep);
    let head: Vec<String> = rows.first().ok_or_else(bad)?.iter().map(|h| fold(h)).collect();
    let col: Vec<Option<usize>> = CSV_HEADS.iter().map(|names| head.iter().position(|h| names.iter().any(|n| fold(n) == *h))).collect();
    if col[0].is_none() {
        return Err(bad());
    }
    let cell = |r: &[String], k: usize| -> String {
        let v = col[k].and_then(|i| r.get(i)).map(|c| c.trim().to_string()).unwrap_or_default();
        // the export put a ' before a cell that would run as a formula
        if v.starts_with('\'') && v[1..].starts_with(['=', '+', '-', '@']) { v[1..].to_string() } else { v }
    };
    let here = places(doc);
    let mut by_path: BTreeMap<String, String> = here.iter().map(|p| (fold(&place_path(&here, &p.id)), p.id.clone())).collect();
    let mut new_places: Vec<serde_json::Value> = Vec::new();
    let here_things: BTreeMap<(String, String), String> = things(doc).into_iter().map(|t| ((fold(&t.name), t.place.clone()), t.id)).collect();
    let mut out_things = Vec::new();
    for r in rows.iter().skip(1).take(MAX_THINGS) {
        let name = cell(r, 0);
        if name.is_empty() {
            continue;
        }
        // the place path "Garage › Box 3": each level found or made
        let mut inside = String::new();
        let mut path = String::new();
        for part in cell(r, 1).split('›').map(str::trim).filter(|p| !p.is_empty()).take(MAX_DEPTH) {
            path = if path.is_empty() { part.to_string() } else { format!("{path} › {part}") };
            let key = fold(&path);
            let id = match by_path.get(&key) {
                Some(id) => id.clone(),
                None => {
                    if by_path.len() >= MAX_PLACES {
                        break;
                    }
                    let id = new_id();
                    new_places.push(serde_json::json!({"id": id, "name": part, "in": inside}));
                    by_path.insert(key, id.clone());
                    id
                }
            };
            inside = id;
        }
        let qty = cell(r, 2).parse::<i64>().unwrap_or(1).max(1);
        let id = here_things.get(&(fold(&name), inside.clone())).cloned().unwrap_or_else(new_id);
        let tags: Vec<String> = cell(r, 8).split(';').map(str::trim).filter(|t| !t.is_empty()).map(str::to_string).collect();
        out_things.push(serde_json::json!({"id": id, "name": name, "in": inside, "qty": qty, "value": csv_money(&cell(r, 3), dec), "cur": cell(r, 4),
            "bought": clean_date(&cell(r, 5)), "warranty": clean_date(&cell(r, 6)), "serial": cell(r, 7), "tags": tags, "lent": cell(r, 9), "notes": cell(r, 10)}));
    }
    Ok(serde_json::json!({"app": "cosas", "v": 1, "places": new_places, "things": out_things}).to_string())
}

#[cfg(test)]
mod csv_import_tests {
    use super::*;

    #[test]
    fn a_sheet_exported_from_cosas_comes_back_in_either_language_once() {
        let a = LoroDoc::new();
        let g = set_place(&a, None, "Garage", "", 1).unwrap();
        let b = set_place(&a, None, "Caja 3", &g, 1).unwrap();
        let t = set_thing(&a, None, &Draft { name: "Taladro, \"Bosch\"".into(), place: b.clone(), qty: 2, value: 123_450, cur: "ARS".into(),
            warranty: "2027-01-02".into(), notes: "=SUM(A1)".into(), tags: vec!["herramientas".into(), "caro".into()], ..Default::default() }, 1).unwrap();
        lend(&a, &t, "Ana", "2026-11-01").unwrap();
        let es = ["Nombre", "Lugar", "Cuántos", "Valor de cada uno", "Moneda", "Comprado", "Garantía hasta", "Número de serie", "Etiquetas", "Prestado a", "Notas"];
        for (semicolon, head) in [(true, es), (false, ["Name", "Place", "How many", "Value each", "Currency", "Bought", "Warranty until", "Serial number", "Tags", "Lent to", "Notes"])] {
            let csv = format!("\u{feff}{}", export_csv(&a, &head, "EUR", semicolon));
            let c = LoroDoc::new();
            let json = csv_as_backup(&c, &csv).unwrap();
            let r = import_json(&c, &json, 5).unwrap();
            assert_eq!((r.added, r.places), (1, 2));
            let x = &things(&c)[0];
            assert_eq!((x.name.as_str(), x.qty, x.value, x.cur.as_str(), x.warranty.as_str(), x.notes.as_str(), x.lent.as_str()),
                ("Taladro, \"Bosch\"", 2, 123_450, "ARS", "2027-01-02", "=SUM(A1)", "Ana")); // pinned: every column comes back as it was
            let tags: BTreeSet<&str> = x.tags.iter().map(String::as_str).collect();
            assert_eq!(tags, BTreeSet::from(["caro", "herramientas"])); // pinned: tags come back
            assert_eq!(place_path(&places(&c), &x.place), "Garage › Caja 3");
            let again = import_json(&c, &csv_as_backup(&c, &csv).unwrap(), 6).unwrap();
            assert_eq!((again.added, again.places, again.same), (0, 0, 1)); // pinned: the same sheet twice adds nothing
        }
        assert!(csv_as_backup(&LoroDoc::new(), "a,b\n1,2\n").is_err()); // pinned: no Name column, not ours
    }

    #[test]
    fn money_reads_both_decimal_styles() {
        assert_eq!((csv_money("1.234,50", ','), csv_money("1,234.50", '.'), csv_money("12", ','), csv_money("abc", '.'), csv_money("1,5", ',')), (123_450, 123_450, 1200, 0, 150)); // pinned: comma or point
    }
}

#[cfg(test)]
mod backup_tests {
    use super::*;

    #[test]
    fn a_backup_comes_back_once_with_its_places_and_undo_takes_it_back() {
        let a = LoroDoc::new();
        let g = set_place(&a, None, "Garage", "", 1).unwrap();
        let b = set_place(&a, None, "Box", &g, 1).unwrap();
        let t = set_thing(&a, None, &Draft { name: "Drill".into(), place: b.clone(), qty: 2, value: 999, tags: vec!["tools".into()], ..Default::default() }, 1).unwrap();
        lend(&a, &t, "Ana", "2026-11-01").unwrap();
        let json = export_json(&a);
        let c = LoroDoc::new();
        assert_eq!(peek_json(&c, &json).unwrap(), Peek { things: 1, places: 2, new_things: 1 });
        let r = import_json(&c, &json, 5).unwrap();
        assert_eq!((r.added, r.places), (1, 2));
        let back = thing(&c, &t).unwrap();
        assert_eq!((back.place.as_str(), back.qty, back.value, back.lent.as_str()), (b.as_str(), 2, 999, "Ana")); // pinned: all of it comes back
        assert_eq!(place_path(&places(&c), &b), "Garage › Box");
        let again = import_json(&c, &json, 6).unwrap();
        assert_eq!((again.added, again.same), (0, 1)); // pinned: a second import adds nothing
        undo_import(&c, &r.thing_ids, &r.place_ids, 7).unwrap();
        assert!(things(&c).is_empty() && places(&c).is_empty());
        assert!(import_json(&c, "{\"app\":\"raices\",\"people\":[]}", 1).is_err()); // pinned: another app's file is refused
    }

    #[test]
    fn a_looping_file_is_cut_to_the_top() {
        let c = LoroDoc::new();
        let json = r#"{"app":"cosas","v":1,"places":[{"id":"aaaaaaaaaaaaaaaa","name":"A","in":"bbbbbbbbbbbbbbbb"},{"id":"bbbbbbbbbbbbbbbb","name":"B","in":"aaaaaaaaaaaaaaaa"}],"things":[]}"#;
        import_json(&c, json, 1).unwrap();
        let ps = places(&c);
        for p in &ps {
            assert!(place_chain(&ps, &p.id).first().unwrap().inside.is_empty()); // pinned: every chain ends at the top
        }
    }

    #[test]
    fn csv_cells_are_quoted_and_never_formulas() {
        let a = LoroDoc::new();
        set_thing(&a, None, &Draft { name: "=HYPERLINK(1)".into(), qty: 1, value: 1050, notes: "a, \"b\"".into(), ..Default::default() }, 1).unwrap();
        let csv = export_csv(&a, &["Name", "Place", "Qty", "Value", "Cur", "Bought", "Warranty", "Serial", "Tags", "Lent", "Notes"], "EUR", false);
        let row = csv.lines().nth(1).unwrap();
        assert!(row.starts_with("'=HYPERLINK(1),")); // pinned: formula disarmed
        assert!(row.contains("10.50,EUR")); // pinned: cents shown, home currency filled in
        assert!(row.ends_with("\"a, \"\"b\"\"\""));
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn d(name: &str, place: &str) -> Draft {
        Draft { name: name.into(), place: place.into(), qty: 1, ..Default::default() }
    }

    #[test]
    fn places_nest_and_never_loop() {
        let doc = LoroDoc::new();
        let house = set_place(&doc, None, "House", "", 1).unwrap();
        let garage = set_place(&doc, None, "Garage", &house, 1).unwrap();
        let bx = set_place(&doc, None, "Box 3", &garage, 1).unwrap();
        let all = places(&doc);
        assert_eq!(place_path(&all, &bx), "House › Garage › Box 3"); // pinned: outermost first
        assert!(matches!(set_place(&doc, Some(&house), "House", &bx, 2), Err(Error::Invalid(e)) if e == "loop")); // pinned: a place can't go inside its own box
        assert!(set_place(&doc, Some(&bx), "Box 3", &house, 2).is_ok()); // moving up is fine
        assert!(set_place(&doc, None, "  ", "", 1).is_err());
    }

    #[test]
    fn deleting_a_place_moves_its_things_up_and_undo_puts_them_back() {
        let doc = LoroDoc::new();
        let garage = set_place(&doc, None, "Garage", "", 1).unwrap();
        let bx = set_place(&doc, None, "Box", &garage, 1).unwrap();
        let drill = set_thing(&doc, None, &d("Drill", &bx), 2).unwrap();
        let moved = delete_place(&doc, &bx, 3).unwrap();
        assert_eq!(thing(&doc, &drill).unwrap().place, garage); // pinned: nothing is lost with the box
        assert_eq!(places(&doc).len(), 1);
        undo_delete_place(&doc, &bx, &moved).unwrap();
        assert_eq!(thing(&doc, &drill).unwrap().place, bx);
        assert_eq!(places(&doc).len(), 2);
    }

    #[test]
    fn put_back_later_brings_the_contents_that_stayed() {
        // U-C14: Recently deleted › Put back (no Undo list any more) refills the box with what is still where it went
        let doc = LoroDoc::new();
        let garage = set_place(&doc, None, "Garage", "", 1).unwrap();
        let shed = set_place(&doc, None, "Shed", "", 1).unwrap();
        let bx = set_place(&doc, None, "Box", &garage, 1).unwrap();
        let drill = set_thing(&doc, None, &d("Drill", &bx), 2).unwrap();
        let saw = set_thing(&doc, None, &d("Saw", &bx), 2).unwrap();
        let loose = set_thing(&doc, None, &d("Rake", &garage), 2).unwrap();
        delete_place(&doc, &bx, 3).unwrap();
        set_thing(&doc, Some(&saw), &d("Saw", &shed), 4).unwrap(); // moved on after the delete
        undo_delete_place(&doc, &bx, &[]).unwrap();
        assert_eq!(thing(&doc, &drill).unwrap().place, bx); // pinned: back in its box
        assert_eq!(thing(&doc, &saw).unwrap().place, shed); // pinned: a later move is kept
        assert_eq!(thing(&doc, &loose).unwrap().place, garage); // pinned: what was never in the box stays out
    }

    #[test]
    fn things_are_cleaned_found_and_added_up() {
        let doc = LoroDoc::new();
        let garage = set_place(&doc, None, "Garage", "", 1).unwrap();
        let shelf = set_place(&doc, None, "Estante", &garage, 1).unwrap();
        let drill = set_thing(&doc, None, &Draft { name: " Taladro\tBosch ".into(), place: shelf.clone(), qty: 0, value: 12_000, cur: "ars".into(),
            bought: "2024-03-05".into(), warranty: "2026-12-10".into(), tags: vec!["Herramientas".into(), "herramientas".into()], ..Default::default() }, 2).unwrap();
        set_thing(&doc, None, &Draft { name: "Sillas".into(), qty: 4, value: 5_000, ..Default::default() }, 2).unwrap();
        let t = thing(&doc, &drill).unwrap();
        assert_eq!((t.name.as_str(), t.qty, t.cur.as_str()), ("Taladro Bosch", 1, "ARS")); // pinned: cleaned, at least 1
        assert_eq!(t.tags, vec!["Herramientas"]); // pinned: folded duplicate tags go
        let all = things(&doc);
        let ps = places(&doc);
        assert_eq!(search(&all, &ps, "taladro garage", "").len(), 1); // pinned: words match the place path too
        assert_eq!(search(&all, &ps, "", &garage).len(), 1); // pinned: inside the garage, shelves included
        assert_eq!(warranty_soon(&all, "2026-11-29", "2026-12-29").len(), 1);
        let tot = totals(&all, &ps, "USD");
        assert_eq!(tot.get(&(garage.clone(), "ARS".to_string())), Some(&12_000));
        assert_eq!(tot.get(&(String::new(), "USD".to_string())), Some(&20_000)); // pinned: value × quantity, the home's currency
        assert!(same_name(&all, "taladro  bosch", "").is_some());
        assert!(clean_date("2024-13-01").is_empty());
    }

    #[test]
    fn lending_and_two_people_editing_different_fields() {
        let a = LoroDoc::new();
        let ladder = set_thing(&a, None, &d("Ladder", ""), 1).unwrap();
        let b = LoroDoc::new();
        b.import(&a.export(loro::ExportMode::Snapshot).unwrap()).unwrap();
        lend(&a, &ladder, "Tío Juan", "2026-11-29").unwrap();
        set_thing(&b, Some(&ladder), &Draft { name: "Ladder".into(), notes: "3 m".into(), qty: 1, ..Default::default() }, 2).unwrap();
        a.import(&b.export(loro::ExportMode::Snapshot).unwrap()).unwrap();
        let t = thing(&a, &ladder).unwrap();
        assert_eq!((t.lent.as_str(), t.notes.as_str()), ("Tío Juan", "3 m")); // pinned: both edits kept
        lend(&a, &ladder, "", "2026-12-01").unwrap();
        assert!(thing(&a, &ladder).unwrap().lent_on.is_empty());
    }
}

#[cfg(test)]
mod csv_tests {
    use super::*;

    #[test]
    fn spanish_excel_gets_semicolons_and_a_decimal_comma() {
        let d = LoroDoc::new();
        let p = set_place(&d, None, "Garaje; fondo", "", 1).unwrap();
        let draft = Draft { name: "Taladro".into(), place: p, qty: 1, value: 28_500_000_00, cur: "ARS".into(), bought: String::new(), warranty: String::new(), serial: String::new(), notes: String::new(), tags: vec![] };
        set_thing(&d, None, &draft, 2).unwrap();
        let csv = export_csv(&d, &["Nombre", "Lugar", "Cuántas", "Valor", "Moneda", "Compra", "Garantía", "Serie", "Etiquetas", "Prestado", "Notas"], "ARS", true);
        let row = csv.lines().nth(1).unwrap();
        assert_eq!(row, "Taladro;\"Garaje; fondo\";1;28500000,00;ARS;;;;;;"); // pinned: ; between cells, decimal comma, a ; inside quotes
        assert_eq!(thing(&d, &things(&d)[0].id).unwrap().value, 28_500_000_00); // pinned: 28.5 million kept as typed (U-C8)
    }
}
