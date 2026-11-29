//! "Undo a device's changes" in a kitchen (from Cada/Sobres S4-1: undo_by walked only the task tree). A kitchen keeps
//! recipes ("recipe"), meals ("plan"), list items ("shop") and its name ("meta") in maps: what the lost device added
//! since is removed, what it deleted comes back, what it changed goes back, and what the other device did meanwhile
//! stays.
//! pinned: names and ids are this test's own stand-ins; peers 1 (phone) and 2 (lost tablet)

use std::collections::HashSet;
use std::time::{Duration, SystemTime, UNIX_EPOCH};

use kt_tasks::history::undo_by;
use kt_tasks::kitchen as k;
use loro::LoroDoc;

fn names(doc: &LoroDoc) -> (Vec<String>, Vec<String>, Vec<String>) {
    (
        k::recipes(doc).into_iter().map(|r| format!("{}|{}", r.name, r.steps)).collect(),
        k::plan(doc, "2026-01-01", "2026-12-31").into_iter().map(|m| format!("{} {}", m.day, m.meal)).collect(),
        k::items(doc).into_iter().map(|x| x.name).collect(),
    )
}

#[test]
fn undo_a_devices_kitchen_changes() {
    let doc = LoroDoc::new();
    doc.set_peer_id(1).unwrap();
    doc.set_record_timestamp(true);
    let soup = k::set_recipe(&doc, None, &k::Draft { name: "Soup".into(), steps: "Boil".into(), ..Default::default() }, 1).unwrap();
    let cake = k::set_recipe(&doc, None, &k::Draft { name: "Cake".into(), steps: "Bake".into(), ..Default::default() }, 1).unwrap();
    let dinner = k::add_meal(&doc, "2026-11-30", "dinner", &soup, "", 0, 1).unwrap();
    k::add_items(&doc, &["Milk".into()], "", 1).unwrap();
    kt_tasks::rename_list(&doc, "Cocina").unwrap();
    doc.commit();

    std::thread::sleep(Duration::from_millis(1100));
    let since = SystemTime::now().duration_since(UNIX_EPOCH).unwrap().as_millis() as u64;
    std::thread::sleep(Duration::from_millis(1100));

    let tab = doc.fork();
    tab.set_peer_id(2).unwrap();
    tab.set_record_timestamp(true);
    k::set_recipe(&tab, Some(&soup), &k::Draft { name: "Soup".into(), steps: "gone".into(), ..Default::default() }, 5).unwrap();
    k::delete_recipe(&tab, &cake, 6, false).unwrap();
    k::delete_meal(&tab, &dinner).unwrap();
    k::add_items(&tab, &["Not mine".into()], "", 7).unwrap();
    k::set_recipe(&tab, None, &k::Draft { name: "Spam".into(), ..Default::default() }, 7).unwrap();
    kt_tasks::rename_list(&tab, "x").unwrap();
    tab.commit();
    doc.import(&tab.export(loro::ExportMode::all_updates()).unwrap()).unwrap();
    k::add_items(&doc, &["Bread".into()], "", 8).unwrap();
    doc.commit();

    let n = undo_by(&doc, &doc.fork(), &HashSet::from([2]), since).unwrap();
    assert!(n >= 5, "edit, deletions, additions, name undone (got {n})");
    let (r, p, i) = names(&doc);
    assert_eq!(r, vec!["Cake|Bake", "Soup|Boil"]);
    assert_eq!(p, vec!["2026-11-30 dinner"]);
    assert_eq!(i, vec!["Milk", "Bread"]);
}
