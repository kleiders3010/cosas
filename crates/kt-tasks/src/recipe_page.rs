//! Raices: a recipe out of a web page or pasted text.
//!
//! Recipe sites publish the recipe as schema.org `Recipe` JSON-LD (`<script type="application/ld+json">`): Google
//! only shows a page as a recipe result with it (developers.google.com/search/docs/appearance/structured-data/recipe,
//! read 2026-11-29), so nearly every recipe site has it. The app downloads the page itself (never through us) and
//! hands the HTML here. Everything read is a stranger's text: it goes through the same cleaning as typed text.

use serde_json::Value;

use crate::kitchen::{clean_source, clean_tags, clean_text, Draft, MAX_LINE, MAX_MINS, MAX_NAME, MAX_SERVES, MAX_TEXT};

/// Biggest page read (bytes); recipe pages are 100 KB - 2 MB.
pub const MAX_PAGE: usize = 8 * 1024 * 1024;

/// The recipe in a page's JSON-LD, if it has one. `url` = the page's address (kept as the source).
pub fn from_html(html: &str, url: &str) -> Option<Draft> {
    let html = if html.len() > MAX_PAGE { &html[..floor_char(html, MAX_PAGE)] } else { html };
    for block in ld_blocks(html) {
        let Some(v) = parse_lenient(&block) else { continue };
        if let Some(r) = find_recipe(&v, 0) {
            let mut d = draft(r);
            if d.source.is_empty() {
                d.source = clean_source(url);
            }
            if !d.name.is_empty() && (!d.ingredients.is_empty() || !d.steps.is_empty()) {
                return Some(d);
            }
        }
    }
    None
}

fn floor_char(s: &str, mut k: usize) -> usize {
    while k > 0 && !s.is_char_boundary(k) {
        k -= 1;
    }
    k
}

/// The contents of every `<script ... type="application/ld+json" ...>` element.
fn ld_blocks(html: &str) -> Vec<String> {
    let low = html.to_ascii_lowercase();
    let mut out = Vec::new();
    let mut at = 0;
    while let Some(k) = low[at..].find("<script") {
        let st = at + k;
        let Some(gt) = low[st..].find('>') else { break };
        let tag = &low[st..st + gt];
        let body = st + gt + 1;
        let Some(end) = low[body..].find("</script") else { break };
        if tag.contains("application/ld+json") {
            out.push(html[body..body + end].to_string());
        }
        at = body + end;
        if out.len() > 50 {
            break;
        }
    }
    out
}

/// JSON as sites really publish it: inside a CDATA or HTML comment wrapper, sometimes with raw line breaks inside
/// strings, sometimes two objects one after another.
fn parse_lenient(s: &str) -> Option<Value> {
    let t = s.trim().trim_start_matches("<![CDATA[").trim_end_matches("]]>").trim().trim_start_matches("<!--").trim_end_matches("-->").trim();
    let t = t.trim_start_matches("//<![CDATA[").trim_end_matches("//]]>").trim();
    if let Ok(v) = serde_json::from_str::<Value>(t) {
        return Some(v);
    }
    // raw line breaks and tabs inside strings (invalid JSON, common on recipe sites): a line break stays one
    let mut fixed = String::with_capacity(t.len());
    let (mut in_str, mut esc) = (false, false);
    for c in t.chars() {
        match c {
            '"' if !esc => in_str = !in_str,
            '\n' if in_str => {
                fixed.push_str("\\n");
                continue;
            }
            '\r' | '\t' if in_str => {
                fixed.push(' ');
                continue;
            }
            _ => {}
        }
        esc = in_str && c == '\\' && !esc;
        fixed.push(c);
    }
    if let Ok(v) = serde_json::from_str::<Value>(&fixed) {
        return Some(v);
    }
    // several values in a row
    let mut list = Vec::new();
    for v in serde_json::Deserializer::from_str(&fixed).into_iter::<Value>() {
        match v {
            Ok(v) => list.push(v),
            Err(_) => break,
        }
    }
    (!list.is_empty()).then_some(Value::Array(list))
}

