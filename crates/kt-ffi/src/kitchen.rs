//! Raices: the kitchen calls (kt_tasks::kitchen over a list document) and reading a recipe from a web page.
//! Days are "YYYY-MM-DD" in the person's own calendar (the app passes them).

use std::time::{Duration, SystemTime, UNIX_EPOCH};

use kt_tasks::kitchen as k;
use kt_tasks::recipe_page;

use crate::{fail, KtError, KtNode};

#[derive(Clone, Debug, uniffi::Record)]
pub struct RecipeItem {
    pub id: String,
    pub name: String,
    /// 0 = not said.
    pub serves: i64,
    /// Total minutes; 0 = not said.
    pub mins: i64,
    /// One per line; a line ending in ':' is a heading.
    pub ingredients: String,
    pub steps: String,
    pub tags: Vec<String>,
    pub source: String,
    pub notes: String,
    pub created_ms: u64,
    pub edited_ms: u64,
}

/// A recipe being written or read from a page (no id yet).
#[derive(Clone, Debug, uniffi::Record)]
pub struct RecipeDraft {
    pub name: String,
    pub serves: i64,
    pub mins: i64,
    pub ingredients: String,
    pub steps: String,
    pub tags: Vec<String>,
    pub source: String,
    pub notes: String,
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct MealItem {
    pub id: String,
    pub day: String,
    /// "breakfast" | "lunch" | "dinner" | "other"
    pub meal: String,
    /// "" = free text.
    pub recipe_id: String,
    pub text: String,
    /// 0 = the recipe's own.
    pub serves: i64,
    pub at_ms: u64,
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct ShopItem {
    pub id: String,
    pub name: String,
    /// When it was ticked (ms); 0 = still to buy.
    pub done_ms: u64,
    pub recipe_id: String,
    pub order: f64,
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct KitchenTag {
    pub tag: String,
    pub count: u32,
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct DeletedKitchenItem {
    pub list: crate::ListItem,
    pub recipes: u32,
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct RecipesImported {
    pub added: u32,
    pub same: u32,
    pub skipped: u32,
}

fn item(r: k::Recipe) -> RecipeItem {
    RecipeItem { id: r.id, name: r.name, serves: r.serves, mins: r.mins, ingredients: r.ingredients, steps: r.steps, tags: r.tags, source: r.source, notes: r.notes, created_ms: r.created, edited_ms: r.edited }
}

fn draft_of(d: k::Draft) -> RecipeDraft {
    RecipeDraft { name: d.name, serves: d.serves, mins: d.mins, ingredients: d.ingredients, steps: d.steps, tags: d.tags, source: d.source, notes: d.notes }
}

fn draft(d: &RecipeDraft) -> k::Draft {
    k::Draft { name: d.name.clone(), serves: d.serves, mins: d.mins, ingredients: d.ingredients.clone(), steps: d.steps.clone(), tags: d.tags.clone(), source: d.source.clone(), notes: d.notes.clone() }
}

fn meal(m: k::Meal) -> MealItem {
    MealItem { id: m.id, day: m.day, meal: m.meal, recipe_id: m.recipe, text: m.text, serves: m.serves, at_ms: m.at }
}

fn shop(x: k::Item) -> ShopItem {
    ShopItem { id: x.id, name: x.name, done_ms: x.done, recipe_id: x.recipe, order: x.order }
}

fn unshop(x: &ShopItem) -> k::Item {
    k::Item { id: x.id.clone(), name: x.name.clone(), done: x.done_ms, recipe: x.recipe_id.clone(), order: x.order }
}

fn now_ms() -> u64 {
    SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_millis() as u64).unwrap_or(0)
}

/// Scale one ingredient line ("2 cups flour" for 4 instead of 2 -> "4 cups flour").
#[uniffi::export]
pub fn scale_ingredient(line: String, recipe_serves: i64, want: i64) -> String {
    k::scale_line(&line, k::factor(recipe_serves, want))
}

/// The lines of a recipe's ingredients that are things to buy.
#[uniffi::export]
pub fn ingredient_lines(ingredients: String) -> Vec<String> {
    k::ingredient_lines(&ingredients)
}

/// A recipe from pasted text (first line = name; "Ingredients" / "Steps" headings in English or Spanish).
#[uniffi::export]
pub fn recipe_from_text(text: String) -> RecipeDraft {
    draft_of(recipe_page::from_text(&text))
}

/// A recipe from a page's HTML (its schema.org JSON-LD); None when the page has none.
#[uniffi::export]
pub fn recipe_from_html(html: String, url: String) -> Option<RecipeDraft> {
    recipe_page::from_html(&html, &url).map(draft_of)
}

/// The Monday of `day`'s week, and `day` + n days ("" for a day that isn't one).
#[uniffi::export]
pub fn week_start(day: String) -> String {
    k::week_start(&day)
}

#[uniffi::export]
pub fn add_days(day: String, n: i64) -> String {
    k::add_days(&day, n)
}

/// The first web address in a text (what Android's share sheet hands over: "Title https://site/recipe").
#[uniffi::export]
pub fn first_link(text: String) -> Option<String> {
    text.split_whitespace().map(|w| w.trim_matches(|c: char| "<>()[]\"'.,".contains(c))).find(|w| {
        let l = w.to_ascii_lowercase();
        l.starts_with("https://") || l.starts_with("http://")
    }).map(str::to_string)
}

impl KtNode {
    fn all_recipes(&self, list_id: &str) -> Result<Vec<k::Recipe>, KtError> {
        let l = self.list(list_id)?;
        self.app.read(&l, k::recipes).map_err(fail)
    }

    fn kedit<T>(&self, list_id: &str, f: impl FnOnce(&loro::LoroDoc) -> kt_tasks::Result<T>) -> Result<T, KtError> {
        let l = self.list(list_id)?;
        let r = self.app.edit(&l, f).map_err(fail)?;
        self.notify();
        Ok(r)
    }
}

#[uniffi::export]
impl KtNode {
    // ---- recipes ----

    /// Every recipe, by name.
    pub fn recipes(&self, list_id: String) -> Result<Vec<RecipeItem>, KtError> {
        Ok(self.all_recipes(&list_id)?.into_iter().map(item).collect())
    }

    pub fn recipe(&self, list_id: String, recipe_id: String) -> Result<Option<RecipeItem>, KtError> {
        let l = self.list(&list_id)?;
        Ok(self.app.read(&l, |d| k::recipe(d, &recipe_id)).map_err(fail)?.map(item))
    }

    /// Save a new recipe (`recipe_id` None) or change one; only what changed is written. Returns its id.
    pub fn set_recipe(&self, list_id: String, recipe_id: Option<String>, recipe: RecipeDraft) -> Result<String, KtError> {
        let d = draft(&recipe);
        self.kedit(&list_id, |doc| k::set_recipe(doc, recipe_id.as_deref(), &d, now_ms()))
    }

    /// Delete a recipe; `undo` = true brings it back.
    pub fn delete_recipe(&self, list_id: String, recipe_id: String, undo: bool) -> Result<(), KtError> {
        self.kedit(&list_id, |doc| k::delete_recipe(doc, &recipe_id, now_ms(), undo))
    }

    /// Recipes with every word of `query` (name, ingredients, tags, notes; case and accents ignored) and the tag
    /// `tag` ("" = any).
    pub fn search_recipes(&self, list_id: String, query: String, tag: String) -> Result<Vec<RecipeItem>, KtError> {
        Ok(k::search(&self.all_recipes(&list_id)?, &query, &tag).into_iter().map(item).collect())
    }

    pub fn recipe_tags(&self, list_id: String) -> Result<Vec<KitchenTag>, KtError> {
        Ok(k::tag_counts(&self.all_recipes(&list_id)?).into_iter().map(|(tag, n)| KitchenTag { tag, count: n as u32 }).collect())
    }

    /// A recipe as plain text (to share or print), with the words in the app's language.
    pub fn recipe_text(&self, list_id: String, recipe_id: String, serves_word: String, mins_word: String, ingredients_word: String, steps_word: String) -> Result<String, KtError> {
        let l = self.list(&list_id)?;
        let r = self.app.read(&l, |d| k::recipe(d, &recipe_id)).map_err(fail)?.ok_or_else(|| fail("no such recipe"))?;
        Ok(k::recipe_text(&r, &serves_word, &mins_word, &ingredients_word, &steps_word))
    }

    /// Every recipe as one JSON file (Raices's own format; import takes it back).
    pub fn recipes_export_json(&self, list_id: String) -> Result<String, KtError> {
        Ok(k::export_json(&self.all_recipes(&list_id)?))
    }

    pub fn recipes_import_json(&self, list_id: String, json: String) -> Result<RecipesImported, KtError> {
        let r = self.kedit(&list_id, |doc| k::import_json(doc, &json, now_ms()))?;
        Ok(RecipesImported { added: r.added as u32, same: r.same as u32, skipped: r.skipped as u32 })
    }

    /// Download a recipe page and read its recipe (never through our servers: this device asks the site). Off the UI
    /// thread: up to 20 s. Errors: "not a web address", "no connection", "the site refused", "couldn't open that
    /// page" (not found, or not a page), "no recipe found on that page".
    pub fn recipe_from_url(&self, url: String) -> Result<RecipeDraft, KtError> {
        let u = url.trim().to_string();
        let low = u.to_ascii_lowercase();
        if !(low.starts_with("https://") || low.starts_with("http://")) || u.contains(char::is_whitespace) {
            return Err(fail("not a web address"));
        }
        let html: Result<Vec<u8>, &str> = self.rt.block_on(async {
            let client = kt_net::http::client(Duration::from_secs(20)).ok_or("couldn't open that page")?;
            let resp = client
                .get(&u)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36 Raices/1.0")
                .header("Accept", "text/html,application/xhtml+xml")
                .header("Accept-Language", "es,en;q=0.8")
                .send()
                .await
                .map_err(|e| if e.is_connect() || e.is_timeout() { "no connection" } else { "couldn't open that page" })?;
            let code = resp.status().as_u16();
            if matches!(code, 401 | 403 | 429 | 451) || (code == 503 && resp.headers().contains_key("cf-mitigated")) {
                return Err("the site refused");
            }
            if !resp.status().is_success() {
                return Err("couldn't open that page");
            }
            kt_net::http::bytes_capped(resp, recipe_page::MAX_PAGE).await.ok_or("couldn't open that page")
        });
        let html = html.map_err(fail)?;
        recipe_page::from_html(&String::from_utf8_lossy(&html), &u).map(draft_of).ok_or_else(|| fail("no recipe found on that page"))
    }

    /// Deleted kitchens (APP-RULE 276), each with its recipes; put one back with `restore_list`.
    pub fn deleted_kitchens(&self) -> Vec<DeletedKitchenItem> {
        self.app
            .deleted_lists()
            .into_iter()
            .map(|l| {
                let n = self.app.read(&l, |d| k::recipes(d).len()).unwrap_or(0) as u32;
                DeletedKitchenItem { list: self.list_item(l), recipes: n }
            })
            .collect()
    }

    /// Restore a backup file on a device already in use (APP-RULE 273): its recipes are added to the kitchens here
    /// with the same names (new kitchens for the others). `skipped` = kitchens added.
    pub fn merge_backup(&self, backup: Vec<u8>, password: Option<String>) -> Result<RecipesImported, KtError> {
        let b = match kt_engine::replica::backup::open_with(&backup, password.as_deref()) {
            Ok(b) => b,
            Err(_) if kt_engine::replica::backup::needs_password(&backup) => return Err(fail(kt_engine::replica::backup::WRONG_PASSWORD)),
            Err(_) => return Err(fail("This isn't an Raices backup file.")),
        };
        let (kitchens, added, same) = self.app.merge_backup(&b, now_ms()).map_err(fail)?;
        self.notify();
        Ok(RecipesImported { added: added as u32, same: same as u32, skipped: kitchens as u32 })
    }

    // ---- meal plan ----

    /// Meals planned from `from` to `to` (both included).
    pub fn plan(&self, list_id: String, from: String, to: String) -> Result<Vec<MealItem>, KtError> {
        let l = self.list(&list_id)?;
        Ok(self.app.read(&l, |d| k::plan(d, &from, &to)).map_err(fail)?.into_iter().map(meal).collect())
    }

    /// Plan a recipe (`recipe_id`) or a free text on a day. Returns its id.
    pub fn add_meal(&self, list_id: String, day: String, meal: String, recipe_id: String, text: String, serves: i64) -> Result<String, KtError> {
        self.kedit(&list_id, |doc| k::add_meal(doc, &day, &meal, &recipe_id, &text, serves, now_ms()))
    }

    #[allow(clippy::too_many_arguments)]
    pub fn set_meal(&self, list_id: String, meal_id: String, day: String, meal: String, recipe_id: String, text: String, serves: i64) -> Result<(), KtError> {
        self.kedit(&list_id, |doc| k::set_meal(doc, &meal_id, &day, &meal, &recipe_id, &text, serves))
    }

    pub fn delete_meal(&self, list_id: String, meal_id: String) -> Result<(), KtError> {
        self.kedit(&list_id, |doc| k::delete_meal(doc, &meal_id))
    }

    /// Put a deleted meal back (Undo), as it was read.
    pub fn restore_meal(&self, list_id: String, meal: MealItem) -> Result<(), KtError> {
        let m = k::Meal { id: meal.id, day: meal.day, meal: meal.meal, recipe: meal.recipe_id, text: meal.text, serves: meal.serves, at: meal.at_ms };
        self.kedit(&list_id, |doc| k::restore_meal(doc, &m))
    }

    // ---- shopping list ----

    /// To buy first (in the order added), then ticked ones.
    pub fn shopping(&self, list_id: String) -> Result<Vec<ShopItem>, KtError> {
        let l = self.list(&list_id)?;
        Ok(self.app.read(&l, k::items).map_err(fail)?.into_iter().map(shop).collect())
    }

    /// Add lines (a line already on the list and not ticked isn't added twice). Returns how many were added.
    pub fn add_to_list(&self, list_id: String, lines: Vec<String>) -> Result<u32, KtError> {
        self.kedit(&list_id, |doc| k::add_items(doc, &lines, "", now_ms())).map(|n| n as u32)
    }

    /// A recipe's ingredients for `serves` (0 = as written). Returns how many lines were added.
    pub fn add_recipe_to_list(&self, list_id: String, recipe_id: String, serves: i64) -> Result<u32, KtError> {
        self.kedit(&list_id, |doc| k::add_recipe_to_list(doc, &recipe_id, serves, now_ms())).map(|n| n as u32)
    }

    /// Chosen lines of a recipe (already scaled; staples left out by the person) onto the list, counted as that
    /// recipe's (amounts from other recipes add up; the same recipe again adds nothing). Returns how many were added.
    pub fn add_lines_for_recipe(&self, list_id: String, recipe_id: String, lines: Vec<String>) -> Result<u32, KtError> {
        self.kedit(&list_id, |doc| k::add_items(doc, &lines, &recipe_id, now_ms())).map(|n| n as u32)
    }

    /// Every planned recipe from `from` to `to`, each for its planned servings. Returns how many lines were added.
    pub fn add_plan_to_list(&self, list_id: String, from: String, to: String) -> Result<u32, KtError> {
        self.kedit(&list_id, |doc| k::add_plan_to_list(doc, &from, &to, now_ms())).map(|n| n as u32)
    }

    pub fn rename_item(&self, list_id: String, item_id: String, name: String) -> Result<(), KtError> {
        self.kedit(&list_id, |doc| k::set_item(doc, &item_id, &name))
    }

    pub fn tick_item(&self, list_id: String, item_id: String, done: bool) -> Result<(), KtError> {
        self.kedit(&list_id, |doc| k::tick_item(doc, &item_id, done, now_ms()))
    }

    pub fn delete_item(&self, list_id: String, item_id: String) -> Result<(), KtError> {
        self.kedit(&list_id, |doc| k::delete_item(doc, &item_id))
    }

    /// Remove every ticked item; returns them for Undo ([`KtNode::restore_items`]).
    pub fn clear_ticked(&self, list_id: String) -> Result<Vec<ShopItem>, KtError> {
        self.kedit(&list_id, k::clear_ticked).map(|v| v.into_iter().map(shop).collect())
    }

    pub fn restore_items(&self, list_id: String, items: Vec<ShopItem>) -> Result<(), KtError> {
        let v: Vec<k::Item> = items.iter().map(unshop).collect();
        self.kedit(&list_id, |doc| k::restore_items(doc, &v))
    }
}
