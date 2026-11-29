//! Import worker for the tasks app (D3). Started by the host with `--kt-import-worker`.
fn main() {
    // the app's own readers run on the merged document too (T2-3)
    kt_engine::sandbox::worker_main_with(|d| {
        let _ = kt_tasks::tasks(d);
        let _ = kt_tasks::normalized(d);
        // and the kitchen's (second-pass Sobres audit S3-9 b)
        let v = kt_tasks::kitchen::recipes(d);
        let _ = kt_tasks::kitchen::search(&v, "a", "");
        let _ = kt_tasks::kitchen::plan(d, "1900-01-01", "2199-12-31");
        let _ = kt_tasks::kitchen::items(d);
    });
}
