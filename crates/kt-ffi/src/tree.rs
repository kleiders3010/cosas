//! Raíces: the tree calls (kt_tasks::tree over a list document). Dates are kept as "YYYY", "YYYY-MM", "YYYY-MM-DD",
//! "~" in front = about ([`kt_tasks::tree::clean_when`]); the app shows them in the person's language.

use std::time::{SystemTime, UNIX_EPOCH};

use kt_tasks::tree as t;

use crate::{fail, KtError, KtNode};

#[derive(Clone, Debug, uniffi::Record)]
pub struct RelativeItem {
    pub id: String,
    pub given: String,
    pub family: String,
    /// "f" | "m" | "" (not said)
    pub sex: String,
    pub born: String,
    pub born_place: String,
    pub died: String,
    pub died_place: String,
    /// Has died (also with no date known).
    pub dead: bool,
    pub notes: String,
    /// Also known as: married names, nicknames.
    pub aka: String,
    /// The family id of their parents ("" = not known).
    pub parents_family: String,
    pub created_ms: u64,
    pub edited_ms: u64,
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct RelativeDraft {
    pub given: String,
    pub family: String,
    pub sex: String,
    pub born: String,
    pub born_place: String,
    pub died: String,
    pub died_place: String,
    pub dead: bool,
    pub notes: String,
    pub aka: String,
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct FamilyItem {
    pub id: String,
    /// The two partners' person ids ("" = not known).
    pub a: String,
    pub b: String,
    pub wed: String,
    pub place: String,
    /// Divorced or separated.
    pub ended: bool,
}

/// One of a person's families: the partner (None = not known) and their children, oldest first.
#[derive(Clone, Debug, uniffi::Record)]
pub struct PartnerItem {
    pub family: FamilyItem,
    pub partner: Option<RelativeItem>,
    pub children: Vec<RelativeItem>,
}

/// A person with the family around them.
#[derive(Clone, Debug, uniffi::Record)]
pub struct RelativePage {
    pub person: RelativeItem,
    /// 0, 1 or 2 known parents.
    pub parents: Vec<RelativeItem>,
    /// Their parents' family ("" = none yet).
    pub parents_family: String,
    pub siblings: Vec<RelativeItem>,
    pub partners: Vec<PartnerItem>,
}

/// A place in a pedigree: Ahnentafel number `n` (1 = the person, 2n and 2n+1 = the parents of n).
#[derive(Clone, Debug, uniffi::Record)]
pub struct PedigreeSlot {
    pub n: u64,
    pub person: RelativeItem,
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct DescendantItem {
    /// 1 = children, 2 = grandchildren...
    pub generation: u32,
    pub person: RelativeItem,
    pub family_id: String,
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct TreeImported {
    pub added: u32,
    pub same: u32,
    pub skipped: u32,
    pub families: u32,
    /// What was added, for Undo ([`KtNode::undo_import`]).
    pub people_ids: Vec<String>,
    pub family_ids: Vec<String>,
    /// GEDCOM: sources and photos in the file, which aren't brought in.
    pub sources: u32,
    pub photos: u32,
}

/// What a file would bring in, before anything is written.
#[derive(Clone, Debug, uniffi::Record)]
pub struct FilePeek {
    /// "gedcom" | "raices"
    pub kind: String,
    pub people: u32,
    pub families: u32,
    /// People in the file not in this tree yet.
    pub new_people: u32,
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct DuplicatePair {
    pub a: RelativeItem,
    pub b: RelativeItem,
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct DeletedRelative {
    pub person: RelativeItem,
    pub deleted_ms: u64,
}

/// How one person is related to another ([`kt_tasks::tree::Relation`]).
#[derive(Clone, Debug, uniffi::Record)]
pub struct RelationItem {
    /// "blood" | "partner" | "partner_of_relative" | "relative_of_partner"
    pub kind: String,
    pub up_a: u32,
    pub up_b: u32,
    pub common: Vec<RelativeItem>,
    pub via: Option<RelativeItem>,
    pub path: Vec<RelativeItem>,
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct DeletedTreeItem {
    pub list: crate::ListItem,
    pub people: u32,
}

fn item(p: t::Person) -> RelativeItem {
    RelativeItem { id: p.id, given: p.given, family: p.family, sex: p.sex, born: p.born, born_place: p.bplace, died: p.died, died_place: p.dplace, dead: p.dead, notes: p.notes, aka: p.aka, parents_family: p.parents, created_ms: p.created, edited_ms: p.edited }
}

fn fam(f: t::Family) -> FamilyItem {
    FamilyItem { id: f.id, a: f.a, b: f.b, wed: f.wed, place: f.place, ended: f.ended }
}

fn draft(d: &RelativeDraft) -> t::Draft {
    t::Draft { given: d.given.clone(), family: d.family.clone(), sex: d.sex.clone(), born: d.born.clone(), bplace: d.born_place.clone(), died: d.died.clone(), dplace: d.died_place.clone(), dead: d.dead, notes: d.notes.clone(), aka: d.aka.clone() }
}

fn now_ms() -> u64 {
    SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_millis() as u64).unwrap_or(0)
}

fn this_year() -> i64 {
    1970 + (now_ms() / 31_556_952_000) as i64
}

fn imported(r: t::Imported) -> TreeImported {
    TreeImported { added: r.added as u32, same: r.same as u32, skipped: r.skipped as u32, families: r.families as u32, people_ids: r.people_ids, family_ids: r.family_ids, sources: r.sources as u32, photos: r.photos as u32 }
}

/// A date as kept ("" when it isn't one): the app checks what was typed with this before saving.
#[uniffi::export]
pub fn clean_when(when: String) -> String {
    t::clean_when(&when)
}

/// The year of a kept date (0 = not known).
#[uniffi::export]
pub fn year_of(when: String) -> i64 {
    t::year_of(&when).unwrap_or(0)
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
    /// Everyone in the tree, by surname then given name.
    pub fn relatives(&self, list_id: String) -> Result<Vec<RelativeItem>, KtError> {
        Ok(self.tread(&list_id, t::people)?.into_iter().map(item).collect())
    }

    pub fn relative(&self, list_id: String, person_id: String) -> Result<Option<RelativeItem>, KtError> {
        Ok(self.tread(&list_id, |d| t::person(d, &person_id))?.map(item))
    }

    /// A person with their parents, brothers and sisters, partners and children (None when they are gone).
    pub fn relative_page(&self, list_id: String, person_id: String) -> Result<Option<RelativePage>, KtError> {
        self.tread(&list_id, |d| {
            let tr = t::Tree::read(d);
            let get = |id: &str| tr.people.get(id).cloned().map(item);
            let me = get(&person_id)?;
            let (a, b, f) = tr.parents(&person_id);
            let parents = [a, b].iter().filter_map(|x| get(x)).collect();
            let siblings = tr.siblings(&person_id).iter().filter_map(|x| get(x)).collect();
            let partners = tr
                .partners(&person_id)
                .into_iter()
                .map(|(fid, other)| PartnerItem { family: fam(tr.families[&fid].clone()), partner: get(&other), children: tr.children_of(&fid).iter().filter_map(|x| get(x)).collect() })
                .collect();
            Some(RelativePage { person: me, parents, parents_family: f, siblings, partners })
        })
    }

    /// Save a new person (`person_id` None) or change one; only what changed is written. Returns their id.
    /// Errors: "name" (no name at all), "date" (a date that isn't one).
    pub fn set_relative(&self, list_id: String, person_id: Option<String>, person: RelativeDraft) -> Result<String, KtError> {
        let d = draft(&person);
        self.tedit(&list_id, |doc| t::set_person(doc, person_id.as_deref(), &d, now_ms()))
    }

    /// Delete a person; `undo` = true brings them back.
    pub fn delete_relative(&self, list_id: String, person_id: String, undo: bool) -> Result<(), KtError> {
        self.tedit(&list_id, |doc| t::delete_person(doc, &person_id, now_ms(), undo))
    }

    /// People with every word of `query` in their names, places, dates or notes (case and accents ignored).
    pub fn search_relatives(&self, list_id: String, query: String) -> Result<Vec<RelativeItem>, KtError> {
        Ok(self.tread(&list_id, |d| t::search(&t::people(d), &query))?.into_iter().map(item).collect())
    }

    /// `parent` becomes a parent of `child`. Errors: "loop" (they would be their own ancestor), "two parents already".
    pub fn add_parent(&self, list_id: String, child_id: String, parent_id: String) -> Result<String, KtError> {
        self.tedit(&list_id, |doc| t::add_parent(doc, &child_id, &parent_id, now_ms()))
    }

    /// `partner` becomes a partner of `person` (a family of the two). `their_children`: the person's children whose
    /// other parent isn't known are this partner's too (asked in the app). Returns the family id.
    pub fn add_partner(&self, list_id: String, person_id: String, partner_id: String, their_children: bool) -> Result<String, KtError> {
        self.tedit(&list_id, |doc| t::add_partner(doc, &person_id, &partner_id, their_children, now_ms()))
    }

    /// "Not their parent": only `parent` stops being `child`'s parent; the other parent and the siblings stay.
    pub fn remove_parent(&self, list_id: String, child_id: String, parent_id: String) -> Result<(), KtError> {
        self.tedit(&list_id, |doc| t::remove_parent(doc, &child_id, &parent_id, now_ms()))
    }

    /// "Not a couple": `keep` stays and the other partner leaves; children stay `keep`'s. Returns whether there
    /// were children (false: the couple was removed whole; undo with `delete_family(.., true)`, else `set_family`).
    pub fn leave_couple(&self, list_id: String, family_id: String, keep_id: String) -> Result<bool, KtError> {
        self.tedit(&list_id, |doc| t::leave_couple(doc, &family_id, &keep_id, now_ms()))
    }

    /// People already in the tree who may be the one being written (`except`: the one being edited, or "").
    pub fn likely_same(&self, list_id: String, person: RelativeDraft, except_id: String) -> Result<Vec<RelativeItem>, KtError> {
        let d = draft(&person);
        Ok(self.tread(&list_id, |doc| t::likely_same(doc, &d, &except_id))?.into_iter().map(item).collect())
    }

    /// Pairs that may be one person entered twice.
    pub fn duplicates(&self, list_id: String) -> Result<Vec<DuplicatePair>, KtError> {
        self.tread(&list_id, |doc| {
            let tr = t::Tree::read(doc);
            t::duplicates(doc).into_iter().filter_map(|(a, b)| Some(DuplicatePair { a: item(tr.people.get(&a)?.clone()), b: item(tr.people.get(&b)?.clone()) })).collect()
        })
    }

    /// "They are different people": not offered as duplicates again.
    pub fn mark_different(&self, list_id: String, a: String, b: String) -> Result<(), KtError> {
        self.tedit(&list_id, |doc| t::mark_different(doc, &a, &b))
    }

    /// One person entered twice: `drop` goes into `keep`. Returns what [`Self::undo_merge`] needs. Errors: "loop".
    pub fn merge_relatives(&self, list_id: String, keep_id: String, drop_id: String) -> Result<String, KtError> {
        self.tedit(&list_id, |doc| t::merge_people(doc, &keep_id, &drop_id, now_ms()))
    }

    pub fn undo_merge(&self, list_id: String, undo: String) -> Result<(), KtError> {
        self.tedit(&list_id, |doc| t::undo_merge(doc, &undo))
    }

    /// Deleted people, newest first (put one back with `delete_relative(.., true)`).
    pub fn deleted_relatives(&self, list_id: String) -> Result<Vec<DeletedRelative>, KtError> {
        Ok(self.tread(&list_id, t::gone_people)?.into_iter().map(|(p, ms)| DeletedRelative { person: item(p), deleted_ms: ms }).collect())
    }

    /// How `b` is related to `a` (None: the tree doesn't link them).
    /// The people with a photo (the rows load only these): their ids.
    pub fn relatives_with_photo(&self, list_id: String) -> Result<Vec<String>, KtError> {
        let l = self.list(&list_id)?;
        Ok(self.app.read(&l, |d| kt_tasks::tree::photos(d).into_keys().collect()).map_err(fail)?)
    }

    /// A person's photo (JPEG, already shrunk), or nothing: none set, or still on its way to this device.
    pub fn relative_photo(&self, list_id: String, person: String) -> Result<Option<Vec<u8>>, KtError> {
        let l = self.list(&list_id)?;
        self.app.person_photo(&l, &person).map_err(fail)
    }

    /// Set a person's one photo (the app shrinks it first), or remove it with nothing.
    pub fn set_relative_photo(&self, list_id: String, person: String, photo: Option<Vec<u8>>) -> Result<(), KtError> {
        let l = self.list(&list_id)?;
        self.app.set_person_photo(&l, &person, photo.as_deref()).map_err(fail)?;
        self.notify();
        Ok(())
    }

    pub fn relation(&self, list_id: String, a: String, b: String) -> Result<Option<RelationItem>, KtError> {
        self.tread(&list_id, |doc| {
            let tr = t::Tree::read(doc);
            let get = |id: &str| tr.people.get(id).cloned().map(item);
            tr.relation(&a, &b).map(|r| RelationItem {
                kind: r.kind,
                up_a: r.up_a as u32,
                up_b: r.up_b as u32,
                common: r.common.iter().filter_map(|x| get(x)).collect(),
                via: get(&r.via),
                path: r.path.iter().filter_map(|x| get(x)).collect(),
            })
        })
    }

    /// `child` becomes a child of `parent` and `other_parent` ("" = not known). Returns the family id.
    pub fn add_child(&self, list_id: String, parent_id: String, other_parent_id: String, child_id: String) -> Result<String, KtError> {
        self.tedit(&list_id, |doc| t::add_child(doc, &parent_id, &other_parent_id, &child_id, now_ms()))
    }

    /// Whose child `child` is: a family id, or "" (parents not known: takes them off their parents).
    pub fn set_parents(&self, list_id: String, child_id: String, family_id: String) -> Result<(), KtError> {
        self.tedit(&list_id, |doc| t::set_parents(doc, &child_id, &family_id))
    }

    pub fn family(&self, list_id: String, family_id: String) -> Result<Option<FamilyItem>, KtError> {
        Ok(self.tread(&list_id, |d| t::family(d, &family_id))?.map(fam))
    }

    /// Change a family: its partners, when and where they married, whether it ended.
    pub fn set_family(&self, list_id: String, family: FamilyItem) -> Result<(), KtError> {
        self.tedit(&list_id, |doc| t::set_family(doc, &family.id, &family.a, &family.b, &family.wed, &family.place, family.ended))
    }

    /// Remove a couple (its children keep their own entries, with no parents); `undo` brings it back.
    pub fn delete_family(&self, list_id: String, family_id: String, undo: bool) -> Result<(), KtError> {
        self.tedit(&list_id, |doc| t::delete_family(doc, &family_id, now_ms(), undo))
    }

    /// The pedigree of `person`: `generations` levels (1 = only them).
    pub fn pedigree(&self, list_id: String, person_id: String, generations: u32) -> Result<Vec<PedigreeSlot>, KtError> {
        self.tread(&list_id, |d| {
            let tr = t::Tree::read(d);
            tr.pedigree(&person_id, generations as usize).into_iter().filter_map(|(n, id)| tr.people.get(&id).cloned().map(|p| PedigreeSlot { n, person: item(p) })).collect()
        })
    }

    /// Everyone descending from `person`, depth first, for `generations` levels.
    pub fn descendants(&self, list_id: String, person_id: String, generations: u32) -> Result<Vec<DescendantItem>, KtError> {
        self.tread(&list_id, |d| {
            let tr = t::Tree::read(d);
            tr.descendants(&person_id, generations as usize)
                .into_iter()
                .filter_map(|(g, id, f)| tr.people.get(&id).cloned().map(|p| DescendantItem { generation: g as u32, person: item(p), family_id: f }))
                .collect()
        })
    }

    /// The whole tree as a Raíces JSON backup.
    pub fn tree_export_json(&self, list_id: String) -> Result<String, KtError> {
        self.tread(&list_id, t::export_json)
    }

    pub fn tree_import_json(&self, list_id: String, json: String) -> Result<TreeImported, KtError> {
        Ok(imported(self.tedit(&list_id, |doc| t::import_json(doc, &json, now_ms()))?))
    }

    /// The whole tree as GEDCOM 5.5.1, for any family tree program. `private`: living people with their names only.
    pub fn tree_export_gedcom(&self, list_id: String, private: bool) -> Result<String, KtError> {
        self.tread(&list_id, |d| t::export_gedcom(d, "Raices", private, this_year()))
    }

    /// What a file (GEDCOM in any character set, or a Raíces JSON file) would bring in. Errors: "not a tree file".
    pub fn tree_peek_file(&self, list_id: String, bytes: Vec<u8>) -> Result<FilePeek, KtError> {
        let p = if t::looks_like_gedcom(&bytes) {
            let text = t::decode_gedcom(&bytes);
            self.tread(&list_id, |doc| t::peek_gedcom(doc, &text))?
        } else {
            let text = String::from_utf8_lossy(&bytes).trim_start_matches('\u{feff}').to_string();
            self.tread(&list_id, |doc| t::peek_json(doc, &text))?
        };
        p.map(|p| FilePeek { kind: p.kind, people: p.people as u32, families: p.families as u32, new_people: p.new_people as u32 }).map_err(|_| fail("not a tree file"))
    }

    /// Add a file's people: GEDCOM (any character set; a second import of the same file adds only new people) or a
    /// Raíces JSON file. `spanish`: words written into notes (occupation, baptism) in Spanish. Errors: "not a tree file".
    pub fn tree_import_file(&self, list_id: String, bytes: Vec<u8>, spanish: bool) -> Result<TreeImported, KtError> {
        let r = if t::looks_like_gedcom(&bytes) {
            let text = t::decode_gedcom(&bytes);
            self.tedit(&list_id, |doc| t::import_gedcom(doc, &text, now_ms(), spanish))
        } else {
            let text = String::from_utf8_lossy(&bytes).trim_start_matches('\u{feff}').to_string();
            self.tedit(&list_id, |doc| t::import_json(doc, &text, now_ms()))
        };
        match r {
            Ok(r) => Ok(imported(r)),
            Err(e) if matches!(&e, KtError::Failed { msg } if msg.contains("not a")) => Err(fail("not a tree file")),
            Err(e) => Err(e),
        }
    }

    /// Take back an import (the people and families it added).
    pub fn undo_import(&self, list_id: String, people: Vec<String>, families: Vec<String>) -> Result<(), KtError> {
        self.tedit(&list_id, |doc| t::undo_import(doc, &people, &families, now_ms()))
    }

    /// Deleted trees (APP-RULE 276), each with how many people; put one back with `restore_list`.
    pub fn deleted_trees(&self) -> Vec<DeletedTreeItem> {
        self.app
            .deleted_lists()
            .into_iter()
            .map(|l| {
                let n = self.app.read(&l, |d| t::people(d).len()).unwrap_or(0) as u32;
                DeletedTreeItem { list: self.list_item(l), people: n }
            })
            .collect()
    }

    /// Restore a backup file on a device already in use (APP-RULE 273): its people are added to the trees here with
    /// the same names (new trees for the others). `families` = trees added.
    pub fn merge_backup(&self, backup: Vec<u8>, password: Option<String>) -> Result<TreeImported, KtError> {
        let b = match kt_engine::replica::backup::open_with(&backup, password.as_deref()) {
            Ok(b) => b,
            Err(_) if kt_engine::replica::backup::needs_password(&backup) => return Err(fail(kt_engine::replica::backup::WRONG_PASSWORD)),
            Err(_) => return Err(fail("This isn't a Raíces backup file.")),
        };
        let (trees, added, same) = self.app.merge_backup(&b, now_ms()).map_err(fail)?;
        self.notify();
        Ok(TreeImported { added: added as u32, same: same as u32, skipped: 0, families: trees as u32, people_ids: Vec::new(), family_ids: Vec::new(), sources: 0, photos: 0 })
    }
}
