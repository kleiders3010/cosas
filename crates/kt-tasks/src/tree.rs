//! Raíces: a family tree shared by a family (the tree domain on top of a list document; Olla's kitchen and Hoy's
//! entries had the same place).
//!
//! Schema (root maps of the document, carried through epochs and rebases like any root map):
//! - `meta`: `name` (the tree)
//! - `person`: person id -> map { `given`, `family` (surname), `sex` ("f" | "m" | "" = not said), `born` / `died`
//!   ([`clean_when`]: "1950", "1950-03", "1950-03-12", "~1950" = about), `bplace`, `dplace`, `dead` (1 = has died,
//!   even with no date), `notes`, `aka` (also known as), `src` (where an imported person came from), `fam` (the family id of their parents, "" = not known), `created`, `edited` (ms),
//!   `gone` (ms when deleted; 0 = here) }
//! - `family`: family id -> map { `a`, `b` (the two partners' person ids, "" = not known), `wed` (when), `place`,
//!   `ended` (1 = divorced / separated), `gone` }
//!
//! A child points at its parents' family (`fam`), never the other way: two relatives adding children to one couple at
//! the same time both keep theirs. Text fields are plain strings, each written only when it changed, so two people
//! editing different fields of one person both keep theirs. People and families are marked gone, never removed, so
//! Undo and backups can bring them back.

use std::collections::{BTreeMap, BTreeSet, HashMap};

use loro::{LoroDoc, LoroMap, LoroValue, ValueOrContainer};
use rand::RngCore;

use crate::{loro, Error, Result};
pub use kt_engine::replica::Authors;

pub const MAX_NAME: usize = 200;
pub const MAX_PLACE: usize = 300;
pub const MAX_TEXT: usize = 50_000;
pub const MAX_PEOPLE: usize = 50_000;
pub const MAX_FAMILIES: usize = 50_000;
/// Generations a pedigree view or a descendants list walks at most.
pub const MAX_GENERATIONS: usize = 30;

#[derive(Clone, Debug, PartialEq, Eq, Default)]
pub struct Person {
    pub id: String,
    pub given: String,
    pub family: String,
    pub sex: String,
    pub born: String,
    pub bplace: String,
    pub died: String,
    pub dplace: String,
    pub dead: bool,
    pub notes: String,
    /// Also known as: married names, nicknames ("Rosa de Pérez, la Negra").
    pub aka: String,
    pub parents: String,
    pub created: u64,
    pub edited: u64,
}

impl Person {
    /// "Ana María Pérez"; "?" parts left out.
    pub fn full_name(&self) -> String {
        [self.given.as_str(), self.family.as_str()].iter().filter(|s| !s.is_empty()).cloned().collect::<Vec<_>>().join(" ")
    }
}

#[derive(Clone, Debug, PartialEq, Eq, Default)]
pub struct Family {
    pub id: String,
    pub a: String,
    pub b: String,
    pub wed: String,
    pub place: String,
    pub ended: bool,
}

/// What a person is written from (no id yet). `parents` is not here: it changes through [`set_parents`].
#[derive(Clone, Debug, PartialEq, Eq, Default)]
pub struct Draft {
    pub given: String,
    pub family: String,
    pub sex: String,
    pub born: String,
    pub bplace: String,
    pub died: String,
    pub dplace: String,
    pub dead: bool,
    pub notes: String,
    pub aka: String,
}

fn new_id() -> String {
    let mut b = [0u8; 8];
    rand::thread_rng().fill_bytes(&mut b);
    hex::encode(b)
}

