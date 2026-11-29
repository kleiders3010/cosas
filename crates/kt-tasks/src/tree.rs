//! Raíces: a family tree shared by a family (the tree domain on top of a list document; Olla's kitchen and Hoy's
//! entries had the same place).
//!
//! Schema (root maps of the document, carried through epochs and rebases like any root map):
//! - `meta`: `name` (the tree)
//! - `person`: person id -> map { `given`, `family` (surname), `sex` ("f" | "m" | "" = not said), `born` / `died`
//!   ([`clean_when`]: "1950", "1950-03", "1950-03-12", "~1950" = about), `bplace`, `dplace`, `dead` (1 = has died,
//!   even with no date), `notes`, `fam` (the family id of their parents, "" = not known), `created`, `edited` (ms),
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

    /// The two parents of `id` (each "" when not known) and their family id ("" = none).
    pub fn parents(&self, id: &str) -> (String, String, String) {
        match self.people.get(id).and_then(|p| self.families.get(&p.parents)) {
            Some(f) => (f.a.clone(), f.b.clone(), f.id.clone()),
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

/// People with every word of `query` in their names, places, dates or notes (case and accents ignored).
pub fn search(v: &[Person], query: &str) -> Vec<Person> {
    let words: Vec<String> = fold(query).split_whitespace().map(str::to_string).collect();
    v.iter()
        .filter(|p| {
            let hay = fold(&format!("{} {} {} {} {} {} {}", p.given, p.family, p.born, p.bplace, p.died, p.dplace, p.notes));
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
    let f = add_family(doc, parent, "", now_ms)?;
    set_parents(doc, child_id, &f)?;
    Ok(f)
}

/// A partner for `id`: a new family of the two. Returns its id.
pub fn add_partner(doc: &LoroDoc, id: &str, partner: &str, now_ms: u64) -> Result<String> {
    alive(doc, id)?;
    alive(doc, partner)?;
    let t = Tree::read(doc);
    if let Some((f, _)) = t.partners(id).into_iter().find(|(_, other)| other == partner) {
        return Ok(f);
    }
    // one known parent with children and no partner yet: the partner joins that family
    if let Some((f, _)) = t.partners(id).into_iter().find(|(_, other)| other.is_empty()) {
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

/// Who wrote what is not shown in a tree: nothing to keep across a rebuild.
pub fn kept_authors(_before: &LoroDoc, _prior: &Authors) -> Vec<u8> {
    Vec::new()
}

// ---------- JSON backup ----------

/// The whole tree as JSON: `{"app":"raices","v":1,"people":[...],"families":[...]}`.
pub fn export_json(doc: &LoroDoc) -> String {
    let people: Vec<serde_json::Value> = people(doc)
        .iter()
        .map(|p| serde_json::json!({"id": p.id, "given": p.given, "family": p.family, "sex": p.sex, "born": p.born, "bplace": p.bplace, "died": p.died, "dplace": p.dplace, "dead": p.dead, "notes": p.notes, "parents": p.parents, "created": p.created, "edited": p.edited}))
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
}

/// Write one person with a given id (import keeps the file's ids, so a second import of the same file adds nothing).
fn put_person(doc: &LoroDoc, id: &str, d: &Draft, parents: &str, created: i64, edited: i64) -> Result<()> {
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
        ("fam", parents.to_string()),
    ] {
        m.insert(k, v.as_str()).map_err(loro)?;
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
        let d = Draft { given: st(x, "given"), family: st(x, "family"), sex: st(x, "sex"), born: st(x, "born"), bplace: st(x, "bplace"), died: st(x, "died"), dplace: st(x, "dplace"), dead: x.get("dead").and_then(|b| b.as_bool()).unwrap_or(false), notes: st(x, "notes") };
        if crate::clean_to(&d.given, MAX_NAME).is_empty() && crate::clean_to(&d.family, MAX_NAME).is_empty() {
            r.skipped += 1;
            continue;
        }
        let id = if our_id(&id) { id } else { new_id() };
        let parents = st(x, "parents").to_ascii_lowercase();
        let created = x.get("created").and_then(|y| y.as_i64()).filter(|c| *c > 0).unwrap_or(now_ms as i64);
        put_person(doc, &id, &d, if our_id(&parents) { &parents } else { "" }, created, x.get("edited").and_then(|y| y.as_i64()).unwrap_or(created))?;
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

/// The whole tree as GEDCOM 5.5.1 (UTF-8): INDI with NAME/SEX/BIRT/DEAT/NOTE/FAMC/FAMS, FAM with HUSB/WIFE/CHIL/MARR/DIV.
pub fn export_gedcom(doc: &LoroDoc, source: &str) -> String {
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
        match p.sex.as_str() {
            "f" => o.push_str("1 SEX F\n"),
            "m" => o.push_str("1 SEX M\n"),
            _ => o.push_str("1 SEX U\n"),
        }
        for (tag, when, place, on) in [("BIRT", &p.born, &p.bplace, !p.born.is_empty() || !p.bplace.is_empty()), ("DEAT", &p.died, &p.dplace, p.dead)] {
            if !on {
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
        if !p.notes.is_empty() {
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

#[derive(Default)]
struct GPerson {
    d: Draft,
    famc: String,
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

/// Add the people and families of a GEDCOM file (5.5 / 5.5.1, from any family tree program). Every person is
/// added as new (GEDCOM ids are the other program's, not ours). Returns how many came in.
pub fn import_gedcom(doc: &LoroDoc, text: &str, now_ms: u64) -> Result<Imported> {
    let text = text.trim_start_matches('\u{feff}');
    if !text.trim_start().starts_with("0 HEAD") && !text.trim_start().starts_with("0 @") {
        return Err(Error::Invalid("not a GEDCOM file".into()));
    }
    let mut people: Vec<(String, GPerson)> = Vec::new();
    let mut fams: Vec<(String, GFam)> = Vec::new();
    // what record and which event we are in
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
                "INDI" if a.starts_with('@') => { people.push((a.to_string(), GPerson::default())); Rec::Indi }
                "FAM" if a.starts_with('@') => { fams.push((a.to_string(), GFam::default())); Rec::Fam }
                _ => Rec::None,
            };
            if people.len() > MAX_PEOPLE || fams.len() > MAX_FAMILIES {
                return Err(Error::Invalid("too many people".into()));
            }
            continue;
        }
        let (tag, val) = (a, rest);
        if level == 1 {
            event = tag.to_string();
            last_text = None;
        }
        match rec {
            Rec::Indi => {
                let p = &mut people.last_mut().unwrap().1;
                match (level, tag) {
                    (1, "NAME") => {
                        if p.d.given.is_empty() && p.d.family.is_empty() {
                            let (g, rest) = val.split_once('/').unwrap_or((val, ""));
                            let (f, after) = rest.split_once('/').unwrap_or((rest, ""));
                            p.d.given = format!("{} {}", g.trim(), after.trim()).trim().to_string();
                            p.d.family = f.trim().to_string();
                        }
                    }
                    (1, "SEX") => p.d.sex = clean_sex(val),
                    (1, "DEAT") => p.d.dead = true,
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
                    (2, "DATE") if event == "BIRT" => p.d.born = date_from_gedcom(val),
                    (2, "DATE") if event == "DEAT" => p.d.died = date_from_gedcom(val),
                    (2, "PLAC") if event == "BIRT" => p.d.bplace = val.trim().to_string(),
                    (2, "PLAC") if event == "DEAT" => p.d.dplace = val.trim().to_string(),
                    _ => {}
                }
            }
            Rec::Fam => {
                let f = &mut fams.last_mut().unwrap().1;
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
    let mut r = Imported::default();
    let mut ours: HashMap<String, String> = HashMap::new();
    for (gid, p) in &people {
        if crate::clean_to(&p.d.given, MAX_NAME).is_empty() && crate::clean_to(&p.d.family, MAX_NAME).is_empty() {
            r.skipped += 1;
            continue;
        }
        let id = new_id();
        put_person(doc, &id, &p.d, "", now_ms as i64, now_ms as i64)?;
        ours.insert(gid.clone(), id);
        r.added += 1;
    }
    let mut fam_ours: HashMap<String, String> = HashMap::new();
    for (gid, f) in &fams {
        let get = |x: &str| ours.get(x).cloned().unwrap_or_default();
        let id = new_id();
        put_family(doc, &id, &Family { id: id.clone(), a: get(&f.a), b: get(&f.b), wed: f.wed.clone(), place: f.place.clone(), ended: f.ended })?;
        fam_ours.insert(gid.clone(), id.clone());
        r.families += 1;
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
    for (gid, p) in &people {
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
        let fam = add_partner(&doc, &ana, &luis, 1).unwrap();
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
        let g = export_gedcom(&doc, "Raices");
        assert!(g.starts_with("0 HEAD") && g.ends_with("0 TRLR\n") && g.contains("2 VERS 5.5.1"));
        let back = LoroDoc::new();
        let r = import_gedcom(&back, &g, 5).unwrap();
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
        add_partner(&doc, &a, &b, 1).unwrap();
        delete_person(&doc, &b, 2, false).unwrap();
        assert_eq!(people(&doc).len(), 1);
        assert_eq!(Tree::read(&doc).partners(&a)[0].1, "");
        delete_person(&doc, &b, 3, true).unwrap();
        assert_eq!(Tree::read(&doc).partners(&a)[0].1, b);
    }
}
