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
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct DeletedTreeItem {
    pub list: crate::ListItem,
    pub people: u32,
}

fn item(p: t::Person) -> RelativeItem {
    RelativeItem { id: p.id, given: p.given, family: p.family, sex: p.sex, born: p.born, born_place: p.bplace, died: p.died, died_place: p.dplace, dead: p.dead, notes: p.notes, parents_family: p.parents, created_ms: p.created, edited_ms: p.edited }
}

fn fam(f: t::Family) -> FamilyItem {
    FamilyItem { id: f.id, a: f.a, b: f.b, wed: f.wed, place: f.place, ended: f.ended }
}

fn draft(d: &RelativeDraft) -> t::Draft {
    t::Draft { given: d.given.clone(), family: d.family.clone(), sex: d.sex.clone(), born: d.born.clone(), bplace: d.born_place.clone(), died: d.died.clone(), dplace: d.died_place.clone(), dead: d.dead, notes: d.notes.clone() }
}

fn now_ms() -> u64 {
    SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_millis() as u64).unwrap_or(0)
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

    /// `partner` becomes a partner of `person` (a family of the two). Returns the family id.
    pub fn add_partner(&self, list_id: String, person_id: String, partner_id: String) -> Result<String, KtError> {
        self.tedit(&list_id, |doc| t::add_partner(doc, &person_id, &partner_id, now_ms()))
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
        let r = self.tedit(&list_id, |doc| t::import_json(doc, &json, now_ms()))?;
        Ok(TreeImported { added: r.added as u32, same: r.same as u32, skipped: r.skipped as u32, families: r.families as u32 })
    }

    /// The whole tree as GEDCOM 5.5.1, for any family tree program.
    pub fn tree_export_gedcom(&self, list_id: String) -> Result<String, KtError> {
        self.tread(&list_id, |d| t::export_gedcom(d, "Raices"))
    }

    /// Add the people of a GEDCOM file from another program (each one as new). Errors: "not a GEDCOM file".
    pub fn tree_import_gedcom(&self, list_id: String, text: String) -> Result<TreeImported, KtError> {
        let r = self.tedit(&list_id, |doc| t::import_gedcom(doc, &text, now_ms()))?;
        Ok(TreeImported { added: r.added as u32, same: r.same as u32, skipped: r.skipped as u32, families: r.families as u32 })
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
        Ok(TreeImported { added: added as u32, same: same as u32, skipped: 0, families: trees as u32 })
    }
}