/// An id this app makes: 16 hex characters.
pub fn our_id(id: &str) -> bool {
    id.len() == 16 && id.bytes().all(|b| b.is_ascii_hexdigit())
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
        Some(ValueOrContainer::Value(LoroValue::Bool(v))) => v as i64,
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

/// Text as kept: line breaks stay (at most three in a row), tabs become spaces, other control and invisible
/// characters go, the end is trimmed, at most `max` characters.
pub fn clean_text(s: &str, max: usize) -> String {
    let s = s.replace("\r\n", "\n").replace('\r', "\n");
    let mut out = String::new();
    let mut breaks = 0;
    for c in s.chars() {
        let c = if c == '\t' { ' ' } else { c };
        if c == '\n' {
            breaks += 1;
            if breaks > 3 {
                continue;
            }
        } else if c.is_control() || crate::is_invisible(c) {
            continue;
        } else {
            breaks = 0;
        }
        out.push(c);
    }
    out.trim_end().chars().take(max).collect()
}

/// Lowercase without accents ("Pérez" and "perez" are the same in search and in the order of the list).
pub fn fold(s: &str) -> String {
    s.chars()
        .flat_map(char::to_lowercase)
        .map(|c| match c {
            'á' | 'à' | 'â' | 'ä' | 'ã' | 'å' => 'a',
            'é' | 'è' | 'ê' | 'ë' => 'e',
            'í' | 'ì' | 'î' | 'ï' => 'i',
            'ó' | 'ò' | 'ô' | 'ö' | 'õ' => 'o',
            'ú' | 'ù' | 'û' | 'ü' => 'u',
            'ñ' => 'n',
            'ç' => 'c',
            other => other,
        })
        .collect()
}

pub fn clean_sex(x: &str) -> String {
    match x.trim().to_ascii_lowercase().as_str() {
        "f" | "female" | "w" => "f".into(),
        "m" | "male" => "m".into(),
        _ => String::new(),
    }
}

fn days_in_month(y: i64, m: i64) -> i64 {
    match m {
        2 if (y % 4 == 0 && y % 100 != 0) || y % 400 == 0 => 29,
        2 => 28,
        4 | 6 | 9 | 11 => 30,
        _ => 31,
    }
}

/// A date as kept: "YYYY", "YYYY-MM" or "YYYY-MM-DD" (a real day), with "~" in front for "about"; years 1-2999.
/// Anything else is "" (not known). Family dates are often only a year, or a guess.
pub fn clean_when(w: &str) -> String {
    let w = w.trim();
    let (about, rest) = match w.strip_prefix('~') {
        Some(r) => (true, r.trim()),
        None => (false, w),
    };
    let parts: Vec<&str> = rest.split('-').collect();
    let ok = match parts.as_slice() {
        [y] => y.len() == 4 && y.parse::<i64>().is_ok_and(|y| (1..3000).contains(&y)),
        [y, m] => y.len() == 4 && m.len() == 2 && y.parse::<i64>().is_ok_and(|y| (1..3000).contains(&y)) && m.parse::<i64>().is_ok_and(|m| (1..=12).contains(&m)),
        [y, m, d] => {
            let (y2, m2, d2) = (y.parse::<i64>(), m.parse::<i64>(), d.parse::<i64>());
            y.len() == 4 && m.len() == 2 && d.len() == 2 && matches!((y2, m2, d2), (Ok(y), Ok(m), Ok(d)) if (1..3000).contains(&y) && (1..=12).contains(&m) && d >= 1 && d <= days_in_month(y, m))
        }
        _ => false,
    };
    if !ok {
        return String::new();
    }
    if about { format!("~{rest}") } else { rest.to_string() }
}

/// The year of a kept date (None when not known).
pub fn year_of(w: &str) -> Option<i64> {
    w.trim_start_matches('~').get(0..4)?.parse().ok()
}

fn sort_key(w: &str) -> String {
    let w = w.trim_start_matches('~');
    if w.is_empty() { "9999".into() } else { w.to_string() }
}

// ---------- reading ----------

fn read_person(id: String, m: &LoroMap) -> Option<Person> {
    if i(m, "gone") != 0 {
        return None;
    }
    read_any(id, m)
}

/// A person's fields, also when they are marked gone.
fn read_any(id: String, m: &LoroMap) -> Option<Person> {
    let given = crate::clean_to(&s(m, "given"), MAX_NAME);
    let family = crate::clean_to(&s(m, "family"), MAX_NAME);
    if given.is_empty() && family.is_empty() {
        return None;
    }
    let died = clean_when(&s(m, "died"));
    let fam = s(m, "fam");
    Some(Person {
        id,
        given,
        family,
        sex: clean_sex(&s(m, "sex")),
        born: clean_when(&s(m, "born")),
        bplace: crate::clean_to(&s(m, "bplace"), MAX_PLACE),
        dead: i(m, "dead") != 0 || !died.is_empty(),
        died,
        dplace: crate::clean_to(&s(m, "dplace"), MAX_PLACE),
        notes: clean_text(&s(m, "notes"), MAX_TEXT),
        aka: crate::clean_to(&s(m, "aka"), MAX_PLACE),
        parents: if our_id(&fam) { fam } else { String::new() },
        created: i(m, "created").max(0) as u64,
        edited: i(m, "edited").max(0) as u64,
    })
}

/// Everyone in the tree, by surname then given name (accents and case ignored).
pub fn people(doc: &LoroDoc) -> Vec<Person> {
    let mut v: Vec<Person> = children(doc, "person").into_iter().filter_map(|(id, m)| read_person(id, &m)).collect();
    v.sort_by(|a, b| (fold(&a.family), fold(&a.given), sort_key(&a.born), &a.id).cmp(&(fold(&b.family), fold(&b.given), sort_key(&b.born), &b.id)));
    v.truncate(MAX_PEOPLE);
    v
}

pub fn person(doc: &LoroDoc, id: &str) -> Option<Person> {
    child(doc, "person", id).and_then(|m| read_person(id.to_string(), &m))
}

fn read_family(id: String, m: &LoroMap, here: &dyn Fn(&str) -> bool) -> Option<Family> {
    if i(m, "gone") != 0 {
        return None;
    }
    let pick = |k: &str| {
        let x = s(m, k);
        if our_id(&x) && here(&x) { x } else { String::new() }
    };
    Some(Family { id, a: pick("a"), b: pick("b"), wed: clean_when(&s(m, "wed")), place: crate::clean_to(&s(m, "place"), MAX_PLACE), ended: i(m, "ended") != 0 })
}

/// Every family (a couple, or one known parent) that is here; partners who were deleted read as "".
pub fn families(doc: &LoroDoc) -> Vec<Family> {
    let alive: BTreeSet<String> = people(doc).into_iter().map(|p| p.id).collect();
    let here = |x: &str| alive.contains(x);
    let mut v: Vec<Family> = children(doc, "family").into_iter().filter_map(|(id, m)| read_family(id, &m, &here)).collect();
    v.sort_by(|a, b| a.id.cmp(&b.id));
    v.truncate(MAX_FAMILIES);
    v
}

pub fn family(doc: &LoroDoc, id: &str) -> Option<Family> {
    let m = child(doc, "family", id)?;
    read_family(id.to_string(), &m, &|x| person(doc, x).is_some())
}

pub fn tree_name(doc: &LoroDoc) -> String {
    match doc.get_map("meta").get("name") {
        Some(ValueOrContainer::Value(LoroValue::String(v))) => crate::clean_to(&v, MAX_NAME),
        _ => String::new(),
    }
}

/// The tree read once, for the views that walk it.
pub struct Tree {
    pub people: BTreeMap<String, Person>,
    pub families: BTreeMap<String, Family>,
    /// family id -> its children, oldest first (no date: last, then by name)
    kids: HashMap<String, Vec<String>>,
    /// person id -> the families they are a partner in
    partner_in: HashMap<String, Vec<String>>,
}

impl Tree {
    pub fn read(doc: &LoroDoc) -> Tree {
        let people: BTreeMap<String, Person> = people(doc).into_iter().map(|p| (p.id.clone(), p)).collect();
        let families: BTreeMap<String, Family> = families(doc).into_iter().map(|f| (f.id.clone(), f)).collect();
        let mut kids: HashMap<String, Vec<String>> = HashMap::new();
        for p in people.values() {
            if families.contains_key(&p.parents) {
                kids.entry(p.parents.clone()).or_default().push(p.id.clone());
            }
        }
        for v in kids.values_mut() {
            v.sort_by(|a, b| {
                let (pa, pb) = (&people[a], &people[b]);
                (sort_key(&pa.born), fold(&pa.given), &pa.id).cmp(&(sort_key(&pb.born), fold(&pb.given), &pb.id))
            });
        }
        let mut partner_in: HashMap<String, Vec<String>> = HashMap::new();
        for f in families.values() {
            // one known parent and no children (left after a partner was deleted, or a parent taken off): nothing to show
            if (f.a.is_empty() || f.b.is_empty()) && !kids.contains_key(&f.id) {
                continue;
            }
            for x in [&f.a, &f.b] {
                if !x.is_empty() {
                    partner_in.entry(x.clone()).or_default().push(f.id.clone());
                }
            }
        }
        for v in partner_in.values_mut() {
            v.sort_by(|a, b| (sort_key(&families[a].wed), a).cmp(&(sort_key(&families[b].wed), b)));
        }
        Tree { people, families, kids, partner_in }
    }

    /// A couple in the order the views use: a man (or not said) first, a woman second, whatever order they were added
    /// in. A pedigree's 2n is then the father's place and 2n+1 the mother's (a mother added alone sits at 2n+1).
    pub fn by_sex(&self, a: &str, b: &str) -> (String, String) {
        let sex = |x: &str| self.people.get(x).map(|p| p.sex.as_str()).unwrap_or("");
        let (sa, sb) = (sex(a), sex(b));
        if (sa == "f" && sb != "f") || (sb == "m" && sa != "m") { (b.to_string(), a.to_string()) } else { (a.to_string(), b.to_string()) }
    }

    /// The two parents of `id`, father's place first (each "" when not known) and their family id ("" = none).
    pub fn parents(&self, id: &str) -> (String, String, String) {
        match self.people.get(id).and_then(|p| self.families.get(&p.parents)) {
            Some(f) => {
                let (a, b) = self.by_sex(&f.a, &f.b);
                (a, b, f.id.clone())
            }
            None => (String::new(), String::new(), String::new()),
        }
    }

    pub fn children_of(&self, family: &str) -> Vec<String> {
        self.kids.get(family).cloned().unwrap_or_default()
    }

    /// Each family `id` is a partner in, with the other partner ("" = not known), oldest first.
    pub fn partners(&self, id: &str) -> Vec<(String, String)> {
        self.partner_in
            .get(id)
            .map(|v| v.iter().map(|f| { let fam = &self.families[f]; (f.clone(), if fam.a == id { fam.b.clone() } else { fam.a.clone() }) }).collect())
            .unwrap_or_default()
    }

    /// Brothers and sisters: the other children of their parents' family, oldest first.
    pub fn siblings(&self, id: &str) -> Vec<String> {
        let (_, _, f) = self.parents(id);
        if f.is_empty() { Vec::new() } else { self.children_of(&f).into_iter().filter(|x| x != id).collect() }
    }

    /// Ahnentafel numbers: 1 = `id`, 2n and 2n+1 = the parents of n, up to `generations` (1 = only `id`). Only slots
    /// with someone in them.
    pub fn pedigree(&self, id: &str, generations: usize) -> Vec<(u64, String)> {
        let mut out = Vec::new();
        if !self.people.contains_key(id) {
            return out;
        }
        let mut level = vec![(1u64, id.to_string())];
        for _ in 0..generations.clamp(1, MAX_GENERATIONS) {
            let mut next = Vec::new();
            for (n, p) in &level {
                out.push((*n, p.clone()));
                let (a, b, _) = self.parents(p);
                if !a.is_empty() {
                    next.push((n * 2, a));
                }
                if !b.is_empty() {
                    next.push((n * 2 + 1, b));
                }
            }
            if next.is_empty() {
                break;
            }
            level = next;
        }
        out
    }

    /// Everyone descending from `id`, depth first: (generation 1 = children, the person, the family they come from).
    /// A loop in the data (someone their own ancestor) is walked once.
    pub fn descendants(&self, id: &str, generations: usize) -> Vec<(usize, String, String)> {
        let mut out = Vec::new();
        let mut seen = BTreeSet::from([id.to_string()]);
        fn walk(t: &Tree, id: &str, depth: usize, max: usize, seen: &mut BTreeSet<String>, out: &mut Vec<(usize, String, String)>) {
            if depth > max {
                return;
            }
            for (f, _) in t.partners(id) {
                for k in t.children_of(&f) {
                    if seen.insert(k.clone()) {
                        out.push((depth, k.clone(), f.clone()));
                        walk(t, &k, depth + 1, max, seen, out);
                    }
                }
            }
        }
        walk(self, id, 1, generations.clamp(1, MAX_GENERATIONS), &mut seen, &mut out);
        out
    }
}

/// People with every word of `query` in their names (also other names), places, dates or notes (case and accents ignored).
pub fn search(v: &[Person], query: &str) -> Vec<Person> {
    let words: Vec<String> = fold(query).split_whitespace().map(str::to_string).collect();
    v.iter()
        .filter(|p| {
            let hay = fold(&format!("{} {} {} {} {} {} {} {}", p.given, p.family, p.aka, p.born, p.bplace, p.died, p.dplace, p.notes));
            words.iter().all(|w| hay.contains(w.as_str()))
        })
        .cloned()
        .collect()
}

// ---------- writing ----------

fn put_str(m: &LoroMap, k: &str, v: &str) -> Result<bool> {
    if s(m, k) != v || m.get(k).is_none() {
        m.insert(k, v).map_err(loro)?;
        return Ok(true);
    }
    Ok(false)
}

/// Create (id None) or change a person. Only fields that changed are written. Returns their id.
pub fn set_person(doc: &LoroDoc, id: Option<&str>, d: &Draft, now_ms: u64) -> Result<String> {
    let given = crate::clean_to(&d.given, MAX_NAME);
    let family = crate::clean_to(&d.family, MAX_NAME);
    if given.is_empty() && family.is_empty() {
        return Err(Error::Invalid("name".into()));
    }
    for w in [&d.born, &d.died] {
        if !w.trim().is_empty() && clean_when(w).is_empty() {
            return Err(Error::Invalid("date".into()));
        }
    }
    let (id, m) = match id {
        Some(id) => (id.to_string(), child(doc, "person", id).filter(|m| i(m, "gone") == 0).ok_or(Error::NotFound)?),
        None => {
            if children(doc, "person").len() >= MAX_PEOPLE {
                return Err(Error::Invalid("too many people".into()));
            }
            let id = new_id();
            let m = doc.get_map("person").insert_container(&id, LoroMap::new()).map_err(loro)?;
            m.insert("created", now_ms as i64).map_err(loro)?;
            (id, m)
        }
    };
    let died = clean_when(&d.died);
    let mut changed = false;
    for (k, v) in [
        ("given", given),
        ("family", family),
        ("sex", clean_sex(&d.sex)),
        ("born", clean_when(&d.born)),
        ("bplace", crate::clean_to(&d.bplace, MAX_PLACE)),
        ("died", died.clone()),
        ("dplace", crate::clean_to(&d.dplace, MAX_PLACE)),
        ("notes", clean_text(&d.notes, MAX_TEXT)),
        ("aka", crate::clean_to(&d.aka, MAX_PLACE)),
    ] {
        changed |= put_str(&m, k, &v)?;
    }
    let dead = (d.dead || !died.is_empty()) as i64;
    if i(&m, "dead") != dead || m.get("dead").is_none() {
        m.insert("dead", dead).map_err(loro)?;
        changed = true;
    }
    if changed {
        m.insert("edited", now_ms as i64).map_err(loro)?;
    }
    doc.commit();
    Ok(id)
}

// ---------- photos (U-R24) ----------

/// A person's photo: the encrypted blob's reference, or None.
pub fn photo_of(doc: &LoroDoc, person: &str) -> Option<kt_engine::blobs::BlobRef> {
    child(doc, "person", person).and_then(|m| kt_engine::blobs::BlobRef::parse(&s(&m, "photo")).ok())
}

/// Set (Some) or remove (None) a person's one photo.
pub fn set_photo(doc: &LoroDoc, person: &str, photo: Option<&kt_engine::blobs::BlobRef>) -> Result<()> {
    let m = child(doc, "person", person).ok_or(Error::NotFound)?;
    match photo {
        Some(r) => m.insert("photo", r.encode().as_str()).map_err(loro)?,
        None => m.delete("photo").map_err(loro)?,
    }
    doc.commit();
    Ok(())
}

/// Every person with a photo (the gone ones too: Undo brings them back with it): id -> blob reference.
pub fn photos(doc: &LoroDoc) -> BTreeMap<String, kt_engine::blobs::BlobRef> {
    children(doc, "person").into_iter().filter_map(|(id, m)| kt_engine::blobs::BlobRef::parse(&s(&m, "photo")).ok().map(|r| (id, r))).collect()
}

/// Delete a person (kept marked gone, for Undo and backups; families keep the empty place); `undo` brings them back.
pub fn delete_person(doc: &LoroDoc, id: &str, now_ms: u64, undo: bool) -> Result<()> {
    let m = child(doc, "person", id).ok_or(Error::NotFound)?;
    m.insert("gone", if undo { 0 } else { now_ms.max(1) as i64 }).map_err(loro)?;
    doc.commit();
    Ok(())
}

fn alive(doc: &LoroDoc, id: &str) -> Result<()> {
    if id.is_empty() || person(doc, id).is_some() { Ok(()) } else { Err(Error::NotFound) }
}

/// A new family of `a` and `b` (either may be "" = not known). Returns its id.
pub fn add_family(doc: &LoroDoc, a: &str, b: &str, now_ms: u64) -> Result<String> {
    alive(doc, a)?;
    alive(doc, b)?;
    if !a.is_empty() && a == b {
        return Err(Error::Invalid("family".into()));
    }
    if children(doc, "family").len() >= MAX_FAMILIES {
        return Err(Error::Invalid("too many families".into()));
    }
    let id = new_id();
    let m = doc.get_map("family").insert_container(&id, LoroMap::new()).map_err(loro)?;
    for (k, v) in [("a", a), ("b", b), ("wed", ""), ("place", "")] {
        m.insert(k, v).map_err(loro)?;
    }
    m.insert("ended", 0i64).map_err(loro)?;
    m.insert("at", now_ms as i64).map_err(loro)?;
    doc.commit();
    Ok(id)
}

/// Change a family: its partners, when and where they married, whether it ended.
pub fn set_family(doc: &LoroDoc, id: &str, a: &str, b: &str, wed: &str, place: &str, ended: bool) -> Result<()> {
    let m = child(doc, "family", id).filter(|m| i(m, "gone") == 0).ok_or(Error::NotFound)?;
    alive(doc, a)?;
    alive(doc, b)?;
    if !a.is_empty() && a == b {
        return Err(Error::Invalid("family".into()));
    }
    if !wed.trim().is_empty() && clean_when(wed).is_empty() {
        return Err(Error::Invalid("date".into()));
    }
    for (k, v) in [("a", a.to_string()), ("b", b.to_string()), ("wed", clean_when(wed)), ("place", crate::clean_to(place, MAX_PLACE))] {
        put_str(&m, k, &v)?;
    }
    if (i(&m, "ended") != 0) != ended {
        m.insert("ended", ended as i64).map_err(loro)?;
    }
    doc.commit();
    Ok(())
}

pub fn delete_family(doc: &LoroDoc, id: &str, now_ms: u64, undo: bool) -> Result<()> {
    let m = child(doc, "family", id).ok_or(Error::NotFound)?;
    m.insert("gone", if undo { 0 } else { now_ms.max(1) as i64 }).map_err(loro)?;
    doc.commit();
    Ok(())
}

/// Whether `anc` is `id` or one of their ancestors (so making `id` a parent of `anc` would make a loop).
fn is_ancestor(t: &Tree, anc: &str, id: &str) -> bool {
    let mut stack = vec![id.to_string()];
    let mut seen = BTreeSet::new();
    while let Some(x) = stack.pop() {
        if x == anc {
            return true;
        }
        if !seen.insert(x.clone()) {
            continue;
        }
        let (a, b, _) = t.parents(&x);
        stack.extend([a, b].into_iter().filter(|p| !p.is_empty()));
    }
    false
}

/// Set whose child `child` is: `family` ("" = parents not known).
pub fn set_parents(doc: &LoroDoc, child_id: &str, family_id: &str) -> Result<()> {
    let m = child(doc, "person", child_id).filter(|m| i(m, "gone") == 0).ok_or(Error::NotFound)?;
    if !family_id.is_empty() {
        let f = family(doc, family_id).ok_or(Error::NotFound)?;
        let t = Tree::read(doc);
        // a person can't be their own ancestor
        if [&f.a, &f.b].iter().any(|p| !p.is_empty() && is_ancestor(&t, child_id, p)) {
            return Err(Error::Invalid("loop".into()));
        }
    }
    put_str(&m, "fam", family_id)?;
    doc.commit();
    Ok(())
}

/// Add `parent` as a parent of `child`: into the free place of their parents' family, or a new family.
pub fn add_parent(doc: &LoroDoc, child_id: &str, parent: &str, now_ms: u64) -> Result<String> {
    alive(doc, parent)?;
    let c = person(doc, child_id).ok_or(Error::NotFound)?;
    if parent == child_id {
        return Err(Error::Invalid("loop".into()));
    }
    if let Some(f) = family(doc, &c.parents) {
        if f.a == parent || f.b == parent {
            return Ok(f.id);
        }
        let t = Tree::read(doc);
        if is_ancestor(&t, child_id, parent) {
            return Err(Error::Invalid("loop".into()));
        }
        if f.a.is_empty() || f.b.is_empty() {
            let (a, b) = if f.a.is_empty() { (parent.to_string(), f.b.clone()) } else { (f.a.clone(), parent.to_string()) };
            set_family(doc, &f.id, &a, &b, &f.wed, &f.place, f.ended)?;
            return Ok(f.id);
        }
        return Err(Error::Invalid("two parents already".into()));
    }
    // the parent's own family with nobody else, if there is one with no partner yet; else a new one
    let t = Tree::read(doc);
    if is_ancestor(&t, child_id, parent) {
        return Err(Error::Invalid("loop".into()));
    }
    let solo = families(doc).into_iter().find(|x| (x.a == parent && x.b.is_empty()) || (x.b == parent && x.a.is_empty())).map(|x| x.id);
    let f = match solo {
        Some(f) => f,
        None => add_family(doc, parent, "", now_ms)?,
    };
    set_parents(doc, child_id, &f)?;
    Ok(f)
}

/// A partner for `id`: a new family of the two. `their_children`: `id` has children with the other parent not known
/// and they are `partner`'s too (the app asks), so `partner` joins that family instead. Returns the family id.
pub fn add_partner(doc: &LoroDoc, id: &str, partner: &str, their_children: bool, now_ms: u64) -> Result<String> {
    alive(doc, id)?;
    alive(doc, partner)?;
    let t = Tree::read(doc);
    if let Some((f, _)) = t.partners(id).into_iter().find(|(_, other)| other == partner) {
        return Ok(f);
    }
    // children with the other parent not known, who are this partner's too: the partner joins that family
    if let Some((f, _)) = t.partners(id).into_iter().find(|(_, other)| other.is_empty()).filter(|_| their_children) {
        let fam = &t.families[&f];
        let (a, b) = if fam.a.is_empty() { (partner.to_string(), fam.b.clone()) } else { (fam.a.clone(), partner.to_string()) };
        set_family(doc, &f, &a, &b, &fam.wed, &fam.place, fam.ended)?;
        return Ok(f);
    }
    add_family(doc, id, partner, now_ms)
}

/// Add `kid` as a child of `parent` (and `other`, "" = the other parent not known): into their family, made if
/// needed.
pub fn add_child(doc: &LoroDoc, parent: &str, other: &str, kid: &str, now_ms: u64) -> Result<String> {
    alive(doc, parent)?;
    alive(doc, other)?;
    person(doc, kid).ok_or(Error::NotFound)?;
    let t = Tree::read(doc);
    let f = match t.partners(parent).into_iter().find(|(_, o)| o == other) {
        Some((f, _)) => f,
        None => add_family(doc, parent, other, now_ms)?,
    };
    set_parents(doc, kid, &f)?;
    Ok(f)
}

/// "Not their parent": `parent` stops being a parent of `child` only. The other parent stays: the child moves to
/// that parent's one-parent family (made if needed), so brothers and sisters and the couple are untouched.
pub fn remove_parent(doc: &LoroDoc, child_id: &str, parent: &str, now_ms: u64) -> Result<()> {
    let c = person(doc, child_id).ok_or(Error::NotFound)?;
    let f = family(doc, &c.parents).ok_or(Error::NotFound)?;
    let other = if f.a == parent { f.b.clone() } else if f.b == parent { f.a.clone() } else { return Err(Error::NotFound) };
    if other.is_empty() {
        return set_parents(doc, child_id, "");
    }
    let solo = families(doc).into_iter().find(|x| x.id != f.id && ((x.a == other && x.b.is_empty()) || (x.b == other && x.a.is_empty()))).map(|x| x.id);
    let id = match solo {
        Some(x) => x,
        None => add_family(doc, &other, "", now_ms)?,
    };
    set_parents(doc, child_id, &id)
}

/// "Not a couple": `keep` stays in the family and the other partner leaves it. A family with children stays as
/// `keep`'s one-parent family (the children stay `keep`'s); one with no children is removed. Returns whether children
/// stayed. Undo: [`set_family`] with what it was (or [`delete_family`] with undo).
pub fn leave_couple(doc: &LoroDoc, family_id: &str, keep: &str, now_ms: u64) -> Result<bool> {
    let t = Tree::read(doc);
    let f = t.families.get(family_id).cloned().ok_or(Error::NotFound)?;
    if t.children_of(family_id).is_empty() {
        delete_family(doc, family_id, now_ms, false)?;
        return Ok(false);
    }
    let (a, b) = if f.a == keep { (keep, "") } else if f.b == keep { ("", keep) } else { return Err(Error::NotFound) };
    set_family(doc, family_id, a, b, "", "", false)?;
    Ok(true)
}

// ---------- the same person twice ----------

fn first_word(s: &str) -> String {
    fold(s).split_whitespace().next().unwrap_or("").to_string()
}

fn near_years(a: &str, b: &str) -> bool {
    match (year_of(a), year_of(b)) {
        (Some(x), Some(y)) => (x - y).abs() <= 2,
        _ => true,
    }
}

fn same_sex_or_unsaid(a: &str, b: &str) -> bool {
    a.is_empty() || b.is_empty() || a == b
}

fn pair_key(a: &str, b: &str) -> String {
    if a < b { format!("{a}|{b}") } else { format!("{b}|{a}") }
}

fn marked_different(doc: &LoroDoc, a: &str, b: &str) -> bool {
    doc.get_map("notsame").get(&pair_key(a, b)).is_some()
}

/// People already in the tree who may be the one being written (same first given name and first surname, accents
/// ignored, birth years within 2 or not known, sexes not different), at most 5. `except`: the person being edited.
pub fn likely_same(doc: &LoroDoc, d: &Draft, except: &str) -> Vec<Person> {
    let (g, f) = (first_word(&d.given), first_word(&d.family));
    if g.is_empty() || f.is_empty() {
        return Vec::new();
    }
    people(doc)
        .into_iter()
        .filter(|p| p.id != except && first_word(&p.given) == g && first_word(&p.family) == f && near_years(&p.born, &d.born) && same_sex_or_unsaid(&p.sex, &clean_sex(&d.sex)))
        .filter(|p| except.is_empty() || !marked_different(doc, &p.id, except))
        .take(5)
        .collect()
}

/// Pairs that may be one person entered twice (two relatives adding grandma at once), not marked "someone else".
pub fn duplicates(doc: &LoroDoc) -> Vec<(String, String)> {
    let mut groups: BTreeMap<(String, String), Vec<Person>> = BTreeMap::new();
    for p in people(doc) {
        let k = (first_word(&p.given), first_word(&p.family));
        if !k.0.is_empty() && !k.1.is_empty() {
            groups.entry(k).or_default().push(p);
        }
    }
    let mut out = Vec::new();
    for v in groups.values() {
        for (n, a) in v.iter().enumerate() {
            for b in &v[n + 1..] {
                if near_years(&a.born, &b.born) && same_sex_or_unsaid(&a.sex, &b.sex) && !marked_different(doc, &a.id, &b.id) {
                    out.push((a.id.clone(), b.id.clone()));
                    if out.len() >= 200 {
                        return out;
                    }
                }
            }
        }
    }
    out
}

/// "They are different people": the pair is not offered as a duplicate again.
pub fn mark_different(doc: &LoroDoc, a: &str, b: &str) -> Result<()> {
    doc.get_map("notsame").insert(&pair_key(a, b), 1i64).map_err(loro)?;
    doc.commit();
    Ok(())
}

fn snap(m: &LoroMap) -> serde_json::Value {
    let mut o = serde_json::Map::new();
    m.for_each(|k, v| {
        if let ValueOrContainer::Value(x) = v {
            let j = match x {
                LoroValue::String(s) => Some(serde_json::json!(s.to_string())),
                LoroValue::I64(i) => Some(serde_json::json!(i)),
                LoroValue::Double(d) => Some(serde_json::json!(d)),
                LoroValue::Bool(b) => Some(serde_json::json!(b)),
                _ => None,
            };
            if let Some(j) = j {
                o.insert(k.to_string(), j);
            }
        }
    });
    serde_json::Value::Object(o)
}

fn restore(m: &LoroMap, snap: &serde_json::Value) -> Result<()> {
    let Some(o) = snap.as_object() else { return Ok(()) };
    for (k, v) in o {
        match v {
            serde_json::Value::String(s) => m.insert(k, s.as_str()).map_err(loro)?,
            serde_json::Value::Bool(b) => m.insert(k, *b).map_err(loro)?,
            serde_json::Value::Number(n) if n.is_i64() => m.insert(k, n.as_i64().unwrap_or(0)).map_err(loro)?,
            serde_json::Value::Number(n) => m.insert(k, n.as_f64().unwrap_or(0.0)).map_err(loro)?,
            _ => {}
        }
    }
    // written after the snapshot (a field the merge filled, the gone mark): back to empty / 0
    let mut extra = Vec::new();
    m.for_each(|k, v| {
        if !o.contains_key(k) {
            match v {
                ValueOrContainer::Value(LoroValue::String(_)) => extra.push((k.to_string(), true)),
                ValueOrContainer::Value(_) => extra.push((k.to_string(), false)),
                _ => {}
            }
        }
    });
    for (k, text) in extra {
        if text { m.insert(&k, "").map_err(loro)? } else { m.insert(&k, 0i64).map_err(loro)? }
    }
    Ok(())
}

/// Before-pictures of what a merge changes, for its Undo.
struct Before {
    p: serde_json::Map<String, serde_json::Value>,
    f: serde_json::Map<String, serde_json::Value>,
}

impl Before {
    fn person(&mut self, doc: &LoroDoc, id: &str) {
        if !self.p.contains_key(id) {
            if let Some(m) = child(doc, "person", id) {
                self.p.insert(id.to_string(), snap(&m));
            }
        }
    }
    fn family(&mut self, doc: &LoroDoc, id: &str) {
        if !self.f.contains_key(id) {
            if let Some(m) = child(doc, "family", id) {
                self.f.insert(id.to_string(), snap(&m));
            }
        }
    }
}

fn join_text(a: &str, b: &str, sep: &str) -> String {
    if b.is_empty() || a.contains(b) { a.to_string() } else if a.is_empty() || b.contains(a) { b.to_string() } else { format!("{a}{sep}{b}") }
}

/// Move `kids` and the empty places of family `from` into family `to`, and mark `from` gone.
fn fold_family(doc: &LoroDoc, t: &Tree, from: &str, to: &str, before: &mut Before, now_ms: u64) -> Result<()> {
    before.family(doc, from);
    before.family(doc, to);
    for k in t.children_of(from) {
        before.person(doc, &k);
        if let Some(m) = child(doc, "person", &k) {
            m.insert("fam", to).map_err(loro)?;
        }
    }
    if let (Some(fm), Some(tm)) = (t.families.get(from), child(doc, "family", to)) {
        for (k, v) in [("wed", &fm.wed), ("place", &fm.place)] {
            if s(&tm, k).is_empty() && !v.is_empty() {
                tm.insert(k, v.as_str()).map_err(loro)?;
            }
        }
    }
    if let Some(m) = child(doc, "family", from) {
        m.insert("gone", now_ms.max(1) as i64).map_err(loro)?;
    }
    Ok(())
}

/// One person entered twice: `drop` goes into `keep`. Empty fields of `keep` are filled from `drop` (notes and
/// other names are joined), `drop`'s partners and children become `keep`'s (a couple both had becomes one), their
/// parents are joined when that can be done, and `drop` is marked gone. Returns what Undo needs ([`undo_merge`]).
/// Errors: "same", "loop" (one is the other's ancestor).
pub fn merge_people(doc: &LoroDoc, keep: &str, drop: &str, now_ms: u64) -> Result<String> {
    if keep == drop {
        return Err(Error::Invalid("same".into()));
    }
    let t = Tree::read(doc);
    let k = t.people.get(keep).cloned().ok_or(Error::NotFound)?;
    let d = t.people.get(drop).cloned().ok_or(Error::NotFound)?;
    if is_ancestor(&t, keep, drop) || is_ancestor(&t, drop, keep) {
        return Err(Error::Invalid("loop".into()));
    }
    let mut before = Before { p: serde_json::Map::new(), f: serde_json::Map::new() };
    before.person(doc, keep);
    before.person(doc, drop);
    let pick = |a: &str, b: &str| if a.is_empty() { b.to_string() } else { a.to_string() };
    // an exact date beats an "about" one
    let when = |a: &str, b: &str| if a.is_empty() || (a.starts_with('~') && !b.is_empty() && !b.starts_with('~')) { b.to_string() } else { a.to_string() };
    let merged = Draft {
        given: pick(&k.given, &d.given),
        family: pick(&k.family, &d.family),
        sex: pick(&k.sex, &d.sex),
        born: when(&k.born, &d.born),
        bplace: pick(&k.bplace, &d.bplace),
        died: when(&k.died, &d.died),
        dplace: pick(&k.dplace, &d.dplace),
        dead: k.dead || d.dead,
        notes: join_text(&k.notes, &d.notes, "\n\n"),
        aka: join_text(&k.aka, &d.aka, ", "),
    };
    set_person(doc, Some(keep), &merged, now_ms)?;
    // a photo only the dropped one had stays with the person (U-R24); Undo restores the snapshot
    if photo_of(doc, keep).is_none() {
        if let Some(r) = photo_of(doc, drop) {
            set_photo(doc, keep, Some(&r))?;
        }
    }
    // drop's couples become keep's
    for f in t.families.values().filter(|f| f.a == drop || f.b == drop) {
        let other = if f.a == drop { f.b.clone() } else { f.a.clone() };
        before.family(doc, &f.id);
        if other == keep {
            let (a, b) = if f.a == drop { ("", keep) } else { (keep, "") };
            set_family(doc, &f.id, a, b, &f.wed, &f.place, f.ended)?;
            continue;
        }
        let twin = t.families.values().find(|g| g.id != f.id && ((g.a == keep && g.b == other) || (g.b == keep && g.a == other))).map(|g| g.id.clone());
        match twin {
            Some(g) => fold_family(doc, &t, &f.id, &g, &mut before, now_ms)?,
            None => {
                let (a, b) = if f.a == drop { (keep, other.as_str()) } else { (other.as_str(), keep) };
                if let Some(m) = child(doc, "family", &f.id) {
                    put_str(&m, "a", a)?;
                    put_str(&m, "b", b)?;
                }
            }
        }
    }
    // their parents
    if !d.parents.is_empty() && d.parents != k.parents {
        if k.parents.is_empty() {
            if let Some(m) = child(doc, "person", keep) {
                m.insert("fam", d.parents.as_str()).map_err(loro)?;
            }
        } else if let (Some(p), Some(q)) = (t.families.get(&k.parents), t.families.get(&d.parents)) {
            let mut who: Vec<&String> = [&p.a, &p.b, &q.a, &q.b].into_iter().filter(|x| !x.is_empty()).collect();
            who.sort();
            who.dedup();
            if who.len() <= 2 {
                // one couple (or one parent each): join them in keep's parents' family
                before.family(doc, &p.id);
                let rest: Vec<&String> = who.iter().filter(|x| ***x != p.a && ***x != p.b).cloned().collect();
                if let (Some(m), Some(x)) = (child(doc, "family", &p.id), rest.first()) {
                    let place = if p.a.is_empty() { "a" } else { "b" };
                    m.insert(place, x.as_str()).map_err(loro)?;
                }
                fold_family(doc, &t, &q.id, &p.id, &mut before, now_ms)?;
            }
        }
    }
    if let Some(m) = child(doc, "person", drop) {
        m.insert("gone", now_ms.max(1) as i64).map_err(loro)?;
    }
    doc.commit();
    Ok(serde_json::json!({"p": before.p, "f": before.f}).to_string())
}

/// Put everything a merge changed back as it was.
pub fn undo_merge(doc: &LoroDoc, undo: &str) -> Result<()> {
    let v: serde_json::Value = serde_json::from_str(undo).map_err(|_| Error::Invalid("undo".into()))?;
    for (root, key) in [("person", "p"), ("family", "f")] {
        if let Some(o) = v.get(key).and_then(|x| x.as_object()) {
            for (id, snapv) in o {
                if let Some(m) = child(doc, root, id) {
                    restore(&m, snapv)?;
                }
            }
        }
    }
    doc.commit();
    Ok(())
}

/// Deleted people (newest first) with when they were deleted, for "Deleted people › Put back".
pub fn gone_people(doc: &LoroDoc) -> Vec<(Person, u64)> {
    let mut v: Vec<(Person, u64)> = children(doc, "person")
        .into_iter()
        .filter_map(|(id, m)| {
            let gone = i(&m, "gone");
            if gone <= 0 {
                return None;
            }
            read_any(id, &m).map(|p| (p, gone as u64))
        })
        .collect();
    v.sort_by(|a, b| b.1.cmp(&a.1));
    v.truncate(500);
    v
}

// ---------- how two people are related ----------

#[derive(Clone, Debug, PartialEq, Eq, Default)]
pub struct Relation {
    /// "blood" | "partner" (they are a couple) | "partner_of_relative" (b is the partner of `via`, a relative of a)
    /// | "relative_of_partner" (b is a relative of `via`, a's partner)
    pub kind: String,
    /// Generations from a (or `via`) up to the nearest shared ancestors, and from b (or `via`) up to them.
    pub up_a: usize,
    pub up_b: usize,
    /// The nearest shared ancestors (one, or a couple).
    pub common: Vec<String>,
    pub via: String,
    /// From a up to the shared ancestor and down to b (ids).
    pub path: Vec<String>,
}

impl Tree {
    /// Every ancestor of `id` (and `id` at 0) with the fewest generations up, and the step it was reached from.
    fn up(&self, id: &str) -> HashMap<String, (usize, String)> {
        let mut seen: HashMap<String, (usize, String)> = HashMap::from([(id.to_string(), (0, String::new()))]);
        let mut level = vec![id.to_string()];
        for depth in 1..=MAX_GENERATIONS * 2 {
            let mut next = Vec::new();
            for x in &level {
                let (a, b, _) = self.parents(x);
                for p in [a, b] {
                    if !p.is_empty() && !seen.contains_key(&p) {
                        seen.insert(p.clone(), (depth, x.clone()));
                        next.push(p);
                    }
                }
            }
            if next.is_empty() {
                break;
            }
            level = next;
        }
        seen
    }

    fn blood(&self, a: &str, b: &str) -> Option<(usize, usize, Vec<String>, Vec<String>)> {
        let (ua, ub) = (self.up(a), self.up(b));
        let best = ua.iter().filter_map(|(x, (da, _))| ub.get(x).map(|(db, _)| (da + db, *da, *db))).min()?;
        let mut common: Vec<String> = ua.iter().filter(|(x, (da, _))| *da == best.1 && ub.get(*x).is_some_and(|(db, _)| *db == best.2)).map(|(x, _)| x.clone()).collect();
        common.sort();
        common.truncate(2);
        let c = common.first()?.clone();
        let walk = |m: &HashMap<String, (usize, String)>| {
            let mut v = vec![c.clone()];
            let mut x = c.clone();
            while let Some((d, from)) = m.get(&x) {
                if *d == 0 {
                    break;
                }
                v.push(from.clone());
                x = from.clone();
            }
            v
        };
        let mut path: Vec<String> = walk(&ua).into_iter().rev().collect();
        path.extend(walk(&ub).into_iter().skip(1));
        Some((best.1, best.2, common, path))
    }

    /// How `b` is related to `a`; None when the tree doesn't link them (within one partner).
    pub fn relation(&self, a: &str, b: &str) -> Option<Relation> {
        if a == b || !self.people.contains_key(a) || !self.people.contains_key(b) {
            return None;
        }
        if self.partners(a).iter().any(|(_, o)| o == b) {
            return Some(Relation { kind: "partner".into(), path: vec![a.into(), b.into()], ..Default::default() });
        }
        if let Some((up_a, up_b, common, path)) = self.blood(a, b) {
            return Some(Relation { kind: "blood".into(), up_a, up_b, common, path, via: String::new() });
        }
        for (_, p) in self.partners(b) {
            if p.is_empty() || p == a {
                continue;
            }
            if let Some((up_a, up_b, common, mut path)) = self.blood(a, &p) {
                path.push(b.into());
                return Some(Relation { kind: "partner_of_relative".into(), up_a, up_b, common, path, via: p });
            }
        }
        for (_, p) in self.partners(a) {
            if p.is_empty() || p == b {
                continue;
            }
            if let Some((up_a, up_b, common, path)) = self.blood(&p, b) {
                let mut full = vec![a.to_string()];
                full.extend(path);
                return Some(Relation { kind: "relative_of_partner".into(), up_a, up_b, common, path: full, via: p });
            }
        }
        None
    }
}

/// Who wrote what is not shown in a tree: nothing to keep across a rebuild.
pub fn kept_authors(_before: &LoroDoc, _prior: &Authors) -> Vec<u8> {
    Vec::new()
}

// ---------- JSON backup ----------

/// The whole tree as JSON: `{"app":"raices","v":1,"people":[...],"families":[...]}`.
pub fn export_json(doc: &LoroDoc) -> String {
    let people: Vec<serde_json::Value> = people(doc)
        .iter()
        .map(|p| serde_json::json!({"id": p.id, "given": p.given, "family": p.family, "sex": p.sex, "born": p.born, "bplace": p.bplace, "died": p.died, "dplace": p.dplace, "dead": p.dead, "notes": p.notes, "aka": p.aka, "parents": p.parents, "created": p.created, "edited": p.edited}))
        .collect();
    let fams: Vec<serde_json::Value> = families(doc).iter().map(|f| serde_json::json!({"id": f.id, "a": f.a, "b": f.b, "wed": f.wed, "place": f.place, "ended": f.ended})).collect();
    serde_json::to_string_pretty(&serde_json::json!({"app": "raices", "v": 1, "people": people, "families": fams})).unwrap_or_default()
}

#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct Imported {
    pub added: usize,
    /// Already in this tree (same id): left as they are.
    pub same: usize,
    pub skipped: usize,
    pub families: usize,
    /// What was added, for Undo.
    pub people_ids: Vec<String>,
    pub family_ids: Vec<String>,
    /// GEDCOM: sources and photos in the file, which this app doesn't keep.
    pub sources: usize,
    pub photos: usize,
}