fn is_recipe(v: &Value) -> bool {
    match v.get("@type") {
        Some(Value::String(t)) => t.eq_ignore_ascii_case("recipe") || t.ends_with("/Recipe"),
        Some(Value::Array(a)) => a.iter().any(|t| t.as_str().is_some_and(|t| t.eq_ignore_ascii_case("recipe"))),
        _ => false,
    }
}

/// The first Recipe object anywhere in the value (top level, `@graph`, arrays, `mainEntity`, ...).
fn find_recipe(v: &Value, depth: usize) -> Option<&Value> {
    if depth > 8 {
        return None;
    }
    match v {
        Value::Object(m) => {
            if is_recipe(v) {
                return Some(v);
            }
            for k in ["@graph", "mainEntity", "mainEntityOfPage", "itemListElement", "item"] {
                if let Some(r) = m.get(k).and_then(|x| find_recipe(x, depth + 1)) {
                    return Some(r);
                }
            }
            m.values().filter(|x| x.is_array() || x.is_object()).find_map(|x| find_recipe(x, depth + 1))
        }
        Value::Array(a) => a.iter().take(500).find_map(|x| find_recipe(x, depth + 1)),
        _ => None,
    }
}

/// Text from a JSON-LD string: entities decoded, tags removed, spaces folded.
pub fn plain(s: &str) -> String {
    let no_tags = strip_tags(s);
    let decoded = decode_entities(&decode_entities(&no_tags)); // some sites encode twice ("&amp;amp;")
    decoded.split_whitespace().collect::<Vec<_>>().join(" ")
}

fn strip_tags(s: &str) -> String {
    let mut out = String::with_capacity(s.len());
    let mut in_tag = false;
    for c in s.chars() {
        match c {
            '<' => in_tag = true,
            '>' if in_tag => {
                in_tag = false;
                out.push(' ');
            }
            _ if !in_tag => out.push(c),
            _ => {}
        }
    }
    out
}

fn decode_entities(s: &str) -> String {
    let mut out = String::with_capacity(s.len());
    let mut rest = s;
    while let Some(k) = rest.find('&') {
        out.push_str(&rest[..k]);
        let tail = &rest[k..];
        let end = tail[..tail.len().min(12)].find(';');
        let ent = end.map(|e| &tail[1..e]);
        let ch: Option<String> = ent.and_then(|e| match e {
            "amp" => Some("&".into()),
            "lt" => Some("<".into()),
            "gt" => Some(">".into()),
            "quot" => Some("\"".into()),
            "apos" | "#39" | "#039" => Some("'".into()),
            "nbsp" => Some(" ".into()),
            "frac12" => Some("½".into()),
            "frac14" => Some("¼".into()),
            "frac34" => Some("¾".into()),
            "deg" => Some("°".into()),
            "ntilde" => Some("ñ".into()),
            "aacute" => Some("á".into()),
            "eacute" => Some("é".into()),
            "iacute" => Some("í".into()),
            "oacute" => Some("ó".into()),
            "uacute" => Some("ú".into()),
            _ if e.starts_with("#x") || e.starts_with("#X") => u32::from_str_radix(&e[2..], 16).ok().and_then(char::from_u32).map(String::from),
            _ if e.starts_with('#') => e[1..].parse::<u32>().ok().and_then(char::from_u32).map(String::from),
            _ => None,
        });
        match (ch, end) {
            (Some(c), Some(e)) => {
                out.push_str(&c);
                rest = &tail[e + 1..];
            }
            _ => {
                out.push('&');
                rest = &tail[1..];
            }
        }
    }
    out.push_str(rest);
    out
}

fn text_of(v: &Value) -> String {
    match v {
        Value::String(s) => plain(s),
        Value::Number(n) => n.to_string(),
        Value::Array(a) => a.first().map(text_of).unwrap_or_default(),
        Value::Object(m) => m.get("text").or_else(|| m.get("name")).or_else(|| m.get("@value")).map(text_of).unwrap_or_default(),
        _ => String::new(),
    }
}

