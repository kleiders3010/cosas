# Raices: recipes, the week's meals and the shopping list

A free, open-source app for Android and Windows for a family's cooking. Save the recipe from that website, the one
someone sent in a message and the one you know by heart; plan what you'll eat this week; and the shopping list fills
itself from the recipes you planned. Share the kitchen with the family and everyone sees, plans and ticks off the same
list on their own phone. No account, no subscription, no ads. Our small mailbox server only ever holds encrypted copies
(for 14 days), and the app works without it.

- **From a web page:** share a recipe page to Raices from the browser, or paste its address. The device opens the page
  itself and reads the recipe the site publishes for search engines (schema.org Recipe); nothing goes through us.
  You check and change everything before saving.
- **Paste a recipe:** text from a message or a note; the first line is the name, lines under "Ingredients" and
  "Steps" (English or Spanish headings) go to their places.
- **A recipe:** servings, minutes, ingredients (a line ending in ":" is a heading), steps, tags, notes and where it
  is from. Change the servings and every amount changes with it ("1 1/2 cups" for 4 is "3/4 cup" for 2).
- **Cook:** the screen stays on; tick off ingredients and steps as you go.
- **The week:** breakfast, lunch, dinner or anything else on any day, from a recipe (for how many) or just a few
  words ("leftovers"). Undo a removal.
- **Shopping list:** add a recipe's ingredients or the whole week's in one tap; amounts for the same thing from two recipes add up
  while it is still to buy. Tick things off; clear the ticked ones with Undo.
- **Search** by name or ingredient (accents and capitals don't matter), and by tag.
- **Reminder:** one note a day with what is planned for today, only on days with a meal (off until you turn it on;
  the lock screen shows only "Raices reminder").
- **Shared:** invite with a link, QR code or 8 words. Two people changing things at the same time, offline, both keep
  theirs. "Undo someone's changes" puts back what one person changed.
- **No servers you depend on:** devices reach each other directly ([iroh](https://iroh.computer)), over the same
  Wi-Fi, through public Nostr relays, the Mainline DHT, other users' apps that help carry changes, and a small
  mailbox. Every layer only ever sees encrypted data (CRDTs, [Loro](https://loro.dev)).
- Backups (optionally with a password), recipes export and import as a JSON file, dark mode, English and Spanish.

Not in this first version: photos, nutrition, prices, aisles in the shopping list, importing from other recipe apps.

## Download
- Android: [Google Play](https://play.google.com/store/apps/details?id=com.jurisgames.raices) or the APK on the
  [releases page](https://github.com/kleiders3010/jurisgames/releases)
- Windows: installer on the [releases page](https://github.com/kleiders3010/jurisgames/releases)

## Build
- Rust core (`crates/`): `cargo test --workspace` (the kitchen is `crates/kt-tasks/src/kitchen.rs`, recipe pages `recipe_page.rs`)
- Android: `scripts/build-android-libs.sh`, then `cd app && ./gradlew :android:assemblePlayRelease`
- Desktop: `scripts/package-desktop.sh`
- Research: SelfSustainment research/recipes-2026-11-29.md · sync design: [docs/DESIGN.md](docs/DESIGN.md)

Raices shares its sync engine with [Tasks](https://github.com/kleiders3010/kleiders-tasks), Sobres, Cada and Hoy.

## Problems or ideas

In the app: Send feedback. If the app doesn't open at all, open an issue at https://github.com/kleiders3010/raices/issues or email hello@jurisgames.com.

## Privacy
[apps.jurisgames.com/privacy](https://apps.jurisgames.com/privacy/)

## License
Apache-2.0. Icons from Google's Material Icons (Apache-2.0).