/// Write one person with a given id (import keeps the file's ids, so a second import of the same file adds nothing).
fn put_person(doc: &LoroDoc, id: &str, d: &Draft, parents: &str, created: i64, edited: i64, src: &str) -> Result<()> {
    let m = doc.get_map("person").insert_container(id, LoroMap::new()).map_err(loro)?;
    for (k, v) in [
        ("given", crate::clean_to(&d.given, MAX_NAME)),
        ("family", crate::clean_to(&d.family, MAX_NAME)),
        ("sex", clean_sex(&d.sex)),
        ("born", clean_when(&d.born)),
        ("bplace", crate::clean_to(&d.bplace, MAX_PLACE)),
        ("died", clean_when(&d.died)),
        ("dplace", crate::clean_to(&d.dplace, MAX_PLACE)),
        ("notes", clean_text(&d.notes, MAX_TEXT)),
        ("aka", crate::clean_to(&d.aka, MAX_PLACE)),
        ("fam", parents.to_string()),
    ] {
        m.insert(k, v.as_str()).map_err(loro)?;
    }
    if !src.is_empty() {
        m.insert("src", src).map_err(loro)?;
    }
    m.insert("dead", (d.dead || !clean_when(&d.died).is_empty()) as i64).map_err(loro)?;
    m.insert("created", created).map_err(loro)?;
    m.insert("edited", edited.max(created)).map_err(loro)?;
    Ok(())
}