/// Minutes in an ISO 8601 duration ("PT1H30M", "P0DT0H45M", "PT90M"), or a plain "45 min".
pub fn minutes(s: &str) -> i64 {
    let t = s.trim().to_ascii_uppercase();
    if let Some(p) = t.strip_prefix('P') {
        let mut total = 0f64;
        let mut num = String::new();
        let mut in_time = false;
        for c in p.chars() {
            match c {
                'T' => in_time = true,
                '0'..='9' | '.' | ',' => num.push(if c == ',' { '.' } else { c }),
                _ => {
                    let n: f64 = num.parse().unwrap_or(0.0);
                    num.clear();
                    total += match (c, in_time) {
                        ('D', _) => n * 1440.0,
                        ('W', false) => n * 10080.0,
                        ('H', true) => n * 60.0,
                        ('M', true) => n,
                        ('S', true) => n / 60.0,
                        _ => 0.0,
                    };
                }
            }
        }
        return (total.round() as i64).clamp(0, MAX_MINS);
    }
    let digits: String = t.chars().take_while(|c| c.is_ascii_digit()).collect();
    let n: i64 = digits.parse().unwrap_or(0);
    if t.contains('H') && !t.contains("MIN") { (n * 60).clamp(0, MAX_MINS) } else { n.clamp(0, MAX_MINS) }
}

/// Servings in a `recipeYield` ("4", "4 servings", ["4", "4 servings"], 6, "Makes 12 cookies" -> 12).
fn servings(v: &Value) -> i64 {
    let s = match v {
        Value::Array(a) => a.iter().map(servings).find(|n| *n > 0).unwrap_or(0).to_string(),
        other => text_of(other),
    };
    let digits: String = s.chars().skip_while(|c| !c.is_ascii_digit()).take_while(|c| c.is_ascii_digit()).collect();
    digits.parse::<i64>().unwrap_or(0).clamp(0, MAX_SERVES)
}

fn lines_of(v: &Value, out: &mut Vec<String>, depth: usize) {
    if depth > 6 || out.len() > 400 {
        return;
    }
    match v {
        Value::String(s) => {
            // one string with every step: split on line breaks (as published), else keep it whole
            for l in s.split(['\n', '\r']) {
                let p = plain(l);
                if !p.is_empty() {
                    out.push(p.chars().take(MAX_LINE * 4).collect());
                }
            }
        }
        Value::Array(a) => a.iter().for_each(|x| lines_of(x, out, depth + 1)),
        Value::Object(m) => {
            let kind = m.get("@type").map(text_of).unwrap_or_default();
            if kind.eq_ignore_ascii_case("HowToSection") {
                let name = m.get("name").map(text_of).unwrap_or_default();
                if !name.is_empty() {
                    out.push(format!("{}:", name.trim_end_matches(':')));
                }
                if let Some(x) = m.get("itemListElement") {
                    lines_of(x, out, depth + 1);
                }
            } else if let Some(x) = m.get("itemListElement") {
                lines_of(x, out, depth + 1);
            } else {
                let t = m.get("text").or_else(|| m.get("name")).map(text_of).unwrap_or_default();
                if !t.is_empty() {
                    out.push(t);
                }
            }
        }
        _ => {}
    }
}

fn words_of(v: Option<&Value>) -> Vec<String> {
    match v {
        Some(Value::String(s)) => s.split(',').map(plain).filter(|w| !w.is_empty()).collect(),
        Some(Value::Array(a)) => a.iter().flat_map(|x| words_of(Some(x))).collect(),
        _ => Vec::new(),
    }
}

