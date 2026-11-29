//! Raices: a kitchen's recipes, meal plan and shopping list (the kitchen domain on top of a list document; Cada's
//! things/log and Hoy's entries had the same place).
//!
//! Schema (root maps of the document, carried through epochs and rebases like any root map):
//! - `meta`: `name` (the kitchen)
//! - `recipe`: recipe id -> map { `name`, `serves` (0 = not said), `mins` (total time, 0 = not said), `ing`
//!   (ingredients, one per line; a line ending in ':' is a heading), `steps` (one per line), `tags` (space-separated,
//!   lowercase), `src` (the page it came from), `notes`, `created`, `edited` (ms), `gone` (ms when deleted; 0 = here) }
//! - `plan`: meal id -> map { `d` (day "YYYY-MM-DD"), `meal` ([`MEALS`]), `r` (recipe id, "" = free text), `text`
//!   (free text, or a note), `serves` (0 = the recipe's own), `at` (ms) }
//! - `shop`: item id -> map { `name` (the line as shown, "2 cups flour"), `done` (ms when ticked; 0 = to buy), `r`
//!   (recipe id it came from, ""), `order` (f64), `at` (ms) }
//!
//! Text fields are plain strings (Hoy's reason: rebuilds copy root maps as values); each field is only written when
//! it changed, so two people editing different fields of one recipe both keep theirs. Plan meals and shopping items
//! are deleted for real (small, many); recipes are marked gone so Undo and backups can bring them back.

use std::collections::BTreeSet;

use loro::{LoroDoc, LoroMap, LoroValue, ValueOrContainer};
use rand::RngCore;

use crate::{loro, Error, Result};
pub use kt_engine::replica::Authors;

pub const MAX_NAME: usize = 200;
/// Longest ingredients / steps / notes text (characters).
pub const MAX_TEXT: usize = 50_000;
pub const MAX_LINE: usize = 500;
pub const MAX_TAG: usize = 40;
pub const MAX_TAGS: usize = 20;
pub const MAX_RECIPES: usize = 20_000;
pub const MAX_MEALS: usize = 20_000;
pub const MAX_ITEMS: usize = 2_000;
pub const MAX_SERVES: i64 = 100;
pub const MAX_MINS: i64 = 10_000;
pub const MEALS: [&str; 4] = ["breakfast", "lunch", "dinner", "other"];

#[derive(Clone, Debug, PartialEq, Eq, Default)]
pub struct Recipe {
    pub id: String,
    pub name: String,
    pub serves: i64,
    pub mins: i64,
    pub ingredients: String,
    pub steps: String,
    pub tags: Vec<String>,
    pub source: String,
    pub notes: String,
    pub created: u64,
    pub edited: u64,
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Meal {
    pub id: String,
    pub day: String,
    pub meal: String,
    pub recipe: String,
    pub text: String,
    pub serves: i64,
    pub at: u64,
}

#[derive(Clone, Debug, PartialEq)]
pub struct Item {
    pub id: String,
    pub name: String,
    pub done: u64,
    pub recipe: String,
    pub order: f64,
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
        _ => 0,
    }
}