fn put_family(doc: &LoroDoc, id: &str, f: &Family) -> Result<()> {
    let m = doc.get_map("family").insert_container(id, LoroMap::new()).map_err(loro)?;
    for (k, v) in [("a", f.a.clone()), ("b", f.b.clone()), ("wed", clean_when(&f.wed)), ("place", crate::clean_to(&f.place, MAX_PLACE))] {
        m.insert(k, v.as_str()).map_err(loro)?;
    }
    m.insert("ended", f.ended as i64).map_err(loro)?;
    Ok(())
}

/// Add the people and families of a Raíces JSON backup. Ones whose id is already here are left alone.
pub fn import_json(doc: &LoroDoc, json: &str, now_ms: u64) -> Result<Imported> {
    let bad = || Error::Invalid("not a Raíces file".into());
    let v: serde_json::Value = serde_json::from_str(json).map_err(|_| bad())?;
    if v.get("app").and_then(|a| a.as_str()) != Some("raices") {
        return Err(bad());
    }
    let list = v.get("people").and_then(|e| e.as_array()).ok_or_else(bad)?;
    let here: BTreeSet<String> = children(doc, "person").into_iter().map(|(k, _)| k).collect();
    let fams_here: BTreeSet<String> = children(doc, "family").into_iter().map(|(k, _)| k).collect();
    let mut r = Imported::default();
    let st = |x: &serde_json::Value, k: &str| x.get(k).and_then(|y| y.as_str()).unwrap_or("").to_string();
    let mut ids: BTreeSet<String> = here.clone();
    for x in list.iter().take(MAX_PEOPLE) {
        let id = st(x, "id").to_ascii_lowercase();
        if our_id(&id) && here.contains(&id) {
            r.same += 1;
            continue;
        }
        let d = Draft { given: st(x, "given"), family: st(x, "family"), sex: st(x, "sex"), born: st(x, "born"), bplace: st(x, "bplace"), died: st(x, "died"), dplace: st(x, "dplace"), dead: x.get("dead").and_then(|b| b.as_bool()).unwrap_or(false), notes: st(x, "notes"), aka: st(x, "aka") };
        if crate::clean_to(&d.given, MAX_NAME).is_empty() && crate::clean_to(&d.family, MAX_NAME).is_empty() {
            r.skipped += 1;
            continue;
        }
        let id = if our_id(&id) { id } else { new_id() };
        let parents = st(x, "parents").to_ascii_lowercase();
        let created = x.get("created").and_then(|y| y.as_i64()).filter(|c| *c > 0).unwrap_or(now_ms as i64);
        put_person(doc, &id, &d, if our_id(&parents) { &parents } else { "" }, created, x.get("edited").and_then(|y| y.as_i64()).unwrap_or(created), "")?;
        r.people_ids.push(id.clone());
        ids.insert(id);
        r.added += 1;
    }
    if let Some(fl) = v.get("families").and_then(|e| e.as_array()) {
        for x in fl.iter().take(MAX_FAMILIES) {
            let id = st(x, "id").to_ascii_lowercase();
            if !our_id(&id) || fams_here.contains(&id) {
                continue;
            }
            let who = |k: &str| { let p = st(x, k).to_ascii_lowercase(); if ids.contains(&p) { p } else { String::new() } };
            put_family(doc, &id, &Family { id: id.clone(), a: who("a"), b: who("b"), wed: st(x, "wed"), place: st(x, "place"), ended: x.get("ended").and_then(|b| b.as_bool()).unwrap_or(false) })?;
            r.family_ids.push(id.clone());
            r.families += 1;
        }
    }
    doc.commit();
    Ok(r)
}

