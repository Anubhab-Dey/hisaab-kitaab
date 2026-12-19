# 0006: App shell and design system, choices the plan left open

Phase 1, thread 4. Adds the app's frame (theme, bottom bar, Add button, navigation), the shared
pieces later screens are built from, the settings store and the start-up and daily upkeep the
data threads left for the shell.

## Changed behaviour

- **The app opens its data through `AppData.open`** (an `Application` class, `HisaabApp`, holds
  one `AppContainer` per process). Before this, the app never touched the database. A start that
  fails shows a calm message instead of crashing; nothing is changed.
- **The launcher icon and window colour** moved to the approved dark look (no white flash on
  start). The icon gained a monochrome layer for themed icons.
- **`AppDatabase` gained `settingsDao()`.** A DAO only: the schema (v1, `1.json`) is unchanged.
- No earlier test changed. `MainActivityTest` still passes as written: the start screen and Home
  both show "Hisaab Kitaab".

## Choices

1. **Theme default is dark,** as Anubhab asked (18 Dec 2026), with light and "follow the phone"
   as settings. Light mode was not mocked; it keeps the same roles with darker inks, and every
   text colour was picked to pass 4.5:1 on its background. Material's error colour is the amber,
   so even a library control never shows red.
2. **Manrope is bundled** (four static weights, OFL licence in `assets/licenses/`). Downloadable
   fonts need Google Play services and a network, which this offline app does not use.
3. **Icons are drawn in code** (`ui/icons/HkIcons`) from the same 24 px, 1.8 px-stroke paths as the
   sample screens, rather than adding the Material icons library. A bucket's stored `icon` key maps
   through `BucketIcons`; an unknown key shows a tag instead of failing.
4. **Tile colours:** a bucket's `colour` may be one of eight fixed hue words (`peach`, `sky`, ...)
   with hand-tuned dark and light pairs, or any `#RRGGBB`, from which a calm pair is derived. With
   no colour, the bucket id picks a steady hue. The hue words are stored data and are pinned by a test.
5. **Own navigation instead of a library.** Navigation 3 needs the serialization compiler plugin
   for saveable keys; the app needs four tabs, a back stack per tab and a few sub-screens. `NavState`
   is a small immutable class (JVM-tested) saved as text, so the place in the app survives the
   process being killed. Back pops within a tab, then goes to Home, then leaves.
6. **Plans tab hidden** until phase 3 (scope decision of 18 Dec 2026). More, unlike the mockup,
   has no Add button: it is for settings.
7. **Settings live in the `setting` table** as fixed lower-case words (`theme=dark`,
   `number_style=indian`, `week_start=monday`, `month_start_day=1`, `year_start_month=april`), so
   backups carry them. A bad or unknown value reads as the default for that one setting; unknown
   keys are left untouched. `SettingsStore` reads through `AppData.database`, so after a restore the
   restored theme and number style apply at once. Settings are not money, so they do not go through
   the ledger writer; `SettingsStore` is their one writer. The screens for number style and calendar
   are thread 8; the store and its tests are here.
8. **Daily upkeep runs when the app comes to the front, at most once a day,** not as a background
   job: it empties bin entries older than 30 days and deletes receipt files unused for a day. The
   app asks for no permissions and nothing here is urgent, so WorkManager would add a dependency
   for no gain. The time of the last run is kept in the phone's own preferences, not the database,
   because it is not user data and should not travel in backups. A clock moved backwards makes it
   due rather than stopping it.
9. **`confirmStarted` runs after the first frame of the real app,** once per process, as thread 3
   asked.
10. **Accessibility baseline:** all text in sp; rows, keys and buttons at least 48 dp and growing with
    text size; icon-only buttons have labels; section titles are headings; amounts have a spoken
    form ("1200 rupees 50 paise") because TalkBack reads Indian grouping digit by digit on many
    phones; colour never carries meaning alone (owed amounts also say "owes you" / "you owe"). A
    device test runs the shell at double text size.
11. **The Add sheet is a frame only:** kind, amount with the working calculator keypad, and date.
    Save stays off until thread 5. A debug-only "Design preview" screen under More shows every
    shared piece with sample values, never the user's data.
