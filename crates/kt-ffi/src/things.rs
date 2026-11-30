//! Cosas: the inventory calls (kt_tasks::things over a list document = one home). Dates are "YYYY-MM-DD" or "";
//! values are cents.

use std::time::{SystemTime, UNIX_EPOCH};

use kt_tasks::things as t;

use crate::{fail, KtError, KtNode};

#[derive(Clone, Debug, uniffi::Record)]
pub struct PlaceItem {
    pub id: String,
    pub name: String,
    /// The place it is inside ("" = top).
    pub inside: String,
    /// "House › Garage › Box 3".
    pub path: String,
    /// How deep it is (0 = top).
    pub depth: u32,
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct ThingItem {
    pub id: String,
    pub name: String,
    /// Its place id ("" = not said).
    pub place: String,
    /// Its place's path ("" = not said).
    pub path: String,
    pub qty: i64,
    /// Cents (0 = not said).
    pub value: i64,
    /// ISO code ("" = the home's).
    pub cur: String,
    pub bought: String,
    pub warranty: String,
    pub serial: String,
    pub notes: String,
    pub tags: Vec<String>,
    /// To whom ("" = at home).
    pub lent: String,
    pub lent_on: String,
    pub photo: bool,
    pub created_ms: u64,
    pub edited_ms: u64,
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct ThingDraft {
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

#[derive(Clone, Debug, uniffi::Record)]
pub struct TotalItem {
    /// The top place ("" = things with no place).
    pub place: String,
    pub cur: String,
    pub cents: i64,
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct DeletedItem {
    /// "place" | "thing"
    pub kind: String,
    pub id: String,
    pub name: String,
    pub deleted_ms: u64,
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct HomeImported {
    pub added: u32,
    pub same: u32,
    pub skipped: u32,
    /// Places added (a backup merge: homes added).
    pub places: u32,
    /// What was added, for Undo ([`KtNode::undo_import`]).
    pub thing_ids: Vec<String>,
    pub place_ids: Vec<String>,
}

/// What a file would bring in, before anything is written.
#[derive(Clone, Debug, uniffi::Record)]
pub struct FilePeek {
    pub things: u32,
    pub places: u32,
    /// Things in the file not in this home yet.
    pub new_things: u32,
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct DeletedHomeItem {
    pub list: crate::ListItem,
    pub things: u32,
}

fn place_item(all: &[t::Place], p: &t::Place) -> PlaceItem {
    let chain = t::place_chain(all, &p.id);
    PlaceItem { id: p.id.clone(), name: p.name.clone(), inside: p.inside.clone(), path: chain.iter().map(|x| x.name.as_str()).collect::<Vec<_>>().join(" › "), depth: chain.len().saturating_sub(1) as u32 }
}

fn item(all: &[t::Place], x: t::Thing) -> ThingItem {
    ThingItem {
        path: t::place_path(all, &x.place),
        id: x.id,
        name: x.name,
        place: x.place,
        qty: x.qty,
        value: x.value,
        cur: x.cur,
        bought: x.bought,
        warranty: x.warranty,
        serial: x.serial,
        notes: x.notes,
        tags: x.tags,
        lent: x.lent,
        lent_on: x.lent_on,
        photo: x.photo,
        created_ms: x.created.max(0) as u64,
        edited_ms: x.edited.max(0) as u64,
    }
}

fn draft(d: &ThingDraft) -> t::Draft {
    t::Draft { name: d.name.clone(), place: d.place.clone(), qty: d.qty, value: d.value, cur: d.cur.clone(), bought: d.bought.clone(), warranty: d.warranty.clone(), serial: d.serial.clone(), notes: d.notes.clone(), tags: d.tags.clone() }
}

fn now_ms() -> u64 {
    SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_millis() as u64).unwrap_or(0)
}

/// A Cosas JSON file as it is; anything else read as a spreadsheet exported from Cosas (U-C21).
fn as_backup(doc: &loro::LoroDoc, text: &str) -> kt_tasks::Result<String> {
    if text.trim_start().starts_with('{') { Ok(text.to_string()) } else { t::csv_as_backup(doc, text) }
}

fn imported(r: t::Imported) -> HomeImported {
    HomeImported { added: r.added as u32, same: r.same as u32, skipped: r.skipped as u32, places: r.places as u32, thing_ids: r.thing_ids, place_ids: r.place_ids }
}

/// A date as kept ("" when it isn't one): the app checks what was typed with this before saving.
#[uniffi::export]
pub fn clean_day(day: String) -> String {
    t::clean_date(&day)
}

/// Accent- and case-blind text (the app's own filters use the same rule as search).
#[uniffi::export]
pub fn fold_text(text: String) -> String {
    t::fold(&text)
}

impl KtNode {
    fn tread<T>(&self, list_id: &str, f: impl FnOnce(&loro::LoroDoc) -> T) -> Result<T, KtError> {
        let l = self.list(list_id)?;
        self.app.read(&l, f).map_err(fail)
    }

    fn tedit<T>(&self, list_id: &str, f: impl FnOnce(&loro::LoroDoc) -> kt_tasks::Result<T>) -> Result<T, KtError> {
        let l = self.list(list_id)?;
        let r = self.app.edit(&l, f).map_err(fail)?;
        self.notify();
        Ok(r)
    }
}

#[uniffi::export]
impl KtNode {
    /// The home's places, each with its path, in tree order (a place, then what is inside it, by name).
    pub fn places(&self, list_id: String) -> Result<Vec<PlaceItem>, KtError> {
        self.tread(&list_id, |d| {
            let all = t::places(d);
            let mut v: Vec<PlaceItem> = all.iter().map(|p| place_item(&all, p)).collect();
            v.sort_by_key(|p| t::fold(&p.path));
            v
        })
    }

    /// Add (`place_id` None) or change a place. Errors: "name", "loop", "too deep".
    pub fn set_place(&self, list_id: String, place_id: Option<String>, name: String, inside: String) -> Result<String, KtError> {
        self.tedit(&list_id, |d| t::set_place(d, place_id.as_deref(), &name, &inside, now_ms()))
    }

    /// Delete a place; what was in it moves to the place it was in. Returns what moved, for [`Self::undo_delete_place`].
    pub fn delete_place(&self, list_id: String, place_id: String) -> Result<Vec<String>, KtError> {
        self.tedit(&list_id, |d| t::delete_place(d, &place_id, now_ms()))
    }

    pub fn undo_delete_place(&self, list_id: String, place_id: String, moved: Vec<String>) -> Result<(), KtError> {
        self.tedit(&list_id, |d| t::undo_delete_place(d, &place_id, &moved))
    }

    /// Every thing in the home, by name.
    pub fn things(&self, list_id: String) -> Result<Vec<ThingItem>, KtError> {
        self.tread(&list_id, |d| {
            let ps = t::places(d);
            t::things(d).into_iter().map(|x| item(&ps, x)).collect()
        })
    }

    pub fn thing(&self, list_id: String, thing_id: String) -> Result<Option<ThingItem>, KtError> {
        self.tread(&list_id, |d| {
            let ps = t::places(d);
            t::thing(d, &thing_id).map(|x| item(&ps, x))
        })
    }

    /// Things holding every word of `query` (name, tags, serial, notes, lent to, place), in `place` and the places
    /// inside it ("" = anywhere).
    pub fn search_things(&self, list_id: String, query: String, place: String) -> Result<Vec<ThingItem>, KtError> {
        self.tread(&list_id, |d| {
            let ps = t::places(d);
            t::search(&t::things(d), &ps, &query, &place).into_iter().map(|x| item(&ps, x)).collect()
        })
    }

    /// Add (`thing_id` None) or change a thing. Errors: "name", "place", "too many things".
    pub fn set_thing(&self, list_id: String, thing_id: Option<String>, thing: ThingDraft) -> Result<String, KtError> {
        self.tedit(&list_id, |d| t::set_thing(d, thing_id.as_deref(), &draft(&thing), now_ms()))
    }

    pub fn move_thing(&self, list_id: String, thing_id: String, place: String) -> Result<(), KtError> {
        self.tedit(&list_id, |d| t::move_thing(d, &thing_id, &place))
    }

    pub fn delete_thing(&self, list_id: String, thing_id: String, undo: bool) -> Result<(), KtError> {
        self.tedit(&list_id, |d| t::delete_thing(d, &thing_id, now_ms(), undo))
    }

    /// Lent to `to` on `day`, or back home (`to` = "").
    pub fn lend_thing(&self, list_id: String, thing_id: String, to: String, day: String) -> Result<(), KtError> {
        self.tedit(&list_id, |d| t::lend(d, &thing_id, &to, &t::clean_date(&day)))
    }

    /// A thing with this name already here (accents, case and spaces ignored), other than `except_id`.
    pub fn same_name_thing(&self, list_id: String, name: String, except_id: String) -> Result<Option<ThingItem>, KtError> {
        self.tread(&list_id, |d| {
            let ps = t::places(d);
            let all = t::things(d);
            t::same_name(&all, &name, &except_id).cloned().map(|x| item(&ps, x))
        })
    }

    /// Warranties ending from `today` to `until` (both "YYYY-MM-DD"), soonest first.
    pub fn warranty_soon(&self, list_id: String, today: String, until: String) -> Result<Vec<ThingItem>, KtError> {
        self.tread(&list_id, |d| {
            let ps = t::places(d);
            t::warranty_soon(&t::things(d), &today, &until).into_iter().map(|x| item(&ps, x)).collect()
        })
    }

    /// What the things are worth per top place and currency (value × quantity); `home_cur` for things with none.
    pub fn totals(&self, list_id: String, home_cur: String) -> Result<Vec<TotalItem>, KtError> {
        self.tread(&list_id, |d| t::totals(&t::things(d), &t::places(d), &home_cur).into_iter().map(|((place, cur), cents)| TotalItem { place, cur, cents }).collect())
    }

    /// Deleted places and things, newest first; bring one back with `delete_thing(.., undo = true)` or
    /// `undo_delete_place(.., [])`.
    pub fn deleted_items(&self, list_id: String) -> Result<Vec<DeletedItem>, KtError> {
        self.tread(&list_id, |d| t::gone(d).into_iter().map(|(kind, id, name, ms)| DeletedItem { kind, id, name, deleted_ms: ms.max(0) as u64 }).collect())
    }

    /// The things with a photo (the rows load only these): their ids.
    pub fn things_with_photo(&self, list_id: String) -> Result<Vec<String>, KtError> {
        self.tread(&list_id, |d| t::photos(d).into_keys().collect())
    }

    /// A thing's photo (JPEG, already shrunk), or nothing: none set, or still on its way to this device.
    pub fn thing_photo(&self, list_id: String, thing_id: String) -> Result<Option<Vec<u8>>, KtError> {
        let l = self.list(&list_id)?;
        self.app.thing_photo(&l, &thing_id).map_err(fail)
    }

    /// Set a thing's one photo (the app shrinks it first), or remove it with nothing.
    pub fn set_thing_photo(&self, list_id: String, thing_id: String, photo: Option<Vec<u8>>) -> Result<(), KtError> {
        let l = self.list(&list_id)?;
        self.app.set_thing_photo(&l, &thing_id, photo.as_deref()).map_err(fail)?;
        self.notify();
        Ok(())
    }

    /// The whole home as a Cosas JSON backup (no photos).
    pub fn home_export_json(&self, list_id: String) -> Result<String, KtError> {
        self.tread(&list_id, t::export_json)
    }

    /// The things as CSV for a spreadsheet or the insurer; `head` = the 11 column names in the user's language;
    /// `semicolon` = ";" and a decimal comma (Spanish Excel).
    pub fn home_export_csv(&self, list_id: String, head: Vec<String>, home_cur: String, semicolon: bool) -> Result<String, KtError> {
        let h: Vec<&str> = head.iter().map(String::as_str).collect();
        self.tread(&list_id, |d| t::export_csv(d, &h, &home_cur, semicolon))
    }

    /// What a Cosas JSON file would bring in. Errors: "not a Cosas file".
    pub fn home_peek_file(&self, list_id: String, bytes: Vec<u8>) -> Result<FilePeek, KtError> {
        let text = String::from_utf8_lossy(&bytes).trim_start_matches('\u{feff}').to_string();
        self.tread(&list_id, |doc| as_backup(doc, &text).and_then(|j| t::peek_json(doc, &j)))?.map(|p| FilePeek { things: p.things as u32, places: p.places as u32, new_things: p.new_things as u32 }).map_err(|_| fail("not a Cosas file"))
    }

    /// Add a Cosas JSON file's places and things (a second import of the same file adds nothing).
    pub fn home_import_file(&self, list_id: String, bytes: Vec<u8>) -> Result<HomeImported, KtError> {
        let text = String::from_utf8_lossy(&bytes).trim_start_matches('\u{feff}').to_string();
        match self.tedit(&list_id, |doc| as_backup(doc, &text).and_then(|j| t::import_json(doc, &j, now_ms()))) {
            Ok(r) => Ok(imported(r)),
            Err(e) if matches!(&e, KtError::Failed { msg } if msg.contains("not a")) => Err(fail("not a Cosas file")),
            Err(e) => Err(e),
        }
    }

    /// Take back an import (the things and places it added).
    pub fn undo_import(&self, list_id: String, things: Vec<String>, places: Vec<String>) -> Result<(), KtError> {
        self.tedit(&list_id, |doc| t::undo_import(doc, &things, &places, now_ms()))
    }

    /// Deleted homes (APP-RULE 276), each with how many things; put one back with `restore_list`.
    pub fn deleted_homes(&self) -> Vec<DeletedHomeItem> {
        self.app
            .deleted_lists()
            .into_iter()
            .map(|l| {
                let n = self.app.read(&l, |d| t::things(d).len()).unwrap_or(0) as u32;
                DeletedHomeItem { list: self.list_item(l), things: n }
            })
            .collect()
    }

    /// Restore a backup file on a device already in use (APP-RULE 273): its things are added to the homes here with
    /// the same names (new homes for the others). `places` = homes added.
    pub fn merge_backup(&self, backup: Vec<u8>, password: Option<String>) -> Result<HomeImported, KtError> {
        let b = match kt_engine::replica::backup::open_with(&backup, password.as_deref()) {
            Ok(b) => b,
            Err(_) if kt_engine::replica::backup::needs_password(&backup) => return Err(fail(kt_engine::replica::backup::WRONG_PASSWORD)),
            Err(_) => return Err(fail("This isn't a Cosas backup file.")),
        };
        let (homes, added, same) = self.app.merge_backup(&b, now_ms()).map_err(fail)?;
        self.notify();
        Ok(HomeImported { added: added as u32, same: same as u32, skipped: 0, places: homes as u32, thing_ids: Vec::new(), place_ids: Vec::new() })
    }
}