// ---------- GEDCOM 5.5.1 ----------

const MONTHS: [&str; 12] = ["JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC"];

/// A kept date as a GEDCOM DATE ("~1950-03" -> "ABT MAR 1950").
pub fn gedcom_date(w: &str) -> String {
    let (about, w) = match w.strip_prefix('~') {
        Some(r) => (true, r),
        None => (false, w),
    };
    let p: Vec<&str> = w.split('-').collect();
    let d = match p.as_slice() {
        [y] => y.to_string(),
        [y, m] => format!("{} {y}", MONTHS[m.parse::<usize>().unwrap_or(1).clamp(1, 12) - 1]),
        [y, m, d] => format!("{} {} {y}", d.trim_start_matches('0'), MONTHS[m.parse::<usize>().unwrap_or(1).clamp(1, 12) - 1]),
        _ => String::new(),
    };
    if about && !d.is_empty() { format!("ABT {d}") } else { d }
}

/// A GEDCOM DATE as kept: "12 MAR 1950" -> "1950-03-12", "ABT 1950" / "EST" / "CAL" / "BEF" / "AFT" / "BET .. AND .."
/// -> "~1950" (the first date, marked as about); anything unreadable -> "".
pub fn date_from_gedcom(g: &str) -> String {
    let up = g.trim().to_ascii_uppercase();
    let mut words: Vec<&str> = up.split_whitespace().collect();
    let mut about = false;
    if let Some(first) = words.first() {
        if ["ABT", "EST", "CAL", "BEF", "AFT", "BET", "FROM", "TO", "INT"].contains(first) {
            about = true;
            words.remove(0);
        }
    }
    if let Some(cut) = words.iter().position(|w| *w == "AND" || *w == "TO") {
        words.truncate(cut);
    }
    let year = |w: &str| w.parse::<i64>().ok().filter(|y| (1..3000).contains(y)).map(|y| format!("{y:04}"));
    let month = |w: &str| MONTHS.iter().position(|m| *m == w).map(|m| format!("{:02}", m + 1));
    let kept = match words.as_slice() {
        [y] => year(y),
        [m, y] => month(m).zip(year(y)).map(|(m, y)| format!("{y}-{m}")),
        [d, m, y] => month(m).zip(year(y)).zip(d.parse::<u32>().ok()).map(|((m, y), d)| format!("{y}-{m}-{d:02}")),
        _ => None,
    };
    let kept = clean_when(&kept.unwrap_or_default());
    if kept.is_empty() { kept } else if about { format!("~{kept}") } else { kept }
}

fn ged_text(out: &mut String, level: usize, tag: &str, text: &str) {
    // long text: CONC every 200 characters, CONT at line breaks (GEDCOM 5.5.1 lines stay under 255)
    for (n, line) in text.split('\n').enumerate() {
        let chars: Vec<char> = line.chars().collect();
        let mut chunks = chars.chunks(200).map(|c| c.iter().collect::<String>()).collect::<Vec<_>>();
        if chunks.is_empty() {
            chunks.push(String::new());
        }
        for (k, c) in chunks.iter().enumerate() {
            let (lv, t) = if n == 0 && k == 0 { (level, tag) } else if k == 0 { (level + 1, "CONT") } else { (level + 1, "CONC") };
            if c.is_empty() { out.push_str(&format!("{lv} {t}\n")) } else { out.push_str(&format!("{lv} {t} {c}\n")) }
        }
    }
}

/// Whether someone counts as living (for exports and reminders): not marked dead, and born less than 100 years before
/// `this_year` (or birth not known).
pub fn living(p: &Person, this_year: i64) -> bool {
    !p.dead && year_of(&p.born).map(|y| this_year - y < 100).unwrap_or(true)
}

/// The whole tree as GEDCOM 5.5.1 (UTF-8): INDI with NAME/SEX/BIRT/DEAT/NOTE/FAMC/FAMS, FAM with HUSB/WIFE/CHIL/MARR/DIV.
/// `private`: living people ([`living`]) go with their name and family links only (no dates, places, notes).
pub fn export_gedcom(doc: &LoroDoc, source: &str, private: bool, this_year: i64) -> String {
    let t = Tree::read(doc);
    let pid: HashMap<&str, String> = t.people.keys().enumerate().map(|(n, k)| (k.as_str(), format!("@I{}@", n + 1))).collect();
    let fid: HashMap<&str, String> = t.families.keys().enumerate().map(|(n, k)| (k.as_str(), format!("@F{}@", n + 1))).collect();
    let mut o = String::new();
    o.push_str(&format!("0 HEAD\n1 SOUR {}\n1 GEDC\n2 VERS 5.5.1\n2 FORM LINEAGE-LINKED\n1 CHAR UTF-8\n", source.replace(['\n', '\r'], " ")));
    let name = tree_name(doc);
    if !name.is_empty() {
        o.push_str(&format!("1 FILE {}\n", name.replace(['\n', '\r'], " ")));
    }
    for p in t.people.values() {
        o.push_str(&format!("0 {} INDI\n", pid[p.id.as_str()]));
        o.push_str(&format!("1 NAME {} /{}/\n", p.given.replace('/', " "), p.family.replace('/', " ")));
        if !p.given.is_empty() {
            o.push_str(&format!("2 GIVN {}\n", p.given));
        }
        if !p.family.is_empty() {
            o.push_str(&format!("2 SURN {}\n", p.family));
        }
        let hide = private && living(p, this_year);
        if !hide {
            for other in p.aka.split(',').map(str::trim).filter(|x| !x.is_empty()) {
                o.push_str(&format!("1 NAME {}\n2 TYPE aka\n", other.replace('/', " ")));
            }
        }
        match p.sex.as_str() {
            "f" => o.push_str("1 SEX F\n"),
            "m" => o.push_str("1 SEX M\n"),
            _ => o.push_str("1 SEX U\n"),
        }
        for (tag, when, place, on) in [("BIRT", &p.born, &p.bplace, !p.born.is_empty() || !p.bplace.is_empty()), ("DEAT", &p.died, &p.dplace, p.dead)] {
            if !on || hide {
                continue;
            }
            if when.is_empty() && place.is_empty() {
                o.push_str(&format!("1 {tag} Y\n"));
                continue;
            }
            o.push_str(&format!("1 {tag}\n"));
            if !when.is_empty() {
                o.push_str(&format!("2 DATE {}\n", gedcom_date(when)));
            }
            if !place.is_empty() {
                o.push_str(&format!("2 PLAC {}\n", place.replace('\n', " ")));
            }
        }
        if !p.notes.is_empty() && !hide {
            ged_text(&mut o, 1, "NOTE", &p.notes);
        }
        if let Some(f) = fid.get(p.parents.as_str()) {
            o.push_str(&format!("1 FAMC {f}\n"));
        }
        for (f, _) in t.partners(&p.id) {
            o.push_str(&format!("1 FAMS {}\n", fid[f.as_str()]));
        }
    }
    for f in t.families.values() {
        o.push_str(&format!("0 {} FAM\n", fid[f.id.as_str()]));
        // GEDCOM 5.5.1 has HUSB/WIFE; a same-sex couple or unknown sexes still go in these two places
        let (a, b) = match (t.people.get(&f.a).map(|p| p.sex.as_str()), t.people.get(&f.b).map(|p| p.sex.as_str())) {
            (Some("f"), Some("m")) | (Some("f"), None) | (None, Some("m")) => (&f.b, &f.a),
            _ => (&f.a, &f.b),
        };
        if let Some(x) = pid.get(a.as_str()) {
            o.push_str(&format!("1 HUSB {x}\n"));
        }
        if let Some(x) = pid.get(b.as_str()) {
            o.push_str(&format!("1 WIFE {x}\n"));
        }
        for k in t.children_of(&f.id) {
            o.push_str(&format!("1 CHIL {}\n", pid[k.as_str()]));
        }
        if !f.wed.is_empty() || !f.place.is_empty() {
            o.push_str("1 MARR\n");
            if !f.wed.is_empty() {
                o.push_str(&format!("2 DATE {}\n", gedcom_date(&f.wed)));
            }
            if !f.place.is_empty() {
                o.push_str(&format!("2 PLAC {}\n", f.place));
            }
        }
        if f.ended {
            o.push_str("1 DIV Y\n");
        }
    }
    o.push_str("0 TRLR\n");
    o
}

// ---------- reading files from other programs ----------

/// The 128 upper bytes of Windows-1252 that differ from Latin-1 (0x80-0x9F).
const CP1252: [char; 32] = [
    '€', '\u{81}', '‚', 'ƒ', '„', '…', '†', '‡', 'ˆ', '‰', 'Š', '‹', 'Œ', '\u{8D}', 'Ž', '\u{8F}', '\u{90}', '‘', '’', '“', '”', '•', '–', '—', '˜', '™', 'š', '›', 'œ',
    '\u{9D}', 'ž', 'Ÿ',
];

fn cp1252(b: &[u8]) -> String {
    b.iter().map(|&x| if (0x80..0xA0).contains(&x) { CP1252[(x - 0x80) as usize] } else { x as char }).collect()
}

/// ANSEL (GEDCOM 5.5's default character set, used by older programs): letters, and accents written before the
/// letter they go on.
fn ansel(b: &[u8]) -> String {
    use unicode_normalization::UnicodeNormalization;
    let mark = |x: u8| -> Option<char> {
        Some(match x {
            0xE0 => '\u{0309}', 0xE1 => '\u{0300}', 0xE2 => '\u{0301}', 0xE3 => '\u{0302}', 0xE4 => '\u{0303}', 0xE5 => '\u{0304}',
            0xE6 => '\u{0306}', 0xE7 => '\u{0307}', 0xE8 => '\u{0308}', 0xE9 => '\u{030C}', 0xEA => '\u{030A}', 0xEB => '\u{FE20}',
            0xEC => '\u{FE21}', 0xED => '\u{0315}', 0xEE => '\u{030B}', 0xEF => '\u{0310}', 0xF0 => '\u{0327}', 0xF1 => '\u{0328}',
            0xF2 => '\u{0323}', 0xF3 => '\u{0324}', 0xF4 => '\u{0325}', 0xF5 => '\u{0333}', 0xF6 => '\u{0332}', 0xF7 => '\u{0326}',
            0xF8 => '\u{031C}', 0xF9 => '\u{032E}', 0xFA => '\u{FE22}', 0xFB => '\u{FE23}', 0xFE => '\u{0313}',
            _ => return None,
        })
    };
    let letter = |x: u8| -> char {
        match x {
            0xA1 => 'Ł', 0xA2 => 'Ø', 0xA3 => 'Đ', 0xA4 => 'Þ', 0xA5 => 'Æ', 0xA6 => 'Œ', 0xA7 => 'ʹ', 0xA8 => '·', 0xA9 => '♭',
            0xAA => '®', 0xAB => '±', 0xAC => 'Ơ', 0xAD => 'Ư', 0xAE => 'ʼ', 0xB0 => 'ʻ', 0xB1 => 'ł', 0xB2 => 'ø', 0xB3 => 'đ',
            0xB4 => 'þ', 0xB5 => 'æ', 0xB6 => 'œ', 0xB7 => 'ʺ', 0xB8 => 'ı', 0xB9 => '£', 0xBA => 'ð', 0xBC => 'ơ', 0xBD => 'ư',
            0xC0 => '°', 0xC1 => 'ℓ', 0xC2 => '℗', 0xC3 => '©', 0xC4 => '♯', 0xC5 => '¿', 0xC6 => '¡', 0xC7 => 'ß', 0xC8 => '€',
            _ => '\u{FFFD}',
        }
    };
    let mut out = String::new();
    let mut marks: Vec<char> = Vec::new();
    for &x in b {
        if x < 0x80 {
            out.push(x as char);
        } else if let Some(m) = mark(x) {
            marks.push(m);
            continue;
        } else {
            out.push(letter(x));
        }
        out.extend(marks.drain(..));
    }
    out.nfc().collect()
}