fn f(m: &LoroMap, k: &str) -> f64 {
    match m.get(k) {
        Some(ValueOrContainer::Value(LoroValue::Double(v))) if v.is_finite() => v,
        Some(ValueOrContainer::Value(LoroValue::I64(v))) => v as f64,
        _ => 0.0,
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

/// Text as kept: line breaks stay (CR LF and CR become LF, at most two empty lines in a row), tabs become spaces,
/// other control and invisible characters go, the end is trimmed, at most `max` characters.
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

fn clean_tag(t: &str) -> String {
    let t = t.trim().trim_start_matches('#');
    t.chars().filter(|c| c.is_alphanumeric() || *c == '_' || *c == '-').flat_map(char::to_lowercase).take(MAX_TAG).collect()
}

/// Tags from words: '#' optional, lowercase, no repeats, at most [`MAX_TAGS`], in the order given.
pub fn clean_tags<S: AsRef<str>>(v: &[S]) -> Vec<String> {
    let mut seen = BTreeSet::new();
    v.iter().map(|t| clean_tag(t.as_ref())).filter(|t| !t.is_empty() && seen.insert(t.clone())).take(MAX_TAGS).collect()
}

/// Only web addresses are kept as a recipe's source (a `javascript:` or `file:` link is never shown as a link).
pub fn clean_source(u: &str) -> String {
    let u = crate::clean_to(u.trim(), 2000);
    let l = u.to_ascii_lowercase();
    if (l.starts_with("https://") || l.starts_with("http://")) && !u.contains(' ') { u } else { String::new() }
}

/// Lowercase without accents ("Café" and "cafe" are the same word in search and on the list).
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

// ---------- days ----------

/// Days since 0000-03-01 of a real calendar day "YYYY-MM-DD" in the years a plan can mean (1900-2199).
pub fn day_number(d: &str) -> Option<i64> {
    if !crate::valid_day(d) {
        return None;
    }
    let y: i64 = d[0..4].parse().ok()?;
    let m: i64 = d[5..7].parse().ok()?;
    let day: i64 = d[8..10].parse().ok()?;
    if !(1900..=2199).contains(&y) || !(1..=12).contains(&m) || day < 1 || day > days_in_month(y, m) {
        return None;
    }
    let y = if m <= 2 { y - 1 } else { y };
    let era = y.div_euclid(400);
    let yoe = y - era * 400;
    let mp = (m + 9) % 12;
    let doy = (153 * mp + 2) / 5 + day - 1;
    let doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
    Some(era * 146_097 + doe)
}

/// The day [`day_number`] gives `z` for.
pub fn day_of(z: i64) -> String {
    let era = z.div_euclid(146_097);
    let doe = z - era * 146_097;
    let yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let d = doy - (153 * mp + 2) / 5 + 1;
    let m = if mp < 10 { mp + 3 } else { mp - 9 };
    let y = yoe + era * 400 + if m <= 2 { 1 } else { 0 };
    format!("{y:04}-{m:02}-{d:02}")
}

pub fn days_in_month(y: i64, m: i64) -> i64 {
    match m {
        2 if (y % 4 == 0 && y % 100 != 0) || y % 400 == 0 => 29,
        2 => 28,
        4 | 6 | 9 | 11 => 30,
        _ => 31,
    }
}

pub fn valid_date(d: &str) -> bool {
    day_number(d).is_some()
}

/// `day` plus `n` days ("" when `day` isn't a day).
pub fn add_days(day: &str, n: i64) -> String {
    day_number(day).map(|z| day_of(z + n)).unwrap_or_default()
}

/// The Monday of the week `day` is in (weeks start on Monday, as in most of the world and in Spanish calendars).
pub fn week_start(day: &str) -> String {
    // 0000-03-01 (day number 0) was a Wednesday
    day_number(day).map(|z| day_of(z - (z + 2).rem_euclid(7))).unwrap_or_default()
}

// ---------- reading ----------

fn read_recipe(id: String, m: &LoroMap) -> Option<Recipe> {
    if i(m, "gone") != 0 {
        return None;
    }
    let name = crate::clean_to(&s(m, "name"), MAX_NAME);
    if name.is_empty() {
        return None;
    }
    Some(Recipe {
        id,
        name,
        serves: i(m, "serves").clamp(0, MAX_SERVES),
        mins: i(m, "mins").clamp(0, MAX_MINS),
        ingredients: clean_text(&s(m, "ing"), MAX_TEXT),
        steps: clean_text(&s(m, "steps"), MAX_TEXT),
        tags: clean_tags(&s(m, "tags").split(' ').collect::<Vec<_>>()),
        source: clean_source(&s(m, "src")),
        notes: clean_text(&s(m, "notes"), MAX_TEXT),
        created: i(m, "created").max(0) as u64,
        edited: i(m, "edited").max(0) as u64,
    })
}

/// Every recipe that is here, by name (accents and case ignored).
pub fn recipes(doc: &LoroDoc) -> Vec<Recipe> {
    let mut v: Vec<Recipe> = children(doc, "recipe").into_iter().filter_map(|(id, m)| read_recipe(id, &m)).collect();
    v.sort_by(|a, b| (fold(&a.name), &a.id).cmp(&(fold(&b.name), &b.id)));
    v.truncate(MAX_RECIPES);
    v
}

pub fn recipe(doc: &LoroDoc, id: &str) -> Option<Recipe> {
    child(doc, "recipe", id).and_then(|m| read_recipe(id.to_string(), &m))
}

fn read_meal(id: String, m: &LoroMap) -> Option<Meal> {
    let day = s(m, "d");
    let meal = s(m, "meal");
    if !valid_date(&day) || !MEALS.contains(&meal.as_str()) {
        return None;
    }
    let r = s(m, "r");
    let recipe = if our_id(&r) { r } else { String::new() };
    let text = crate::clean_to(&s(m, "text"), MAX_LINE);
    if recipe.is_empty() && text.is_empty() {
        return None;
    }
    Some(Meal { id, day, meal, recipe, text, serves: i(m, "serves").clamp(0, MAX_SERVES), at: i(m, "at").max(0) as u64 })
}

/// The meals planned from `from` to `to` (both included), by day, then breakfast..other, then when added.
pub fn plan(doc: &LoroDoc, from: &str, to: &str) -> Vec<Meal> {
    let mut v: Vec<Meal> = children(doc, "plan").into_iter().filter_map(|(id, m)| read_meal(id, &m)).filter(|x| x.day.as_str() >= from && x.day.as_str() <= to).collect();
    let rank = |m: &str| MEALS.iter().position(|x| *x == m).unwrap_or(9);
    v.sort_by(|a, b| (&a.day, rank(&a.meal), a.at, &a.id).cmp(&(&b.day, rank(&b.meal), b.at, &b.id)));
    v.truncate(MAX_MEALS);
    v
}

fn read_item(id: String, m: &LoroMap) -> Option<Item> {
    let name = crate::clean_to(&s(m, "name"), MAX_LINE);
    if name.is_empty() {
        return None;
    }
    Some(Item { id, name, done: i(m, "done").max(0) as u64, recipe: recipe_ids(&s(m, "r")).join(" "), order: f(m, "order") })
}

/// The shopping list: items to buy in the order added, then ticked ones (latest ticked first).
pub fn items(doc: &LoroDoc) -> Vec<Item> {
    let mut v: Vec<Item> = children(doc, "shop").into_iter().filter_map(|(id, m)| read_item(id, &m)).collect();
    v.sort_by(|a, b| (a.done > 0).cmp(&(b.done > 0)).then(b.done.cmp(&a.done)).then(a.order.total_cmp(&b.order)).then(a.id.cmp(&b.id)));
    v.truncate(MAX_ITEMS);
    v
}

pub fn kitchen_name(doc: &LoroDoc) -> String {
    match doc.get_map("meta").get("name") {
        Some(ValueOrContainer::Value(LoroValue::String(v))) => crate::clean_to(&v, MAX_NAME),
        _ => String::new(),
    }
}

/// Recipes with every word of `query` in the name, ingredients, tags or notes (case and accents ignored), and the
/// tag `tag` ("" = any).
pub fn search(v: &[Recipe], query: &str, tag: &str) -> Vec<Recipe> {
    let words: Vec<String> = fold(query).split_whitespace().map(str::to_string).collect();
    let tag = clean_tag(tag);
    v.iter()
        .filter(|r| tag.is_empty() || r.tags.contains(&tag))
        .filter(|r| {
            let hay = fold(&format!("{}\n{}\n{}\n{}", r.name, r.ingredients, r.tags.join(" "), r.notes));
            words.iter().all(|w| hay.contains(w.as_str()))
        })
        .cloned()
        .collect()
}

/// Every tag with how many recipes have it, most used first.
pub fn tag_counts(v: &[Recipe]) -> Vec<(String, usize)> {
    let mut m = std::collections::BTreeMap::<String, usize>::new();
    for r in v {
        for t in &r.tags {
            *m.entry(t.clone()).or_default() += 1;
        }
    }
    let mut out: Vec<(String, usize)> = m.into_iter().collect();
    out.sort_by(|a, b| b.1.cmp(&a.1).then(a.0.cmp(&b.0)));
    out
}

/// The ingredient lines of a recipe that are things to buy (no empty lines, no headings ending in ':').
pub fn ingredient_lines(ingredients: &str) -> Vec<String> {
    ingredients.lines().map(|l| l.trim().trim_start_matches(['-', '*', '•', '·']).trim().to_string()).filter(|l| !l.is_empty() && !l.ends_with(':')).collect()
}

// ---------- amounts ----------

const VULGAR: [(char, f64); 15] = [
    ('½', 0.5), ('⅓', 1.0 / 3.0), ('⅔', 2.0 / 3.0), ('¼', 0.25), ('¾', 0.75), ('⅕', 0.2), ('⅖', 0.4), ('⅗', 0.6), ('⅘', 0.8),
    ('⅙', 1.0 / 6.0), ('⅚', 5.0 / 6.0), ('⅛', 0.125), ('⅜', 0.375), ('⅝', 0.625), ('⅞', 0.875),
];

/// A number at the start of `s` ("2", "1.5", "1,5", "1/2", "1 1/2", "1½", "½"): its value and how many bytes it took.
fn lead_number(s: &str) -> Option<(f64, usize)> {
    let b = s.as_bytes();
    let mut k = 0;
    let int = |k: &mut usize| -> Option<f64> {
        let st = *k;
        while *k < b.len() && b[*k].is_ascii_digit() {
            *k += 1;
        }
        (*k > st && *k - st <= 6).then(|| s[st..*k].parse().ok()).flatten()
    };
    let vulgar = |k: usize| -> Option<(f64, usize)> { s[k..].chars().next().and_then(|c| VULGAR.iter().find(|v| v.0 == c).map(|v| (v.1, c.len_utf8()))) };
    if let Some((v, n)) = vulgar(0) {
        return Some((v, n));
    }
    let a = int(&mut k)?;
    // decimal: 1.5 / 1,5 (a comma followed by exactly 1-2 digits and no more: "1,5 kg"; "1,000" isn't a decimal)
    if k < b.len() && (b[k] == b'.' || b[k] == b',') {
        let mut j = k + 1;
        let st = j;
        while j < b.len() && b[j].is_ascii_digit() {
            j += 1;
        }
        if j > st && j - st <= 2 {
            let frac: f64 = format!("0.{}", &s[st..j]).parse().ok()?;
            return Some((a + frac, j));
        }
    }
    // a/b
    if k < b.len() && b[k] == b'/' {
        let mut j = k + 1;
        let d = int(&mut j)?;
        return (d > 0.0).then_some((a / d, j));
    }
    // 1½ / 1 ½ / 1 1/2
    let mut j = k;
    if j < b.len() && b[j] == b' ' {
        j += 1;
    }
    if let Some((v, n)) = vulgar(j) {
        return Some((a + v, j + n));
    }
    if j > k {
        let mut q = j;
        if let Some(n) = int(&mut q) {
            if q < b.len() && b[q] == b'/' {
                let mut r = q + 1;
                if let Some(d) = int(&mut r) {
                    if d > n && n > 0.0 {
                        return Some((a + n / d, r));
                    }
                }
            }
        }
    }
    Some((a, k))
}

/// A quantity as people write it: halves, thirds and quarters as fractions ("1 1/2"), others with at most two
/// decimals, `comma` for a decimal comma.
pub fn show_amount(v: f64, comma: bool) -> String {
    let whole = v.floor();
    let frac = v - whole;
    for (d, txt) in [(0.25, "1/4"), (1.0 / 3.0, "1/3"), (0.5, "1/2"), (2.0 / 3.0, "2/3"), (0.75, "3/4")] {
        if (frac - d).abs() < 0.02 && v < 10.0 {
            return if whole == 0.0 { txt.to_string() } else { format!("{whole} {txt}") };
        }
    }
    let r = if v >= 10.0 { v.round() } else { (v * 100.0).round() / 100.0 };
    let t = format!("{r}");
    if comma { t.replace('.', ",") } else { t }
}

/// One ingredient line for `factor` times the servings: the amount at its start is multiplied ("2 cups" x 1.5 ->
/// "3 cups"; "2-3 cloves" -> both ends). A line with no amount at its start is left as it is.
pub fn scale_line(line: &str, factor: f64) -> String {
    if !(factor.is_finite() && factor > 0.0) || (factor - 1.0).abs() < 1e-9 {
        return line.to_string();
    }
    let t = line.trim_start();
    let Some((a, n)) = lead_number(t) else { return line.to_string() };
    let comma = t[..n].contains(',');
    let mut out = show_amount(a * factor, comma);
    let mut rest = &t[n..];
    // a range: "2-3", "2 - 3", "2 to 3", "2 a 3"
    for sep in ["-", " - ", "–", " to ", " a "] {
        if let Some(r) = rest.strip_prefix(sep) {
            if let Some((b, m)) = lead_number(r) {
                out.push_str(sep);
                out.push_str(&show_amount(b * factor, comma));
                rest = &r[m..];
                break;
            }
        }
    }
    out.push_str(rest);
    out
}

/// How many times the recipe's servings `want` is (1 when either is not said).
pub fn factor(recipe_serves: i64, want: i64) -> f64 {
    if recipe_serves > 0 && want > 0 { want as f64 / recipe_serves as f64 } else { 1.0 }
}

// ---------- writing: recipes ----------

#[derive(Clone, Debug, PartialEq, Eq, Default)]
pub struct Draft {
    pub name: String,
    pub serves: i64,
    pub mins: i64,
    pub ingredients: String,
    pub steps: String,
    pub tags: Vec<String>,
    pub source: String,
    pub notes: String,
}

/// Create (id None) or change a recipe. Only fields that changed are written. Returns its id.
pub fn set_recipe(doc: &LoroDoc, id: Option<&str>, d: &Draft, now_ms: u64) -> Result<String> {
    let name = crate::clean_to(&d.name, MAX_NAME);
    if name.is_empty() {
        return Err(Error::Invalid("name".into()));
    }
    if !(0..=MAX_SERVES).contains(&d.serves) || !(0..=MAX_MINS).contains(&d.mins) {
        return Err(Error::Invalid("recipe".into()));
    }
    let (id, m) = match id {
        Some(id) => (id.to_string(), child(doc, "recipe", id).filter(|m| i(m, "gone") == 0).ok_or(Error::NotFound)?),
        None => {
            if children(doc, "recipe").len() >= MAX_RECIPES {
                return Err(Error::Invalid("too many recipes".into()));
            }
            let id = new_id();
            let m = doc.get_map("recipe").insert_container(&id, LoroMap::new()).map_err(loro)?;
            m.insert("created", now_ms as i64).map_err(loro)?;
            (id, m)
        }
    };
    let mut changed = false;
    let fields = [
        ("name", name),
        ("ing", clean_text(&d.ingredients, MAX_TEXT)),
        ("steps", clean_text(&d.steps, MAX_TEXT)),
        ("tags", clean_tags(&d.tags).join(" ")),
        ("src", clean_source(&d.source)),
        ("notes", clean_text(&d.notes, MAX_TEXT)),
    ];
    for (k, v) in fields {
        if s(&m, k) != v || m.get(k).is_none() {
            m.insert(k, v.as_str()).map_err(loro)?;
            changed = true;
        }
    }
    for (k, v) in [("serves", d.serves), ("mins", d.mins)] {
        if i(&m, k) != v || m.get(k).is_none() {
            m.insert(k, v).map_err(loro)?;
            changed = true;
        }
    }
    if changed {
        m.insert("edited", now_ms as i64).map_err(loro)?;
    }
    doc.commit();
    Ok(id)
}

/// Delete a recipe (kept marked gone, for Undo and backups; planned meals of it show as "a deleted recipe");
/// `undo` brings it back.
pub fn delete_recipe(doc: &LoroDoc, id: &str, now_ms: u64, undo: bool) -> Result<()> {
    let m = child(doc, "recipe", id).ok_or(Error::NotFound)?;
    m.insert("gone", if undo { 0 } else { now_ms.max(1) as i64 }).map_err(loro)?;
    doc.commit();
    Ok(())
}

// ---------- writing: plan ----------

/// Plan a meal on `day`: a recipe (`recipe` = its id) or a free text. Returns its id.
pub fn add_meal(doc: &LoroDoc, day: &str, meal: &str, recipe: &str, text: &str, serves: i64, now_ms: u64) -> Result<String> {
    let (recipe, text) = check_meal(doc, day, meal, recipe, text, serves)?;
    if children(doc, "plan").len() >= MAX_MEALS {
        return Err(Error::Invalid("too many meals".into()));
    }
    let id = new_id();
    let m = doc.get_map("plan").insert_container(&id, LoroMap::new()).map_err(loro)?;
    for (k, v) in [("d", day.to_string()), ("meal", meal.to_string()), ("r", recipe), ("text", text)] {
        m.insert(k, v.as_str()).map_err(loro)?;
    }
    m.insert("serves", serves).map_err(loro)?;
    m.insert("at", now_ms as i64).map_err(loro)?;
    doc.commit();
    Ok(id)
}

fn check_meal(doc: &LoroDoc, day: &str, meal: &str, recipe: &str, text: &str, serves: i64) -> Result<(String, String)> {
    if !valid_date(day) || !MEALS.contains(&meal) || !(0..=MAX_SERVES).contains(&serves) {
        return Err(Error::Invalid("meal".into()));
    }
    let text = crate::clean_to(text, MAX_LINE);
    if !recipe.is_empty() && self::recipe(doc, recipe).is_none() {
        return Err(Error::NotFound);
    }
    if recipe.is_empty() && text.is_empty() {
        return Err(Error::Invalid("meal".into()));
    }
    Ok((recipe.to_string(), text))
}

/// Move or change a planned meal.
pub fn set_meal(doc: &LoroDoc, id: &str, day: &str, meal: &str, recipe: &str, text: &str, serves: i64) -> Result<()> {
    let m = child(doc, "plan", id).ok_or(Error::NotFound)?;
    let (recipe, text) = check_meal(doc, day, meal, recipe, text, serves)?;
    for (k, v) in [("d", day.to_string()), ("meal", meal.to_string()), ("r", recipe), ("text", text)] {
        if s(&m, k) != v {
            m.insert(k, v.as_str()).map_err(loro)?;
        }
    }
    if i(&m, "serves") != serves {
        m.insert("serves", serves).map_err(loro)?;
    }
    doc.commit();
    Ok(())
}

pub fn delete_meal(doc: &LoroDoc, id: &str) -> Result<()> {
    child(doc, "plan", id).ok_or(Error::NotFound)?;
    doc.get_map("plan").delete(id).map_err(loro)?;
    doc.commit();
    Ok(())
}

/// Put a deleted meal back as it was read (Undo).
pub fn restore_meal(doc: &LoroDoc, x: &Meal) -> Result<()> {
    if !our_id(&x.id) || !valid_date(&x.day) || !MEALS.contains(&x.meal.as_str()) {
        return Err(Error::Invalid("meal".into()));
    }
    let m = doc.get_map("plan").insert_container(&x.id, LoroMap::new()).map_err(loro)?;
    for (k, v) in [("d", &x.day), ("meal", &x.meal), ("r", &x.recipe), ("text", &x.text)] {
        m.insert(k, v.as_str()).map_err(loro)?;
    }
    m.insert("serves", x.serves).map_err(loro)?;
    m.insert("at", x.at as i64).map_err(loro)?;
    doc.commit();
    Ok(())
}

// ---------- writing: shopping list ----------

fn next_order(doc: &LoroDoc) -> f64 {
    children(doc, "shop").iter().map(|(_, m)| f(m, "order")).fold(0.0, f64::max) + 1.0
}

/// The recipe ids an item came from ("r": space-separated; one id in older lists).
pub fn recipe_ids(r: &str) -> Vec<String> {
    let mut v: Vec<String> = Vec::new();
    for t in r.split_whitespace().filter(|t| our_id(t)) {
        if !v.iter().any(|x| x == t) && v.len() < 20 {
            v.push(t.to_string());
        }
    }
    v
}

/// A word for comparing amounts' things: folded, plural ending dropped ("Onions" -> "onion", "tomatoes" -> "tomato",
/// "limones" -> "limon", "cups" -> "cup").
fn singular(w: &str) -> String {
    let w = fold(w);
    if w.chars().count() > 3 {
        if let Some(b) = w.strip_suffix("es") {
            if b.ends_with(|c: char| "oxzhnrld".contains(c)) {
                return b.to_string();
            }
        }
        if let Some(b) = w.strip_suffix('s') {
            if !b.ends_with('s') {
                return b.to_string();
            }
        }
    }
    w
}

/// "2 cups flour" -> (2.0, " cups flour", "cup flour"). None for a line with no amount at its start, or a range
/// ("2-3 cloves"), which can't be added up.
fn amount_parts(line: &str) -> Option<(f64, String, String)> {
    let t = line.trim_start();
    let (a, n) = lead_number(t)?;
    let rest = &t[n..];
    if ["-", "–", " to ", " a ", " - "].iter().any(|p| rest.starts_with(p)) || !rest.starts_with(' ') {
        return None;
    }
    let key = rest.split_whitespace().map(singular).collect::<Vec<_>>().join(" ");
    (!key.is_empty()).then(|| (a, rest.to_string(), key))
}

/// `a` and `b` as one line when they are the same thing with amounts: "1 cup flour" + "2 cups flour" -> "3 cups
/// flour". Two "1 x" lines become "1 x + 1 x" (the words may only be right for one). None when they aren't the same.
fn add_up(a: &str, b: &str) -> Option<String> {
    let (x, xr, xk) = amount_parts(a)?;
    let (y, yr, yk) = amount_parts(b)?;
    if xk != yk {
        return None;
    }
    if (x - 1.0).abs() < 1e-9 && (y - 1.0).abs() < 1e-9 {
        return Some(format!("{} + {}", a.trim(), b.trim()));
    }
    let comma = a.trim_start().split(' ').next().is_some_and(|w| w.contains(',')) || b.trim_start().split(' ').next().is_some_and(|w| w.contains(','));
    let rest = if (x - 1.0).abs() < 1e-9 { yr } else { xr };
    Some(format!("{}{}", show_amount(x + y, comma), rest))
}

/// What a line is about, for matching: "2 cups Flour" -> "cup flour"; a line with no amount (or a range) -> its
/// folded words.
fn thing(line: &str) -> String {
    amount_parts(line).map(|p| p.2).unwrap_or_else(|| fold(line.trim()))
}

/// Whether a list item (maybe joined: "1 onion + 1 onion") is about the same thing as `line`.
fn holds(item: &str, line: &str) -> bool {
    let t = thing(line);
    item.split(" + ").any(|p| thing(p) == t)
}

/// Add lines to the shopping list. Nothing a recipe needs is lost and nothing is bought twice:
/// - a line typed by hand that is already on the list to buy (same words, case and accents ignored) isn't added;
/// - the same recipe's line again adds nothing (the recipe is already counted in that item);
/// - another recipe's line for the same thing joins the item: amounts add up ("1 cup flour" + "2 cups flour" ->
///   "3 cups flour"), or both stay in it ("2-3 cloves garlic + 1 clove garlic"); a line with no amount ("Salt")
///   only adds the recipe to the item.
/// Returns how many lines were added or joined.
pub fn add_items(doc: &LoroDoc, lines: &[String], recipe: &str, now_ms: u64) -> Result<usize> {
    let recipe = if our_id(recipe) { recipe } else { "" };
    // open items: (id, name, recipes)
    let mut open: Vec<(String, String, Vec<String>)> = items(doc).into_iter().filter(|x| x.done == 0).map(|x| {
        let r = recipe_ids(&x.recipe);
        (x.id, x.name, r)
    }).collect();
    let mut order = next_order(doc);
    let mut n = 0;
    let mut count = children(doc, "shop").len();
    for l in lines {
        let name = crate::clean_to(l.trim(), MAX_LINE);
        if name.is_empty() {
            continue;
        }
        let key = fold(&name);
        if recipe.is_empty() {
            if open.iter().any(|o| fold(&o.1) == key) {
                continue;
            }
        } else if open.iter().any(|o| o.2.iter().any(|r| r == recipe) && holds(&o.1, &name)) {
            continue; // this recipe's line is already in an item
        } else if let Some(at) = open.iter().position(|o| holds(&o.1, &name)) {
            let o = &mut open[at];
            let joined = if fold(&o.1) == key && (o.2.is_empty() || amount_parts(&name).is_none()) {
                None // the same words with nothing to add up ("Salt", or typed by hand): the recipe joins it
            } else if amount_parts(&name).is_none() && amount_parts(&o.1).is_none() {
                None
            } else {
                Some(add_up(&o.1, &name).unwrap_or_else(|| format!("{} + {}", o.1, name)))
            };
            let m = child(doc, "shop", &o.0).ok_or(Error::NotFound)?;
            if let Some(j) = joined {
                let j = crate::clean_to(&j, MAX_LINE);
                m.insert("name", j.as_str()).map_err(loro)?;
                o.1 = j;
            }
            o.2.push(recipe.to_string());
            m.insert("r", o.2.join(" ").as_str()).map_err(loro)?;
            n += 1;
            continue;
        }
        if count >= MAX_ITEMS {
            break;
        }
        let nid = new_id();
        let m = doc.get_map("shop").insert_container(&nid, LoroMap::new()).map_err(loro)?;
        m.insert("name", name.as_str()).map_err(loro)?;
        m.insert("done", 0i64).map_err(loro)?;
        m.insert("r", recipe).map_err(loro)?;
        m.insert("order", order).map_err(loro)?;
        m.insert("at", now_ms as i64).map_err(loro)?;
        open.push((nid, name.clone(), if recipe.is_empty() { vec![] } else { vec![recipe.to_string()] }));
        order += 1.0;
        n += 1;
        count += 1;
    }
    doc.commit();
    Ok(n)
}

/// A recipe's ingredients for `serves` (0 = as written) onto the shopping list. Returns how many were added.
pub fn add_recipe_to_list(doc: &LoroDoc, recipe_id: &str, serves: i64, now_ms: u64) -> Result<usize> {
    let r = recipe(doc, recipe_id).ok_or(Error::NotFound)?;
    let k = factor(r.serves, serves);
    let lines: Vec<String> = ingredient_lines(&r.ingredients).iter().map(|l| scale_line(l, k)).collect();
    add_items(doc, &lines, recipe_id, now_ms)
}

/// Every planned recipe from `from` to `to` onto the list, each for its planned servings. Returns how many lines
/// were added.
pub fn add_plan_to_list(doc: &LoroDoc, from: &str, to: &str, now_ms: u64) -> Result<usize> {
    let mut n = 0;
    for m in plan(doc, from, to) {
        if !m.recipe.is_empty() && recipe(doc, &m.recipe).is_some() {
            n += add_recipe_to_list(doc, &m.recipe, m.serves, now_ms)?;
        }
    }
    Ok(n)
}

pub fn set_item(doc: &LoroDoc, id: &str, name: &str) -> Result<()> {
    let m = child(doc, "shop", id).ok_or(Error::NotFound)?;
    let name = crate::clean_to(name.trim(), MAX_LINE);
    if name.is_empty() {
        return Err(Error::Invalid("name".into()));
    }
    if s(&m, "name") != name {
        m.insert("name", name.as_str()).map_err(loro)?;
    }
    doc.commit();
    Ok(())
}

/// Tick (bought) or untick an item.
pub fn tick_item(doc: &LoroDoc, id: &str, done: bool, now_ms: u64) -> Result<()> {
    let m = child(doc, "shop", id).ok_or(Error::NotFound)?;
    m.insert("done", if done { now_ms.max(1) as i64 } else { 0 }).map_err(loro)?;
    doc.commit();
    Ok(())
}

pub fn delete_item(doc: &LoroDoc, id: &str) -> Result<()> {
    child(doc, "shop", id).ok_or(Error::NotFound)?;
    doc.get_map("shop").delete(id).map_err(loro)?;
    doc.commit();
    Ok(())
}

/// Remove every ticked item; returns them (as read) so Undo can put them back with [`restore_items`].
pub fn clear_ticked(doc: &LoroDoc) -> Result<Vec<Item>> {
    let gone: Vec<Item> = items(doc).into_iter().filter(|x| x.done > 0).collect();
    let root = doc.get_map("shop");
    for x in &gone {
        root.delete(&x.id).map_err(loro)?;
    }
    doc.commit();
    Ok(gone)
}

pub fn restore_items(doc: &LoroDoc, v: &[Item]) -> Result<()> {
    for x in v.iter().filter(|x| our_id(&x.id)) {
        let m = doc.get_map("shop").insert_container(&x.id, LoroMap::new()).map_err(loro)?;
        m.insert("name", x.name.as_str()).map_err(loro)?;
        m.insert("done", x.done as i64).map_err(loro)?;
        m.insert("r", x.recipe.as_str()).map_err(loro)?;
        m.insert("order", x.order).map_err(loro)?;
    }
    doc.commit();
    Ok(())
}

/// Who wrote what is not shown in a kitchen: nothing to keep across a rebuild.
pub fn kept_authors(_before: &LoroDoc, _prior: &Authors) -> Vec<u8> {
    Vec::new()
}

// ---------- export / import ----------

/// Every recipe as JSON: `{"app":"raices","v":1,"recipes":[...]}`.
pub fn export_json(v: &[Recipe]) -> String {
    let list: Vec<serde_json::Value> = v
        .iter()
        .map(|r| serde_json::json!({"id": r.id, "name": r.name, "serves": r.serves, "mins": r.mins, "ingredients": r.ingredients, "steps": r.steps, "tags": r.tags, "source": r.source, "notes": r.notes, "created": r.created, "edited": r.edited}))
        .collect();
    serde_json::to_string_pretty(&serde_json::json!({"app": "raices", "v": 1, "recipes": list})).unwrap_or_default()
}

#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct Imported {
    pub added: usize,
    /// Already in this kitchen (same id): left as they are.
    pub same: usize,
    pub skipped: usize,
}

/// Add the recipes of an Raices JSON export. A recipe whose id is already here is left alone (importing the same file
/// twice adds nothing).
pub fn import_json(doc: &LoroDoc, json: &str, now_ms: u64) -> Result<Imported> {
    let bad = || Error::Invalid("not an Raices file".into());
    let v: serde_json::Value = serde_json::from_str(json).map_err(|_| bad())?;
    if v.get("app").and_then(|a| a.as_str()) != Some("raices") {
        return Err(bad());
    }
    let list = v.get("recipes").and_then(|e| e.as_array()).ok_or_else(bad)?;
    let here: BTreeSet<String> = children(doc, "recipe").into_iter().map(|(k, _)| k).collect();
    let mut r = Imported::default();
    for x in list.iter().take(MAX_RECIPES) {
        let st = |k: &str| x.get(k).and_then(|y| y.as_str()).unwrap_or("").to_string();
        let n = |k: &str| x.get(k).and_then(|y| y.as_i64()).unwrap_or(0);
        let id = st("id").to_ascii_lowercase();
        if our_id(&id) && here.contains(&id) {
            r.same += 1;
            continue;
        }
        let d = Draft {
            name: st("name"),
            serves: n("serves").clamp(0, MAX_SERVES),
            mins: n("mins").clamp(0, MAX_MINS),
            ingredients: st("ingredients"),
            steps: st("steps"),
            tags: x.get("tags").and_then(|t| t.as_array()).map(|a| a.iter().filter_map(|t| t.as_str().map(str::to_string)).collect()).unwrap_or_default(),
            source: st("source"),
            notes: st("notes"),
        };
        if crate::clean_to(&d.name, MAX_NAME).is_empty() {
            r.skipped += 1;
            continue;
        }
        let new = set_recipe(doc, None, &d, now_ms)?;
        if our_id(&id) {
            // keep the file's id, so a second import of the same file is recognised
            if let Some(m) = child(doc, "recipe", &new) {
                let copy = doc.get_map("recipe").insert_container(&id, LoroMap::new()).map_err(loro)?;
                for k in ["name", "ing", "steps", "tags", "src", "notes"] {
                    copy.insert(k, s(&m, k).as_str()).map_err(loro)?;
                }
                for k in ["serves", "mins"] {
                    copy.insert(k, i(&m, k)).map_err(loro)?;
                }
                let created = n("created").max(0);
                copy.insert("created", if created > 0 { created } else { now_ms as i64 }).map_err(loro)?;
                copy.insert("edited", n("edited").max(created)).map_err(loro)?;
                doc.get_map("recipe").delete(&new).map_err(loro)?;
                doc.commit();
            }
        }
        r.added += 1;
    }
    Ok(r)
}

/// A recipe as plain text (to share or print): name, servings and time, ingredients, steps, notes, source.
pub fn recipe_text(r: &Recipe, serves_word: &str, mins_word: &str, ing_word: &str, steps_word: &str) -> String {
    let mut out = format!("{}\n", r.name);
    let mut facts = Vec::new();
    if r.serves > 0 {
        facts.push(format!("{serves_word} {}", r.serves));
    }
    if r.mins > 0 {
        facts.push(format!("{} {mins_word}", r.mins));
    }
    if !facts.is_empty() {
        out.push_str(&facts.join(" · "));
        out.push('\n');
    }
    if !r.ingredients.is_empty() {
        out.push_str(&format!("\n{ing_word}\n"));
        for l in r.ingredients.lines() {
            out.push_str(&if l.trim().is_empty() || l.trim().ends_with(':') { format!("{l}\n") } else { format!("- {}\n", l.trim()) });
        }
    }
    if !r.steps.is_empty() {
        out.push_str(&format!("\n{steps_word}\n"));
        let mut k = 0;
        for l in r.steps.lines().filter(|l| !l.trim().is_empty()) {
            if l.trim().ends_with(':') {
                out.push_str(&format!("{}\n", l.trim()));
            } else {
                k += 1;
                out.push_str(&format!("{k}. {}\n", l.trim()));
            }
        }
    }
    if !r.notes.is_empty() {
        out.push_str(&format!("\n{}\n", r.notes));
    }
    if !r.source.is_empty() {
        out.push_str(&format!("\n{}\n", r.source));
    }
    out
}

#[cfg(test)]
mod tests {
    #[test]
    fn two_recipes_never_lose_an_amount_on_the_list() {
        let doc = LoroDoc::new();
        let d = |name: &str, ing: &str| Draft { name: name.into(), serves: 4, ingredients: ing.into(), ..Default::default() };
        let soup = set_recipe(&doc, None, &d("Soup", "1 onion\n1 cup lentils\n2-3 cloves garlic\nSalt"), 1).unwrap();
        let curry = set_recipe(&doc, None, &d("Curry", "1 onion\n2 cups lentils\n1 clove garlic\nsalt\n3 Tomatoes"), 1).unwrap();
        let tart = set_recipe(&doc, None, &d("Tart", "2 tomatoes"), 1).unwrap();
        add_recipe_to_list(&doc, &soup, 4, 2).unwrap();
        add_recipe_to_list(&doc, &curry, 4, 3).unwrap();
        add_recipe_to_list(&doc, &tart, 4, 4).unwrap();
        // the same recipe again adds nothing
        assert_eq!(add_recipe_to_list(&doc, &curry, 4, 5).unwrap(), 0);
        let names: Vec<String> = items(&doc).into_iter().map(|x| x.name).collect();
        assert_eq!(names, vec!["1 onion + 1 onion", "3 cups lentils", "2-3 cloves garlic", "Salt", "1 clove garlic", "5 Tomatoes"]); // pinned: amounts add up or stay, never lost
        let salt = items(&doc).into_iter().find(|x| x.name == "Salt").unwrap();
        assert_eq!(recipe_ids(&salt.recipe), vec![soup.clone(), curry.clone()]);
        // typed by hand stays once
        assert_eq!(add_items(&doc, &["salt".into()], "", 6).unwrap(), 0);
        // Spanish plurals and decimal commas
        assert_eq!(add_up("1,5 kg papas", "2,2 kg papas").as_deref(), Some("3,7 kg papas"));
        assert_eq!(add_up("2 limones", "1 limón").as_deref(), Some("3 limones"));
        assert_eq!(add_up("2 eggs", "1 cup milk"), None);
    }

    use super::*;

    #[test]
    fn amounts_at_the_start_scale() {
        // pinned: doubling and halving the usual ways people write amounts
        assert_eq!(scale_line("2 cups flour", 2.0), "4 cups flour");
        assert_eq!(scale_line("1/2 tsp salt", 2.0), "1 tsp salt");
        assert_eq!(scale_line("1 1/2 cups milk", 2.0), "3 cups milk");
        assert_eq!(scale_line("1½ cups milk", 0.5), "3/4 cups milk");
        assert_eq!(scale_line("½ onion", 2.0), "1 onion");
        assert_eq!(scale_line("200 g butter", 1.5), "300 g butter");
        assert_eq!(scale_line("1,5 kg de papas", 2.0), "3 kg de papas");
        assert_eq!(scale_line("0,5 l de leche", 3.0), "1 1/2 l de leche");
        assert_eq!(scale_line("2-3 cloves garlic", 2.0), "4-6 cloves garlic");
        assert_eq!(scale_line("3 eggs", 1.0 / 3.0), "1 eggs");
        assert_eq!(scale_line("salt to taste", 2.0), "salt to taste");
        assert_eq!(scale_line("2 cups flour", 1.0), "2 cups flour");
        // pinned: 1 egg for 3 instead of 4 -> 3/4
        assert_eq!(scale_line("1 egg", 0.75), "3/4 egg");
        // pinned: 1,000 is a thousand written with a comma, not a decimal: only "1" is read
        assert_eq!(scale_line("1,000 g flour", 2.0), "2,000 g flour");
    }

    #[test]
    fn amounts_show_like_people_write_them() {
        assert_eq!(show_amount(0.5, false), "1/2");
        assert_eq!(show_amount(2.25, false), "2 1/4");
        assert_eq!(show_amount(1.0 / 3.0, false), "1/3");
        assert_eq!(show_amount(1.2, true), "1,2");
        assert_eq!(show_amount(12.4, false), "12");
        assert_eq!(show_amount(3.0, false), "3");
    }

    #[test]
    fn headings_and_blank_lines_are_not_bought() {
        let v = ingredient_lines("For the dough:\n- 2 cups flour\n\n* 1 egg\nSauce:\n• salt");
        assert_eq!(v, vec!["2 cups flour", "1 egg", "salt"]);
    }

    #[test]
    fn the_list_takes_a_line_once() {
        let doc = LoroDoc::new();
        let d = Draft { name: "Pancakes".into(), serves: 2, ingredients: "2 cups flour\n1 egg\nMilk".into(), ..Default::default() };
        let r = set_recipe(&doc, None, &d, 1).unwrap();
        assert_eq!(add_recipe_to_list(&doc, &r, 4, 2).unwrap(), 3);
        let names: Vec<String> = items(&doc).into_iter().map(|x| x.name).collect();
        assert_eq!(names, vec!["4 cups flour", "2 egg", "Milk"]);
        // the same again for 4: nothing new; "milk" in another case is the same line
        assert_eq!(add_recipe_to_list(&doc, &r, 4, 3).unwrap(), 0);
        assert_eq!(add_items(&doc, &["MILK".into(), "Bread".into()], "", 4).unwrap(), 1);
        // a ticked line can be added again
        let milk = items(&doc).into_iter().find(|x| x.name == "Milk").unwrap();
        tick_item(&doc, &milk.id, true, 5).unwrap();
        assert_eq!(add_items(&doc, &["milk".into()], "", 6).unwrap(), 1);
        let v = items(&doc);
        assert_eq!(v.last().unwrap().name, "Milk", "ticked items sit at the end");
        let gone = clear_ticked(&doc).unwrap();
        assert_eq!(gone.len(), 1);
        assert_eq!(items(&doc).len(), 4);
        restore_items(&doc, &gone).unwrap();
        assert_eq!(items(&doc).len(), 5);
    }

    #[test]
    fn plan_reads_a_week_and_fills_the_list() {
        let doc = LoroDoc::new();
        let soup = set_recipe(&doc, None, &Draft { name: "Soup".into(), serves: 4, ingredients: "4 carrots\n1 onion".into(), ..Default::default() }, 1).unwrap();
        add_meal(&doc, "2026-11-30", "dinner", &soup, "", 2, 1).unwrap();
        add_meal(&doc, "2026-11-30", "lunch", "", "Leftovers", 0, 2).unwrap();
        add_meal(&doc, "2026-12-09", "dinner", &soup, "", 0, 3).unwrap();
        assert!(add_meal(&doc, "2026-11-31", "dinner", &soup, "", 0, 4).is_err(), "not a day");
        assert!(add_meal(&doc, "2026-11-30", "brunch", &soup, "", 0, 4).is_err(), "not a meal");
        assert!(add_meal(&doc, "2026-11-30", "lunch", "", "  ", 0, 4).is_err(), "nothing planned");
        let week = plan(&doc, "2026-11-30", "2026-12-06");
        assert_eq!(week.iter().map(|m| m.meal.as_str()).collect::<Vec<_>>(), vec!["lunch", "dinner"]);
        assert_eq!(add_plan_to_list(&doc, "2026-11-30", "2026-12-06", 5).unwrap(), 2);
        assert_eq!(items(&doc).into_iter().map(|x| x.name).collect::<Vec<_>>(), vec!["2 carrots", "1/2 onion"]);
        // a deleted recipe leaves its meal (shown as deleted) but adds nothing
        delete_recipe(&doc, &soup, 6, false).unwrap();
        assert_eq!(add_plan_to_list(&doc, "2026-12-07", "2026-12-13", 7).unwrap(), 0);
        let m = plan(&doc, "2026-12-09", "2026-12-09").remove(0);
        delete_meal(&doc, &m.id).unwrap();
        assert!(plan(&doc, "2026-12-09", "2026-12-09").is_empty());
        restore_meal(&doc, &m).unwrap();
        assert_eq!(plan(&doc, "2026-12-09", "2026-12-09").len(), 1);
    }

    #[test]
    fn recipes_keep_only_safe_sources_and_clean_tags() {
        let doc = LoroDoc::new();
        let d = Draft { name: " Tortilla ".into(), source: "javascript:alert(1)".into(), tags: vec!["#Cena".into(), "cena".into(), "Rápido!".into()], ..Default::default() };
        let id = set_recipe(&doc, None, &d, 1).unwrap();
        let r = recipe(&doc, &id).unwrap();
        assert_eq!(r.name, "Tortilla");
        assert_eq!(r.source, "");
        assert_eq!(r.tags, vec!["cena", "rápido"]);
        assert!(set_recipe(&doc, None, &Draft { name: "  ".into(), ..Default::default() }, 1).is_err());
        assert!(set_recipe(&doc, None, &Draft { name: "x".into(), serves: 101, ..Default::default() }, 1).is_err());
        let ok = set_recipe(&doc, Some(&id), &Draft { source: "https://example.com/tortilla".into(), ..d }, 2).unwrap();
        assert_eq!(recipe(&doc, &ok).unwrap().source, "https://example.com/tortilla");
    }

    #[test]
    fn search_ignores_case_and_accents() {
        let doc = LoroDoc::new();
        set_recipe(&doc, None, &Draft { name: "Café con leche".into(), tags: vec!["desayuno".into()], ..Default::default() }, 1).unwrap();
        set_recipe(&doc, None, &Draft { name: "Soup".into(), ingredients: "2 carrots".into(), ..Default::default() }, 1).unwrap();
        let v = recipes(&doc);
        assert_eq!(search(&v, "cafe", "").len(), 1);
        assert_eq!(search(&v, "CARROTS", "").len(), 1);
        assert_eq!(search(&v, "", "desayuno").len(), 1);
        assert_eq!(search(&v, "soup", "desayuno").len(), 0);
    }

    #[test]
    fn export_then_import_adds_once() {
        let a = LoroDoc::new();
        set_recipe(&a, None, &Draft { name: "Soup".into(), serves: 4, mins: 30, ingredients: "4 carrots".into(), steps: "Cook".into(), ..Default::default() }, 1).unwrap();
        let json = export_json(&recipes(&a));
        let b = LoroDoc::new();
        assert_eq!(import_json(&b, &json, 9).unwrap().added, 1);
        assert_eq!(import_json(&b, &json, 9).unwrap().same, 1);
        let r = recipes(&b).remove(0);
        assert_eq!((r.name.as_str(), r.serves, r.mins, r.ingredients.as_str()), ("Soup", 4, 30, "4 carrots"));
        assert_eq!(r.id, recipes(&a)[0].id);
        assert!(import_json(&b, "{\"app\":\"hoy\"}", 9).is_err());
    }
}