fn draft(r: &Value) -> Draft {
    let get = |k: &str| r.get(k);
    let name: String = get("name").or_else(|| get("headline")).map(text_of).unwrap_or_default().chars().take(MAX_NAME).collect();
    let mut ing = Vec::new();
    if let Some(v) = get("recipeIngredient").or_else(|| get("ingredients")) {
        lines_of(v, &mut ing, 0);
    }
    let mut steps = Vec::new();
    if let Some(v) = get("recipeInstructions") {
        lines_of(v, &mut steps, 0);
    }
    let mins = match get("totalTime").map(text_of).map(|t| minutes(&t)).filter(|m| *m > 0) {
        Some(m) => m,
        None => (get("prepTime").map(|v| minutes(&text_of(v))).unwrap_or(0) + get("cookTime").map(|v| minutes(&text_of(v))).unwrap_or(0)).clamp(0, MAX_MINS),
    };
    // tags: the site's category and cuisine (its "keywords" are mostly search words, so they are left out); a
    // tag is one word, so "Main Course" becomes "main-course"
    let mut tags: Vec<String> = words_of(get("recipeCategory")).into_iter().chain(words_of(get("recipeCuisine"))).map(|w| w.trim().replace(' ', "-")).collect();
    tags.truncate(6);
    let notes = get("description").map(text_of).unwrap_or_default();
    let source = get("url").map(text_of).map(|u| clean_source(&u)).unwrap_or_default();
    Draft {
        name: crate::clean_to(&name, MAX_NAME),
        serves: get("recipeYield").or_else(|| get("yield")).map(servings).unwrap_or(0),
        mins,
        ingredients: clean_text(&ing.join("\n"), MAX_TEXT),
        steps: clean_text(&steps.join("\n"), MAX_TEXT),
        tags: clean_tags(&tags),
        source,
        notes: clean_text(&notes, 2000),
    }
}

// ---------- pasted text ----------

fn heading(l: &str) -> Option<&'static str> {
    let w = crate::kitchen::fold(l.trim().trim_end_matches(':').trim());
    const ING: [&str; 4] = ["ingredients", "ingredientes", "ingredient", "ingrediente"];
    const STEPS: [&str; 12] = ["instructions", "directions", "method", "steps", "preparation", "preparacion", "pasos", "elaboracion", "instrucciones", "modo de preparacion", "procedimiento", "how to make it"];
    if ING.contains(&w.as_str()) {
        Some("ing")
    } else if STEPS.contains(&w.as_str()) {
        Some("steps")
    } else {
        None
    }
}

/// A recipe from text pasted from anywhere (a message, a document, a page without JSON-LD): the first line is the
/// name; lines under an "Ingredients" heading are ingredients and lines under "Steps"/"Preparación"/... are steps.
/// Without headings, short lines starting with an amount are ingredients and the rest steps.
pub fn from_text(text: &str) -> Draft {
    let text = clean_text(text, MAX_TEXT);
    let mut lines = text.lines().map(str::trim).filter(|l| !l.is_empty());
    let first = lines.next().unwrap_or("");
    // a paste that starts at "Ingredients" has no name line: the editor asks for one
    let (name, mut part) = match heading(first) {
        Some(h) => (String::new(), h),
        None => (first.to_string(), "notes"),
    };
    let rest: Vec<&str> = lines.collect();
    let (mut ing, mut steps, mut notes) = (Vec::new(), Vec::new(), Vec::new());
    let has_headings = part != "notes" || rest.iter().any(|l| heading(l).is_some());
    let mut serves = 0;
    for l in rest {
        if let Some(h) = heading(l) {
            part = h;
            continue;
        }
        // "Serves 4", "Para 4 personas": the servings, outside the ingredients and steps
        if serves == 0 && part == "notes" {
            if let Some(n) = serves_line(l) {
                serves = n;
                continue;
            }
        }
        let clean = l.trim_start_matches(['-', '*', '•', '·']).trim();
        let clean = strip_step_number(clean);
        if has_headings {
            match part {
                "ing" => ing.push(clean.to_string()),
                "steps" => steps.push(clean.to_string()),
                _ => notes.push(l.to_string()),
            }
        } else if steps.is_empty() && ((l.chars().count() <= 60 && looks_like_amount(clean)) || (clean.chars().count() <= 40 && !clean.ends_with('.'))) {
            // before the first step: amounts, and short lines that aren't sentences ("Sal y pimienta", "Una cebolla")
            ing.push(clean.to_string());
        } else {
            steps.push(clean.to_string());
        }
    }
    Draft {
        name: crate::clean_to(&name, MAX_NAME),
        ingredients: ing.join("\n"),
        steps: steps.join("\n"),
        notes: notes.join("\n"),
        serves,
        ..Default::default()
    }
}