/// The text of a GEDCOM file in whatever character set it was written: UTF-8 (with or without a BOM), UTF-16,
/// ANSEL, or Windows ANSI (also the fallback for a file that says UTF-8 but isn't).
pub fn decode_gedcom(b: &[u8]) -> String {
    let utf16 = |b: &[u8], le: bool| {
        let v: Vec<u16> = b.chunks_exact(2).map(|c| if le { u16::from_le_bytes([c[0], c[1]]) } else { u16::from_be_bytes([c[0], c[1]]) }).collect();
        String::from_utf16_lossy(&v).trim_start_matches('\u{feff}').to_string()
    };
    match b {
        [0xFF, 0xFE, ..] => return utf16(&b[2..], true),
        [0xFE, 0xFF, ..] => return utf16(&b[2..], false),
        [b'0', 0, ..] => return utf16(b, true),
        [0, b'0', ..] => return utf16(b, false),
        [0xEF, 0xBB, 0xBF, rest @ ..] => return String::from_utf8_lossy(rest).into_owned(),
        _ => {}
    }
    // the header's "1 CHAR ..." line names the set
    let head: String = b.iter().take(8192).map(|&x| x as char).collect();
    let set = head.lines().find_map(|l| l.trim().strip_prefix("1 CHAR ").map(|s| s.trim().to_ascii_uppercase())).unwrap_or_default();
    if set == "ANSEL" {
        return ansel(b);
    }
    match std::str::from_utf8(b) {
        Ok(s) => s.to_string(),
        Err(_) => cp1252(b),
    }
}

/// Whether bytes look like a GEDCOM file (in any of the sets [`decode_gedcom`] reads).
pub fn looks_like_gedcom(b: &[u8]) -> bool {
    let t = decode_gedcom(&b[..b.len().min(4096)]);
    let t = t.trim_start_matches('\u{feff}').trim_start();
    t.starts_with("0 HEAD") || t.starts_with("0 @")
}

/// A short stable fingerprint (FNV-1a, 64 bits) for telling a person from a file apart on a second import.
fn fingerprint(s: &str) -> String {
    let mut h: u64 = 0xcbf29ce484222325;
    for b in s.as_bytes() {
        h ^= *b as u64;
        h = h.wrapping_mul(0x100000001b3);
    }
    format!("g:{h:016x}")
}

#[derive(Default)]
struct GPerson {
    d: Draft,
    famc: String,
    uid: String,
    aka: Vec<String>,
    born_q: String,
    died_q: String,
    bapm: (String, String),
    buri: (String, String),
    resi: (String, String),
}

#[derive(Default)]
struct GFam {
    a: String,
    b: String,
    kids: Vec<String>,
    wed: String,
    place: String,
    ended: bool,
}

/// What a GEDCOM file holds, read but not written yet.
struct Ged {
    people: Vec<(String, GPerson)>,
    fams: Vec<(String, GFam)>,
    sources: usize,
    photos: usize,
}

/// A date phrase this app can only keep as "about" (before, after, between, from... to): kept in words in the notes.
fn qualified(val: &str) -> bool {
    let up = val.trim().to_ascii_uppercase();
    ["BEF", "AFT", "BET", "FROM", "TO", "INT"].iter().any(|q| up.starts_with(&format!("{q} ")))
}

fn parse_gedcom(text: &str, es: bool) -> Result<Ged> {
    let w = |en: &'static str, sp: &'static str| if es { sp } else { en };
    let text = text.trim_start_matches('\u{feff}');
    if !text.trim_start().starts_with("0 HEAD") && !text.trim_start().starts_with("0 @") {
        return Err(Error::Invalid("not a GEDCOM file".into()));
    }
    let mut g = Ged { people: Vec::new(), fams: Vec::new(), sources: 0, photos: 0 };
    let (mut source_records, mut citations, mut photo_records) = (0usize, BTreeSet::new(), 0usize);
    enum Rec { None, Indi, Fam }
    let mut rec = Rec::None;
    let mut event = String::new();
    let mut last_text: Option<&'static str> = None;
    for raw in text.lines() {
        let line = raw.trim_end_matches('\r').trim_start();
        let mut parts = line.splitn(3, ' ');
        let Some(level) = parts.next().and_then(|l| l.parse::<usize>().ok()) else { continue };
        let a = parts.next().unwrap_or("");
        let rest = parts.next().unwrap_or("");
        if level == 0 {
            event.clear();
            last_text = None;
            rec = match rest.trim() {
                "INDI" if a.starts_with('@') => { g.people.push((a.to_string(), GPerson::default())); Rec::Indi }
                "FAM" if a.starts_with('@') => { g.fams.push((a.to_string(), GFam::default())); Rec::Fam }
                "SOUR" if a.starts_with('@') => { source_records += 1; Rec::None }
                "OBJE" if a.starts_with('@') => { photo_records += 1; Rec::None }
                _ => Rec::None,
            };
            if g.people.len() > MAX_PEOPLE || g.fams.len() > MAX_FAMILIES {
                return Err(Error::Invalid("too many people".into()));
            }
            continue;
        }
        let (tag, val) = (a, rest);
        if level == 1 {
            event = tag.to_string();
            last_text = None;
        }
        if tag == "OBJE" {
            g.photos += 1;
        }
        if tag == "SOUR" {
            citations.insert(val.trim().to_string());
        }
        match rec {
            Rec::Indi => {
                let p = &mut g.people.last_mut().unwrap().1;
                match (level, tag) {
                    (1, "NAME") => {
                        let (gv, rest) = val.split_once('/').unwrap_or((val, ""));
                        let (f, after) = rest.split_once('/').unwrap_or((rest, ""));
                        let given = format!("{} {}", gv.trim(), after.trim()).trim().to_string();
                        let family = f.trim().to_string();
                        if p.d.given.is_empty() && p.d.family.is_empty() {
                            p.d.given = given;
                            p.d.family = family;
                        } else {
                            // a married name or another spelling: kept as "also known as"
                            let other = [given, family].iter().filter(|s| !s.is_empty()).cloned().collect::<Vec<_>>().join(" ");
                            if !other.is_empty() && !p.aka.contains(&other) {
                                p.aka.push(other);
                            }
                        }
                    }
                    (_, "NICK") | (_, "_MARNM") | (_, "_AKA") | (_, "_MARN") => {
                        let v = val.replace('/', " ").split_whitespace().collect::<Vec<_>>().join(" ");
                        if !v.is_empty() && !p.aka.contains(&v) {
                            p.aka.push(v);
                        }
                    }
                    (1, "_UID") => p.uid = val.trim().to_string(),
                    (1, "SEX") => p.d.sex = clean_sex(val),
                    (1, "DEAT") | (1, "BURI") | (1, "CREM") => p.d.dead = true,
                    (1, "FAMC") => {
                        if p.famc.is_empty() {
                            p.famc = val.trim().to_string();
                        }
                    }
                    (1, "NOTE") => {
                        if !val.starts_with('@') {
                            if !p.d.notes.is_empty() {
                                p.d.notes.push('\n');
                            }
                            p.d.notes.push_str(val);
                            last_text = Some("note");
                        }
                    }
                    (2, "CONT") | (2, "CONC") if last_text == Some("note") => {
                        if tag == "CONT" {
                            p.d.notes.push('\n');
                        }
                        p.d.notes.push_str(val);
                    }
                    (1, "OCCU") | (1, "TITL") | (1, "RELI") | (1, "EDUC") if !val.trim().is_empty() => {
                        let label = match tag { "OCCU" => w("Occupation", "Ocupación"), "TITL" => w("Title", "Título"), "RELI" => w("Religion", "Religión"), _ => w("Education", "Estudios") };
                        if !p.d.notes.is_empty() {
                            p.d.notes.push('\n');
                        }
                        p.d.notes.push_str(&format!("{label}: {}", val.trim()));
                    }
                    (2, "DATE") if event == "BIRT" => {
                        p.d.born = date_from_gedcom(val);
                        if qualified(val) { p.born_q = val.trim().to_string() }
                    }
                    (2, "DATE") if event == "DEAT" => {
                        p.d.died = date_from_gedcom(val);
                        if qualified(val) { p.died_q = val.trim().to_string() }
                    }
                    (2, "PLAC") if event == "BIRT" => p.d.bplace = val.trim().to_string(),
                    (2, "PLAC") if event == "DEAT" => p.d.dplace = val.trim().to_string(),
                    (2, "DATE") if event == "BAPM" || event == "CHR" => p.bapm.0 = val.trim().to_string(),
                    (2, "PLAC") if event == "BAPM" || event == "CHR" => p.bapm.1 = val.trim().to_string(),
                    (2, "DATE") if event == "BURI" || event == "CREM" => p.buri.0 = val.trim().to_string(),
                    (2, "PLAC") if event == "BURI" || event == "CREM" => p.buri.1 = val.trim().to_string(),
                    (2, "DATE") if event == "RESI" => p.resi.0 = val.trim().to_string(),
                    (2, "PLAC") if event == "RESI" => {
                        let place = val.trim().to_string();
                        if !place.is_empty() {
                            if !p.d.notes.is_empty() {
                                p.d.notes.push('\n');
                            }
                            p.d.notes.push_str(&format!("{}: {place}", w("Lived in", "Vivió en")));
                        }
                        p.resi.1 = place;
                    }
                    _ => {}
                }
            }
            Rec::Fam => {
                let f = &mut g.fams.last_mut().unwrap().1;
                match (level, tag) {
                    (1, "HUSB") => f.a = val.trim().to_string(),
                    (1, "WIFE") => f.b = val.trim().to_string(),
                    (1, "CHIL") => f.kids.push(val.trim().to_string()),
                    (1, "DIV") => f.ended = true,
                    (2, "DATE") if event == "MARR" => f.wed = date_from_gedcom(val),
                    (2, "PLAC") if event == "MARR" => f.place = val.trim().to_string(),
                    _ => {}
                }
            }
            Rec::None => {}
        }
    }
    // a baptism stands for the birth (about) and a burial for the death when the file has no date of its own
    for (_, p) in g.people.iter_mut() {
        let mut lines: Vec<String> = Vec::new();
        if !p.bapm.0.is_empty() || !p.bapm.1.is_empty() {
            let when = date_from_gedcom(&p.bapm.0);
            if p.d.born.is_empty() && !when.is_empty() {
                p.d.born = if when.starts_with('~') { when } else { format!("~{when}") };
            }
            if p.d.bplace.is_empty() {
                p.d.bplace = p.bapm.1.clone();
            }
            lines.push(format!("{}: {}", w("Baptized", "Bautismo"), [p.bapm.0.as_str(), p.bapm.1.as_str()].iter().filter(|s| !s.is_empty()).cloned().collect::<Vec<_>>().join(", ")));
        }
        if !p.buri.0.is_empty() || !p.buri.1.is_empty() {
            let when = date_from_gedcom(&p.buri.0);
            if p.d.died.is_empty() && !when.is_empty() {
                p.d.died = if when.starts_with('~') { when } else { format!("~{when}") };
            }
            if p.d.dplace.is_empty() {
                p.d.dplace = p.buri.1.clone();
            }
            lines.push(format!("{}: {}", w("Buried", "Sepultura"), [p.buri.0.as_str(), p.buri.1.as_str()].iter().filter(|s| !s.is_empty()).cloned().collect::<Vec<_>>().join(", ")));
        }
        if !p.born_q.is_empty() {
            lines.push(format!("{}: {}", w("Birth date in the file", "Fecha de nacimiento en el archivo"), p.born_q));
        }
        if !p.died_q.is_empty() {
            lines.push(format!("{}: {}", w("Death date in the file", "Fecha de muerte en el archivo"), p.died_q));
        }
        for l in lines {
            if !p.d.notes.is_empty() {
                p.d.notes.push('\n');
            }
            p.d.notes.push_str(&l);
        }
        p.d.aka = p.aka.join(", ");
    }
    g.sources = if source_records > 0 { source_records } else { citations.len() };
    if g.photos == 0 {
        g.photos = photo_records;
    }
    Ok(g)
}

fn ged_key(gid: &str, p: &GPerson) -> String {
    if !p.uid.is_empty() {
        fingerprint(&format!("uid|{}", p.uid))
    } else {
        fingerprint(&format!("{gid}|{}|{}|{}", fold(&p.d.given), fold(&p.d.family), p.d.born))
    }
}

/// Every `src` already in the tree (gone people too: a second import doesn't bring back someone deleted on purpose).
fn sources_here(doc: &LoroDoc, root: &str) -> HashMap<String, String> {
    children(doc, root).into_iter().filter_map(|(id, m)| { let x = s(&m, "src"); if x.is_empty() { None } else { Some((x, id)) } }).collect()
}

