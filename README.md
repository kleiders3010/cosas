# Raíces: a family tree you build together

A free, open-source app for Android and Windows for a family's tree. Grandma knows her side, a cousin knows theirs:
everyone adds the relatives they know from their own phone or computer, and the whole family sees the same tree. No
account, no subscription, no ads. Our small mailbox server only ever holds encrypted copies (for 14 days), and the app
works without it.

- **People:** given names, surnames at birth, woman / man / not said, birth and death dates and places, and notes
  (stories, work, where they lived). A date is a year, a month or a full day, and can be "about" (kept as `~1920`).
- **Relations from anyone's page:** add a parent, a partner, or a child with a partner; someone new or someone already
  in the tree. A child's surname starts as the parent's. "Wrong parents" and "Not a couple" take a link back out, with
  Undo. A loop (someone as their own ancestor) is refused.
- **A person's page:** parents, brothers and sisters, each partner with their children, marriage date and place,
  separated or not.
- **Ancestors:** parents, grandparents, great- and great-great-grandparents, each named by its line ("Mother's father",
  "Great-grandmother · father's side"), with Add where nobody is known yet. **Descendants:** every generation below.
- **Search** by name, place, year or notes (accents and capitals don't matter).
- **GEDCOM 5.5.1** import and export (UTF-8), the format other family tree programs read; and a Raíces JSON file.
- **Birthday reminders:** at a time you pick, on a living relative's birthday, with how old they turn (off until you
  turn it on; the lock screen shows only "Raíces reminder").
- **Shared:** invite with a link, QR code or 8 words. Two relatives adding people at the same time, offline, both keep
  theirs, even children added to the same couple at once. "Undo someone's changes" puts back what one person changed.
- **No servers you depend on:** devices reach each other directly ([iroh](https://iroh.computer)), over the same
  Wi-Fi, through public Nostr relays, the Mainline DHT, other users' apps that help carry changes, and a small
  mailbox. Every layer only ever sees encrypted data (CRDTs, [Loro](https://loro.dev)).
- Backups (optionally with a password), dark mode, English and Spanish.

Not in this first version: photos, sources and citations, a drawn chart, events other than birth, death and marriage.

## Download
- Android: [Google Play](https://play.google.com/store/apps/details?id=com.jurisgames.raices) or the APK on the
  [releases page](https://github.com/kleiders3010/jurisgames/releases)
- Windows: installer on the [releases page](https://github.com/kleiders3010/jurisgames/releases)

## Build
- Rust core (`crates/`): `cargo test --workspace` (the tree is `crates/kt-tasks/src/tree.rs`)
- Android: `scripts/build-android-libs.sh`, then `cd app && ./gradlew :android:assemblePlayRelease`
- Desktop: `scripts/package-desktop.sh`
- Sync design: [docs/DESIGN.md](docs/DESIGN.md)

Raíces shares its sync engine with [Tasks](https://github.com/kleiders3010/kleiders-tasks), Sobres, Cada, Hoy and Olla.

## Problems or ideas

In the app: Send feedback. If the app doesn't open at all, open an issue at https://github.com/kleiders3010/raices/issues or email hello@jurisgames.com.

## Privacy
[apps.jurisgames.com/privacy](https://apps.jurisgames.com/privacy/)

## License
Apache-2.0. Icons from Google's Material Icons (Apache-2.0).