/// A line that only says how many a recipe is for: "Serves 4", "Makes 12", "Yield: 6", "4 servings", "Para 4 personas",
/// "Rinde 6 porciones", "Porciones: 4". Longer lines are text, not a servings line.
fn serves_line(l: &str) -> Option<i64> {
    let w = crate::kitchen::fold(l);
    if w.chars().count() > 30 {
        return None;
    }
    const WORDS: [&str; 12] = ["serves", "servings", "serving", "makes", "yield", "yields", "para", "rinde", "porciones", "porcion", "personas", "raciones"];
    if !w.split(|c: char| !c.is_alphanumeric()).any(|t| WORDS.contains(&t)) {
        return None;
    }
    let digits: String = w.chars().skip_while(|c| !c.is_ascii_digit()).take_while(|c| c.is_ascii_digit()).collect();
    let n = digits.parse::<i64>().ok()?;
    (n > 0).then_some(n.clamp(1, MAX_SERVES))
}

fn strip_step_number(l: &str) -> &str {
    let digits = l.chars().take_while(|c| c.is_ascii_digit()).count();
    if digits > 0 && digits <= 2 {
        let after = &l[digits..];
        if let Some(r) = after.strip_prefix(". ").or_else(|| after.strip_prefix(") ")) {
            return r.trim_start();
        }
    }
    l
}

fn looks_like_amount(l: &str) -> bool {
    l.chars().next().is_some_and(|c| c.is_ascii_digit() || "½⅓⅔¼¾⅛".contains(c))
}