/// What a file would bring in: people and families in it, and how many of the people are not in this tree yet.
#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct Peek {
    /// "gedcom" | "raices"
    pub kind: String,
    pub people: usize,
    pub families: usize,
    pub new_people: usize,
}

pub fn peek_gedcom(doc: &LoroDoc, text: &str) -> Result<Peek> {
    let g = parse_gedcom(text, false)?;
    let here = sources_here(doc, "person");
    let named: Vec<&(String, GPerson)> = g.people.iter().filter(|(_, p)| !(crate::clean_to(&p.d.given, MAX_NAME).is_empty() && crate::clean_to(&p.d.family, MAX_NAME).is_empty())).collect();
    let new_people = named.iter().filter(|(gid, p)| !here.contains_key(&ged_key(gid, p))).count();
    Ok(Peek { kind: "gedcom".into(), people: named.len(), families: g.fams.len(), new_people })
}

pub fn peek_json(doc: &LoroDoc, json: &str) -> Result<Peek> {
    let bad = || Error::Invalid("not a Raíces file".into());
    let v: serde_json::Value = serde_json::from_str(json).map_err(|_| bad())?;
    if v.get("app").and_then(|a| a.as_str()) != Some("raices") {
        return Err(bad());
    }
    let list = v.get("people").and_then(|e| e.as_array()).ok_or_else(bad)?;
    let here: BTreeSet<String> = children(doc, "person").into_iter().map(|(k, _)| k).collect();
    let new_people = list.iter().filter(|x| !here.contains(&x.get("id").and_then(|y| y.as_str()).unwrap_or("").to_ascii_lowercase())).count();
    Ok(Peek { kind: "raices".into(), people: list.len(), families: v.get("families").and_then(|e| e.as_array()).map(|a| a.len()).unwrap_or(0), new_people })
}

/// Add the people and families of a GEDCOM file (5.5 / 5.5.1, from any family tree program). Each person keeps a
/// fingerprint of where they came from (the file's _UID, else its record id, name and birth), so importing the same
/// file again, or a newer copy from the same program, only adds the people who are new. `es`: the words written into
/// notes (occupation, baptism...) are Spanish.
pub fn import_gedcom(doc: &LoroDoc, text: &str, now_ms: u64, es: bool) -> Result<Imported> {
    let g = parse_gedcom(text, es)?;
    let here = sources_here(doc, "person");
    let fams_here = sources_here(doc, "family");
    let mut r = Imported { sources: g.sources, photos: g.photos, ..Default::default() };
    let mut ours: HashMap<String, String> = HashMap::new();
    for (gid, p) in &g.people {
        if crate::clean_to(&p.d.given, MAX_NAME).is_empty() && crate::clean_to(&p.d.family, MAX_NAME).is_empty() {
            r.skipped += 1;
            continue;
        }
        let key = ged_key(gid, p);
        if let Some(id) = here.get(&key) {
            ours.insert(gid.clone(), id.clone());
            r.same += 1;
            continue;
        }
        let id = new_id();
        put_person(doc, &id, &p.d, "", now_ms as i64, now_ms as i64, &key)?;
        ours.insert(gid.clone(), id.clone());
        r.people_ids.push(id);
        r.added += 1;
    }
    let mut fam_ours: HashMap<String, String> = HashMap::new();
    let key_of = |gid: &str| g.people.iter().find(|(x, _)| x == gid).map(|(x, p)| ged_key(x, p)).unwrap_or_default();
    for (gid, f) in &g.fams {
        let fkey = fingerprint(&format!("fam|{gid}|{}|{}", key_of(&f.a), key_of(&f.b)));
        let id = match fams_here.get(&fkey) {
            Some(id) => id.clone(),
            None => {
                let get = |x: &str| ours.get(x).cloned().unwrap_or_default();
                let id = new_id();
                put_family(doc, &id, &Family { id: id.clone(), a: get(&f.a), b: get(&f.b), wed: f.wed.clone(), place: f.place.clone(), ended: f.ended })?;
                if let Some(m) = child(doc, "family", &id) {
                    m.insert("src", fkey.as_str()).map_err(loro)?;
                }
                r.family_ids.push(id.clone());
                r.families += 1;
                id
            }
        };
        fam_ours.insert(gid.clone(), id.clone());
        for k in &f.kids {
            if let Some(kid) = ours.get(k) {
                if let Some(m) = child(doc, "person", kid) {
                    if s(&m, "fam").is_empty() {
                        m.insert("fam", id.as_str()).map_err(loro)?;
                    }
                }
            }
        }
    }
    // a FAMC with no CHIL line on the family's side
    for (gid, p) in &g.people {
        if let (Some(kid), Some(f)) = (ours.get(gid), fam_ours.get(&p.famc)) {
            if let Some(m) = child(doc, "person", kid) {
                if s(&m, "fam").is_empty() {
                    m.insert("fam", f.as_str()).map_err(loro)?;
                }
            }
        }
    }
    doc.commit();
    Ok(r)
}

/// Take back an import: the people and families it added are marked gone (they can't be told from the rest later).
pub fn undo_import(doc: &LoroDoc, people: &[String], families: &[String], now_ms: u64) -> Result<()> {
    for (root, ids) in [("person", people), ("family", families)] {
        for id in ids {
            if let Some(m) = child(doc, root, id) {
                m.insert("gone", now_ms.max(1) as i64).map_err(loro)?;
            }
        }
    }
    doc.commit();
    Ok(())
}

#[cfg(test)]
mod photo_tests {
    use super::*;

