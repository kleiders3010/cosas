# Cosas: a home inventory everyone at home shares

A free, open-source app for Android and Windows for what a household owns and where it is. Where is the drill? Who
borrowed the ladder? When does the fridge's warranty end? Everyone who lives there adds and finds things from their own
phone or computer, and everyone sees the same home. No account, no subscription, no ads, no limit on things. Our small
mailbox server only ever holds encrypted copies (for 14 days), and the app works without it.

- **Places inside places:** rooms, shelves and boxes (House › Garage › Shelf 2 › Box 3), opened like folders. Deleting
  a place loses nothing: what was in it moves to the place around it, with Undo. A place can't go inside itself.
- **Things:** a photo, how many, value and currency, bought date, warranty until, serial or model number, tags and
  notes. Saving a name that is already in the home asks first.
- **Find** by name, tag, serial number, notes, who borrowed it or place, everywhere or inside one place (accents and
  capitals don't matter). Chips for what is lent out and warranties ending in the next 30 days.
- **Lend** a thing (to whom, since when) and mark it back home, with Undo.
- **Warranty reminders:** at a time you pick, a month before, a week before and on the day (off until you turn them on;
  the lock screen shows only "Cosas reminder").
- **Print** a list with values and totals per currency (never notes or who borrowed what), and box labels with a QR
  code: scanning one in the app (⋮ › Scan a box label) opens that box. The label's link carries the box id after a
  `#`, so it never reaches a server.
- **Files:** CSV for a spreadsheet or the insurer (cells that would run as formulas are disarmed), and a Cosas JSON
  file to export and import (shown before it is added, with Undo; importing it again adds nothing).
- **Shared:** invite with a link, QR code or 8 words. Two people changing different fields of the same thing at once,
  offline, both keep theirs. "Undo someone's changes" puts back what one person changed.
- **No servers you depend on:** devices reach each other directly ([iroh](https://iroh.computer)), over the same
  Wi-Fi, through public Nostr relays, the Mainline DHT, other users' apps that help carry changes, and a small
  mailbox. Every layer only ever sees encrypted data (CRDTs, [Loro](https://loro.dev)).
- Backups (optionally with a password), recently deleted, dark mode, English and Spanish.

## Download
- Android: [Google Play](https://play.google.com/store/apps/details?id=com.jurisgames.cosas) or the APK on the
  [releases page](https://github.com/kleiders3010/jurisgames/releases)
- Windows: installer on the [releases page](https://github.com/kleiders3010/jurisgames/releases)

## Build
- Rust core (`crates/`): `cargo test --workspace` (the inventory is `crates/kt-tasks/src/things.rs`)
- Android: `scripts/build-android-libs.sh`, then `cd app && ./gradlew :android:assemblePlayRelease`
- Desktop: `scripts/package-desktop.sh`
- Sync design: [docs/DESIGN.md](docs/DESIGN.md)

Cosas shares its sync engine with [Tasks](https://github.com/kleiders3010/kleiders-tasks), Sobres, Cada, Hoy, Olla and Raíces.

## Problems or ideas

In the app: Send feedback. If the app doesn't open at all, open an issue at https://github.com/kleiders3010/cosas/issues or email hello@jurisgames.com.

## Privacy
[apps.jurisgames.com/privacy](https://apps.jurisgames.com/privacy/)

## License
Apache-2.0. Icons from Google's Material Icons (Apache-2.0).