#[cfg(test)]
mod tests {
    #[test]
    fn a_paste_without_headings_keeps_short_lines_as_ingredients() {
        let d = from_text("Guiso
500 g carne
Una cebolla
Sal y pimienta
Cortar todo y dorar la carne en una raices.
Agregar la cebolla.");
        assert_eq!(d.ingredients, "500 g carne
Una cebolla
Sal y pimienta"); // pinned: U-O15
        assert_eq!(d.steps, "Cortar todo y dorar la carne en una raices.
Agregar la cebolla.");
        let h = from_text("Ingredientes
2 huevos
Pasos
Batir.");
        assert_eq!((h.name.as_str(), h.ingredients.as_str(), h.steps.as_str()), ("", "2 huevos", "Batir."));
    }

    #[test]
    fn a_pasted_servings_line_sets_the_servings() {
        let d = from_text("Lentil soup\nServes 4\nIngredients\n2 carrots\nSteps\nBoil.");
        assert_eq!((d.serves, d.ingredients.as_str(), d.notes.as_str()), (4, "2 carrots", ""));
        assert_eq!(from_text("Guiso\nPara 6 personas\nIngredientes\n1 cebolla").serves, 6);
        assert_eq!(from_text("Budín\nRinde 8 porciones\n2 huevos").serves, 8);
        // a line that only mentions people in a longer sentence is a step, not servings
        assert_eq!(from_text("Pan\nIngredientes\n500 g harina\nPasos\nAmasar para 4 personas hambrientas y hornear").serves, 0);
    }

    use super::*;

    const PAGE: &str = r#"<html><head><title>x</title>
<script type="application/ld+json">{"@context":"https://schema.org","@graph":[{"@type":"WebPage","name":"Site"},
{"@type":["Recipe"],"name":"Best Pancakes &amp; Syrup","recipeYield":["4","4 servings"],"totalTime":"PT25M",
"recipeIngredient":["1 &frac12; cups flour","2 eggs","<b>1 cup</b> milk"],
"recipeInstructions":[{"@type":"HowToSection","name":"Batter","itemListElement":[{"@type":"HowToStep","text":"Mix it."},{"@type":"HowToStep","text":"Rest 5&nbsp;min."}]},{"@type":"HowToStep","text":"Fry."}],
"recipeCategory":"Breakfast","recipeCuisine":["American"],"description":"Fluffy.","url":"https://example.com/pancakes"}]}</script>
</head><body></body></html>"#;

    #[test]
    fn a_page_with_json_ld_gives_the_recipe() {
        let d = from_html(PAGE, "https://example.com/p?utm=1").unwrap();
        assert_eq!(d.name, "Best Pancakes & Syrup");
        assert_eq!(d.serves, 4);
        assert_eq!(d.mins, 25);
        assert_eq!(d.ingredients, "1 ½ cups flour\n2 eggs\n1 cup milk");
        assert_eq!(d.steps, "Batter:\nMix it.\nRest 5 min.\nFry.");
        assert_eq!(d.tags, vec!["breakfast", "american"]);
        assert_eq!(d.source, "https://example.com/pancakes");
        assert_eq!(d.notes, "Fluffy.");
    }

    #[test]
    fn instructions_as_one_string_and_prep_plus_cook() {
        let page = "<script type='application/ld+json'>\n{\"@type\":\"Recipe\",\"name\":\"Sopa\",\"recipeYield\":\"Rinde 6 porciones\",\"prepTime\":\"PT10M\",\"cookTime\":\"PT1H\",\"recipeIngredient\":[\"2 zanahorias\"],\"recipeInstructions\":\"Cortar.\nHervir.\"}\n</script>";
        let d = from_html(page, "https://example.com/sopa").unwrap();
        assert_eq!((d.serves, d.mins), (6, 70));
        assert_eq!(d.steps, "Cortar.\nHervir.");
        assert_eq!(d.source, "https://example.com/sopa", "no url in the data: the page's own");
    }

    #[test]
    fn pages_without_a_recipe_give_none() {
        assert!(from_html("<html><script type=\"application/ld+json\">{\"@type\":\"Article\",\"name\":\"News\"}</script></html>", "https://x.y").is_none());
        assert!(from_html("<html>no data</html>", "https://x.y").is_none());
        assert!(from_html("<script type=\"application/ld+json\">{broken</script>", "https://x.y").is_none());
    }

    #[test]
    fn a_bad_source_link_is_dropped() {
        let page = r#"<script type="application/ld+json">{"@type":"Recipe","name":"X","recipeIngredient":["1 egg"],"url":"javascript:alert(1)"}</script>"#;
        assert_eq!(from_html(page, "file:///c:/x").unwrap().source, "");
    }

    #[test]
    fn durations() {
        assert_eq!(minutes("PT1H30M"), 90);
        assert_eq!(minutes("P0DT0H45M"), 45);
        assert_eq!(minutes("PT90M"), 90);
        assert_eq!(minutes("P1DT2H"), 1560);
        assert_eq!(minutes("45 min"), 45);
        assert_eq!(minutes("nonsense"), 0);
    }

    #[test]
    fn entities() {
        assert_eq!(plain("Mac &amp;amp; cheese &#8211; easy&#x21; &bogus; a&b"), "Mac & cheese – easy! &bogus; a&b");
    }

    #[test]
    fn pasted_text_with_headings() {
        let d = from_text("Tortilla de papas\nDe mi abuela\nIngredientes:\n- 4 papas\n- 6 huevos\nPreparación\n1. Pelar las papas.\n2) Freír.");
        assert_eq!(d.name, "Tortilla de papas");
        assert_eq!(d.ingredients, "4 papas\n6 huevos");
        assert_eq!(d.steps, "Pelar las papas.\nFreír.");
        assert_eq!(d.notes, "De mi abuela");
    }

    #[test]
    fn pasted_text_without_headings() {
        let d = from_text("Toast\n2 slices bread\n1 tbsp butter\nToast the bread and spread the butter.");
        assert_eq!(d.ingredients, "2 slices bread\n1 tbsp butter");
        assert_eq!(d.steps, "Toast the bread and spread the butter.");
    }
}