    #[test]
    fn a_photo_is_one_per_person_kept_by_a_merge_and_listed() {
        let doc = LoroDoc::new();
        let a = set_person(&doc, None, &Draft { given: "Ana".into(), ..Default::default() }, 1).unwrap();
        let b = set_person(&doc, None, &Draft { given: "Ana".into(), ..Default::default() }, 2).unwrap();
        let (r, _) = kt_engine::blobs::seal(b"jpeg bytes").unwrap();
        assert!(photo_of(&doc, &a).is_none());
        set_photo(&doc, &b, Some(&r)).unwrap();
        assert_eq!(photo_of(&doc, &b).unwrap().id, r.id);
        assert_eq!(photos(&doc).len(), 1); // pinned: only b has one
        let undo = merge_people(&doc, &a, &b, 3).unwrap();
        assert_eq!(photo_of(&doc, &a).unwrap().id, r.id); // pinned: the kept person gets the dropped one's photo
        undo_merge(&doc, &undo).unwrap();
        assert!(photo_of(&doc, &a).is_none()); // pinned: Undo takes it back
        set_photo(&doc, &b, None).unwrap();
        assert!(photos(&doc).is_empty());
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn d(given: &str, family: &str, sex: &str, born: &str) -> Draft {
        Draft { given: given.into(), family: family.into(), sex: sex.into(), born: born.into(), ..Default::default() }
    }

    #[test]
    fn dates_keep_what_families_know() {
        assert_eq!(clean_when("1950"), "1950");
        assert_eq!(clean_when("~1950-03"), "~1950-03");
        assert_eq!(clean_when("1950-02-30"), ""); // pinned: only real days
        assert_eq!(clean_when("March 1950"), "");
        assert_eq!(date_from_gedcom("12 MAR 1950"), "1950-03-12");
        assert_eq!(date_from_gedcom("ABT 1890"), "~1890");
        assert_eq!(date_from_gedcom("BET 1890 AND 1895"), "~1890");
        assert_eq!(gedcom_date("~1950-03-02"), "ABT 2 MAR 1950");
        for w in ["1950", "1950-03", "1950-03-12", "~1890"] {
            assert_eq!(date_from_gedcom(&gedcom_date(w)), w, "round trip {w}"); // pinned: GEDCOM dates come back the same
        }
    }

    #[test]
    fn a_family_around_a_person() {
        let doc = LoroDoc::new();
        let ana = set_person(&doc, None, &d("Ana", "Pérez", "f", "1950"), 1).unwrap();
        let luis = set_person(&doc, None, &d("Luis", "Gómez", "m", "1948"), 1).unwrap();
        let sol = set_person(&doc, None, &d("Sol", "Gómez", "f", "1975"), 1).unwrap();
        let leo = set_person(&doc, None, &d("Leo", "Gómez", "m", "1972"), 1).unwrap();
        let fam = add_partner(&doc, &ana, &luis, false, 1).unwrap();
        assert_eq!(add_child(&doc, &ana, &luis, &sol, 1).unwrap(), fam);
        add_child(&doc, &luis, &ana, &leo, 1).unwrap();
        let t = Tree::read(&doc);
        assert_eq!(t.children_of(&fam), vec![leo.clone(), sol.clone()]); // pinned: children oldest first
        assert_eq!(t.siblings(&sol), vec![leo.clone()]);
        let (a, b, _) = t.parents(&sol);
        assert_eq!(BTreeSet::from([a, b]), BTreeSet::from([ana.clone(), luis.clone()]));
        // a grandparent, and the pedigree numbers
        let abu = set_person(&doc, None, &d("Rosa", "Pérez", "f", "1920"), 1).unwrap();
        add_parent(&doc, &ana, &abu, 1).unwrap();
        let ped = Tree::read(&doc).pedigree(&sol, 4);
        assert!(ped.contains(&(1, sol.clone())));
        assert!(ped.iter().any(|(n, p)| *n >= 4 && *p == abu)); // pinned: Ahnentafel numbering
        let desc = Tree::read(&doc).descendants(&abu, 5);
        assert_eq!(desc.iter().map(|(g, p, _)| (*g, p.clone())).collect::<Vec<_>>(), vec![(1, ana.clone()), (2, leo), (2, sol.clone())]);
        // nobody can become their own ancestor
        assert!(add_parent(&doc, &abu, &sol, 1).is_err()); // pinned: no loops
    }

    #[test]
    fn two_relatives_add_children_at_once_and_both_stay() {
        let a = LoroDoc::new();
        let mum = set_person(&a, None, &d("Marta", "Ruiz", "f", ""), 1).unwrap();
        let fam = add_family(&a, &mum, "", 1).unwrap();
        let b = LoroDoc::new();
        b.import(&a.export(loro::ExportMode::Snapshot).unwrap()).unwrap();
        let k1 = set_person(&a, None, &d("Uno", "Ruiz", "", ""), 2).unwrap();
        set_parents(&a, &k1, &fam).unwrap();
        let k2 = set_person(&b, None, &d("Dos", "Ruiz", "", ""), 2).unwrap();
        set_parents(&b, &k2, &fam).unwrap();
        a.import(&b.export(loro::ExportMode::Snapshot).unwrap()).unwrap();
        assert_eq!(Tree::read(&a).children_of(&fam).len(), 2); // pinned: children point at the family, so both stay
    }

    #[test]
    fn gedcom_round_trip_and_json_backup() {
        let doc = LoroDoc::new();
        let ana = set_person(&doc, None, &Draft { notes: "Line one\nLine two".into(), bplace: "Rosario".into(), ..d("Ana María", "Pérez", "f", "~1950-03") }, 1).unwrap();
        let luis = set_person(&doc, None, &Draft { died: "2001".into(), ..d("Luis", "Gómez", "m", "1948-12-01") }, 1).unwrap();
        let sol = set_person(&doc, None, &d("Sol", "Gómez", "f", "1975"), 1).unwrap();
        add_child(&doc, &ana, &luis, &sol, 1).unwrap();
        let g = export_gedcom(&doc, "Raices", false, 2026);
        assert!(g.starts_with("0 HEAD") && g.ends_with("0 TRLR\n") && g.contains("2 VERS 5.5.1"));
        let back = LoroDoc::new();
        let r = import_gedcom(&back, &g, 5, false).unwrap();
        assert_eq!((r.added, r.families), (3, 1));
        let ps = people(&back);
        let ana2 = ps.iter().find(|p| p.given == "Ana María").unwrap();
        assert_eq!((ana2.born.as_str(), ana2.bplace.as_str(), ana2.notes.as_str()), ("~1950-03", "Rosario", "Line one\nLine two")); // pinned: GEDCOM keeps dates, places, notes
        let luis2 = ps.iter().find(|p| p.given == "Luis").unwrap();
        assert!(luis2.dead && luis2.died == "2001");
        let sol2 = ps.iter().find(|p| p.given == "Sol").unwrap();
        let t = Tree::read(&back);
        let (a, b, _) = t.parents(&sol2.id);
        assert_eq!(BTreeSet::from([a, b]), BTreeSet::from([ana2.id.clone(), luis2.id.clone()]));
        // JSON backup: twice adds nothing the second time
        let j = export_json(&doc);
        let other = LoroDoc::new();
        assert_eq!(import_json(&other, &j, 9).unwrap().added, 3);
        assert_eq!(import_json(&other, &j, 9).unwrap().same, 3); // pinned: the same backup twice adds nothing
        assert_eq!(Tree::read(&other).parents(&sol).2.is_empty(), false);
    }

    #[test]
    fn deleted_people_leave_the_views_and_come_back() {
        let doc = LoroDoc::new();
        let a = set_person(&doc, None, &d("A", "X", "", ""), 1).unwrap();
        let b = set_person(&doc, None, &d("B", "X", "", ""), 1).unwrap();
        add_partner(&doc, &a, &b, false, 1).unwrap();
        delete_person(&doc, &b, 2, false).unwrap();
        assert_eq!(people(&doc).len(), 1);
        assert!(Tree::read(&doc).partners(&a).is_empty()); // pinned: a couple with a deleted partner and no children isn't shown
        assert_eq!(gone_people(&doc).len(), 1);
        delete_person(&doc, &b, 3, true).unwrap();
        assert_eq!(Tree::read(&doc).partners(&a)[0].1, b);
    }

    #[test]
    fn parents_are_placed_by_sex_not_by_the_order_they_were_added() {
        let doc = LoroDoc::new();
        let ana = set_person(&doc, None, &d("Ana", "Gómez", "f", "1990"), 1).unwrap();
        let laura = set_person(&doc, None, &d("Laura", "Ruiz", "f", "1965"), 1).unwrap();
        let abuela = set_person(&doc, None, &d("Marta", "Díaz", "f", "1940"), 1).unwrap();
        add_parent(&doc, &ana, &laura, 1).unwrap(); // the mother first, alone
        add_parent(&doc, &laura, &abuela, 1).unwrap();
        let ped = Tree::read(&doc).pedigree(&ana, 3);
        assert!(ped.contains(&(3, laura.clone()))); // pinned: a mother alone sits at 2n+1 (3 = mother)
        assert!(ped.contains(&(7, abuela.clone()))); // pinned: 7 = mother's mother
        let pepe = set_person(&doc, None, &d("Pepe", "Gómez", "m", "1960"), 1).unwrap();
        add_parent(&doc, &ana, &pepe, 1).unwrap();
        let ped = Tree::read(&doc).pedigree(&ana, 2);
        assert!(ped.contains(&(2, pepe)) && ped.contains(&(3, laura))); // pinned: father 2, mother 3
    }

    #[test]
    fn a_second_partner_is_not_made_a_parent_and_not_a_couple_keeps_the_children() {
        let doc = LoroDoc::new();
        let ana = set_person(&doc, None, &d("Ana", "Ruiz", "f", "1990"), 1).unwrap();
        let laura = set_person(&doc, None, &d("Laura", "Ruiz", "f", "1965"), 1).unwrap();
        let diego = set_person(&doc, None, &d("Diego", "Sanz", "m", "1962"), 1).unwrap();
        add_parent(&doc, &ana, &laura, 1).unwrap();
        let leo = set_person(&doc, None, &d("Leo", "Ruiz", "m", "1992"), 1).unwrap();
        add_parent(&doc, &leo, &laura, 1).unwrap();
        assert_eq!(Tree::read(&doc).siblings(&ana), vec![leo.clone()]); // pinned: one mother, other parent not known: siblings
        let doc2 = LoroDoc::new();
        doc2.import(&doc.export(loro::ExportMode::Snapshot).unwrap()).unwrap();
        let f = add_partner(&doc, &laura, &diego, false, 1).unwrap();
        let t = Tree::read(&doc);
        let (a, b, _) = t.parents(&ana);
        assert_eq!((a.as_str(), b), ("", laura.clone())); // pinned: Diego is only Laura's partner
        assert!(t.children_of(&f).is_empty());
        // "Ana and Leo are Diego's too": he joins their family
        let f2 = add_partner(&doc2, &laura, &diego, true, 1).unwrap();
        let t2 = Tree::read(&doc2);
        assert_eq!((t2.parents(&ana).0, t2.parents(&leo).0), (diego.clone(), diego.clone()));
        // not a couple: the children stay with Laura
        assert!(leave_couple(&doc2, &f2, &laura, 2).unwrap());
        let (a, b, _) = Tree::read(&doc2).parents(&ana);
        assert_eq!((a.as_str(), b), ("", laura.clone())); // pinned: the children keep the parent who stays
        // a couple with no children goes whole
        assert!(!leave_couple(&doc, &f, &laura, 2).unwrap());
        assert!(family(&doc, &f).is_none());
    }

    #[test]
    fn one_parent_off_keeps_the_other_and_the_siblings() {
        let doc = LoroDoc::new();
        let mum = set_person(&doc, None, &d("Rosa", "Pérez", "f", "1930"), 1).unwrap();
        let dad = set_person(&doc, None, &d("José", "Pérez", "m", "1928"), 1).unwrap();
        let a = set_person(&doc, None, &d("A", "Pérez", "", ""), 1).unwrap();
        let b = set_person(&doc, None, &d("B", "Pérez", "", ""), 1).unwrap();
        let f = add_partner(&doc, &mum, &dad, false, 1).unwrap();
        add_child(&doc, &mum, &dad, &a, 1).unwrap();
        add_child(&doc, &mum, &dad, &b, 1).unwrap();
        remove_parent(&doc, &a, &dad, 2).unwrap();
        let t = Tree::read(&doc);
        assert_eq!(t.parents(&a).1, mum); // pinned: the other parent stays
        assert_eq!(t.parents(&a).0, "");
        assert_eq!(t.parents(&b).2, f); // pinned: the brother keeps both
    }

    #[test]
    fn the_same_person_twice_is_found_merged_and_unmerged() {
        let doc = LoroDoc::new();
        let r1 = set_person(&doc, None, &Draft { bplace: "Córdoba".into(), ..d("Rosa", "Pérez", "f", "1931") }, 1).unwrap();
        let r2 = set_person(&doc, None, &Draft { notes: "Cooked for everyone".into(), ..d("Rosa María", "Perez", "", "~1932") }, 1).unwrap();
        let k1 = set_person(&doc, None, &d("Uno", "García", "", "1955"), 1).unwrap();
        let k2 = set_person(&doc, None, &d("Dos", "García", "", "1958"), 1).unwrap();
        let jose = set_person(&doc, None, &d("José", "García", "m", "1929"), 1).unwrap();
        add_child(&doc, &r1, &jose, &k1, 1).unwrap();
        add_child(&doc, &r2, &jose, &k2, 1).unwrap();
        assert_eq!(likely_same(&doc, &d("rosa", "PEREZ", "", "1930"), "").len(), 2); // pinned: accents, case, years within 2
        let dup = duplicates(&doc);
        assert_eq!((dup.len(), BTreeSet::from([dup[0].0.clone(), dup[0].1.clone()])), (1, BTreeSet::from([r1.clone(), r2.clone()])));
        let undo = merge_people(&doc, &r1, &r2, 5).unwrap();
        let t = Tree::read(&doc);
        assert!(t.people.get(&r2).is_none());
        let rosa = &t.people[&r1];
        assert_eq!((rosa.notes.as_str(), rosa.bplace.as_str()), ("Cooked for everyone", "Córdoba"));
        assert_eq!(t.parents(&k1).2, t.parents(&k2).2); // pinned: the two couples became one
        assert_eq!(t.partners(&jose).len(), 1);
        undo_merge(&doc, &undo).unwrap();
        let t = Tree::read(&doc);
        assert!(t.people.contains_key(&r2)); // pinned: Undo brings both back as they were
        assert_ne!(t.parents(&k1).2, t.parents(&k2).2);
        assert_eq!(t.people[&r1].notes, "");
        mark_different(&doc, &r1, &r2).unwrap();
        assert!(duplicates(&doc).is_empty());
    }

    #[test]
    fn importing_the_same_gedcom_twice_adds_nothing_and_undo_takes_it_back() {
        let g = "0 HEAD\n1 CHAR UTF-8\n0 @I1@ INDI\n1 NAME Juan /Pérez/\n1 SEX M\n1 BAPM\n2 DATE 12 MAR 1890\n2 PLAC Córdoba\n1 OCCU Herrero\n\
                 1 NAME Juancho /Pérez/\n0 @I2@ INDI\n1 NAME Rosa /Díaz/\n2 _MARNM Rosa de Pérez\n1 BIRT\n2 DATE BEF 1895\n1 BURI\n2 DATE 1960\n\
                 0 @F1@ FAM\n1 HUSB @I1@\n1 WIFE @I2@\n0 @S1@ SOUR\n1 TITL Parish\n0 TRLR\n";
        let doc = LoroDoc::new();
        assert_eq!(peek_gedcom(&doc, g).unwrap().new_people, 2);
        let r = import_gedcom(&doc, g, 1, true).unwrap();
        assert_eq!((r.added, r.families, r.sources), (2, 1, 1));
        let ps = people(&doc);
        let juan = ps.iter().find(|p| p.given == "Juan").unwrap();
        assert_eq!((juan.born.as_str(), juan.bplace.as_str()), ("~1890-03-12", "Córdoba")); // pinned: a baptism stands for the birth
        assert!(juan.notes.contains("Ocupación: Herrero") && juan.aka == "Juancho Pérez");
        let rosa = ps.iter().find(|p| p.given == "Rosa").unwrap();
        assert!(rosa.dead && rosa.died == "~1960" && rosa.aka == "Rosa de Pérez" && rosa.notes.contains("BEF 1895"));
        assert_eq!(peek_gedcom(&doc, g).unwrap().new_people, 0);
        let again = import_gedcom(&doc, g, 2, true).unwrap();
        assert_eq!((again.added, again.same, again.families), (0, 2, 0)); // pinned: the same file twice adds nothing
        undo_import(&doc, &r.people_ids, &r.family_ids, 3).unwrap();
        assert!(people(&doc).is_empty());
    }

    #[test]
    fn gedcom_files_in_other_character_sets() {
        let mut ansel = b"0 HEAD\n1 CHAR ANSEL\n0 @I1@ INDI\n1 NAME Jos".to_vec();
        ansel.extend([0xE2, b'e', b' ', b'/', b'M', b'u', 0xE4, b'n', b'o', b'z', b'/', b'\n']);
        assert!(decode_gedcom(&ansel).contains("José /Muñoz/")); // pinned: ANSEL accents come before the letter
        let ansi: Vec<u8> = b"0 HEAD\n1 CHAR ANSI\n0 @I1@ INDI\n1 NAME P".iter().copied().chain([0xE9]).chain(*b"rez\n").collect();
        assert!(decode_gedcom(&ansi).contains("Pérez"));
        let mut u16 = vec![0xFF, 0xFE];
        for c in "0 HEAD\n1 NAME Peña\n".encode_utf16() {
            u16.extend(c.to_le_bytes());
        }
        assert!(decode_gedcom(&u16).contains("Peña") && looks_like_gedcom(&u16));
    }

    #[test]
    fn how_two_people_are_related() {
        let doc = LoroDoc::new();
        let p = |g: &str, s: &str| set_person(&doc, None, &d(g, "X", s, ""), 1).unwrap();
        let (gp1, gp2, a1, a2, c1, c2, wife) = (p("Abuelo", "m"), p("Abuela", "f"), p("Tío", "m"), p("Madre", "f"), p("Ana", "f"), p("Primo", "m"), p("Esposa", "f"));
        add_child(&doc, &gp1, &gp2, &a1, 1).unwrap();
        add_child(&doc, &gp1, &gp2, &a2, 1).unwrap();
        add_parent(&doc, &c1, &a2, 1).unwrap();
        add_parent(&doc, &c2, &a1, 1).unwrap();
        add_partner(&doc, &c2, &wife, false, 1).unwrap();
        let t = Tree::read(&doc);
        let r = t.relation(&c1, &c2).unwrap();
        assert_eq!((r.kind.as_str(), r.up_a, r.up_b, r.common.len()), ("blood", 2, 2, 2)); // pinned: first cousins through both grandparents
        assert_eq!(r.path.first(), Some(&c1));
        assert_eq!(r.path.last(), Some(&c2));
        assert_eq!(t.relation(&c1, &a1).map(|r| (r.up_a, r.up_b)), Some((2, 1))); // uncle
        let w = t.relation(&c1, &wife).unwrap();
        assert_eq!((w.kind.as_str(), w.via.as_str()), ("partner_of_relative", c2.as_str()));
    }

    #[test]
    fn a_private_export_leaves_out_living_peoples_details() {
        let doc = LoroDoc::new();
        set_person(&doc, None, &Draft { bplace: "Rosario".into(), notes: "Kid".into(), ..d("Sol", "Gómez", "f", "2015-04-02") }, 1).unwrap();
        set_person(&doc, None, &Draft { died: "1990".into(), ..d("Juan", "Gómez", "m", "1900") }, 1).unwrap();
        let g = export_gedcom(&doc, "Raices", true, 2026);
        assert!(g.contains("Sol /Gómez/") && !g.contains("Rosario") && !g.contains("APR 2015") && !g.contains("Kid")); // pinned: living = name only
        assert!(g.contains("2 DATE 1900")); // the dead keep their dates
        assert!(export_gedcom(&doc, "Raices", false, 2026).contains("Rosario"));
    }
}
