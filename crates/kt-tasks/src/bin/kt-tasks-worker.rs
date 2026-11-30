//! Import worker for the tasks app (D3). Started by the host with `--kt-import-worker`.
fn main() {
    // the app's own readers run on the merged document too (T2-3)
    kt_engine::sandbox::worker_main_with(|d| {
        let _ = kt_tasks::tasks(d);
        let _ = kt_tasks::normalized(d);
        // and the inventory's (second-pass Sobres audit S3-9 b): every view walks the merged home once
        use kt_tasks::things as t;
        let (v, ps) = (t::things(d), t::places(d));
        let _ = t::search(&v, &ps, "a", "");
        for p in &ps {
            let _ = t::place_path(&ps, &p.id);
        }
        let _ = t::totals(&v, &ps, "USD");
        let _ = t::export_csv(d, &[], "USD", false);
    });
}
