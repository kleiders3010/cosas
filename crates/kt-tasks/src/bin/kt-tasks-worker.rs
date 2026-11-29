//! Import worker for the tasks app (D3). Started by the host with `--kt-import-worker`.
fn main() {
    // the app's own readers run on the merged document too (T2-3)
    kt_engine::sandbox::worker_main_with(|d| {
        let _ = kt_tasks::tasks(d);
        let _ = kt_tasks::normalized(d);
        // and the tree's (second-pass Sobres audit S3-9 b): every view walks the merged tree once
        let v = kt_tasks::tree::people(d);
        let _ = kt_tasks::tree::search(&v, "a");
        let t = kt_tasks::tree::Tree::read(d);
        if let Some(p) = v.first() {
            let _ = t.pedigree(&p.id, kt_tasks::tree::MAX_GENERATIONS);
            let _ = t.descendants(&p.id, kt_tasks::tree::MAX_GENERATIONS);
        }
        let _ = kt_tasks::tree::export_gedcom(d, "Raices", true, 2026);
    });
}
