# 0011: Home, settings and your data, choices the plan left open

Phase 1, thread 8. Builds Home's cards (this month, accounts, people) with Customise Home
(switch each on or off, move it up or down), More › Your calendar and number style, More ›
Back up to a file, Restore from a file (with preview and undo) and Delete everything. Schema
unchanged (v1, `1.json` untouched): `home_card` and `setting` were already in the phase 1
schema. Three earlier tests changed, listed below with their reasons.

## Changed behaviour

- **Back up, Restore and the calendar settings are real.** `LaterFeature.BACKUP`, `RESTORE` and
  `CALENDAR` are gone; only `APP_LOCK` is left for thread 9. A saved back stack that still holds
  one of the old `later:` keys drops it on reading, as unknown keys always were (new test
  `aSavedLaterScreenThatNowExistsIsDropped`).
- **Home is no longer a placeholder.** With nothing recorded it still shows the same "Nothing
  recorded yet" card, now with two ways to start (add accounts, restore a backup). The shell's
  own tests, which run without data, see the same card as before.
- **More › Your data gains "Delete everything"**, under the Bin row.
- **`BackupStats` names its count queries** so `AppData.currentCounts()` (for the restore
  preview's "On this phone" column) counts exactly as a manifest does. The queries are unchanged.
- **`AppDatabase` gains `homeDao()`.** A DAO adds no table or column, so the schema file is
  unchanged.

## Changed tests

- `AppShellTest.laterScreensSayWhatIsComing` opened "Back up to a file" as its example of a
  screen still to come; that screen now exists, so it opens "App lock" (thread 9). What it
  checks is unchanged.
- `NavStateTest.survivesSavingAsText` pushed `Later(BACKUP)`; that value no longer exists, so it
  pushes `Later(APP_LOCK)`. What it checks (a stack with a later screen saves and reads back) is
  unchanged.

- `ManageScreensTest.keys` now waits for a key to exist before pressing it. On API 29 (CI run
  50510877073) `addAnAccountWithWhatItHeld` looked for key "5" before the keypad sheet had
  opened: the report says no node had that description, so the sheet was not there yet (not a
  tap in the wrong place). The test passed on main twice before; the wait only covers the gap
  between putting the keyboard away and the sheet appearing. What it checks is unchanged.

## Test lessons from this thread

- New sheet-picker steps in `HomeAndDataScreensTest` choose an option by its click action, not
  a tap. Evidence: the "Tuesday" row was found, the tap was sent, and nothing was picked, while
  the sheet was still sliding in. These tests check that a choice is saved; the sheet's own
  movement is Material's to test. No waits for "stillness" were added.

## Choices

- **"Spent this month" is spending categories net of refunds**, the same rule as the day totals
  on Transactions (decision 0008): a friend's share is a person line, so it is not your
  spending, and a refund lowers its category. Income is income categories. Private accounts and
  the bin are left out by the live views, as everywhere. The month follows the user's month
  start day. Tapping the card opens Categories, which shows the same month per category.
- **The ribbon groups by top-level category**, biggest first, four named bands, the rest as
  "Other". A category whose refunds outweigh its spending this month lowers the total but gets
  no band (a band cannot be below zero). The ribbon uses each category's own tile colour.
- **Home's accounts and people come from the same reads as their own screens**
  (`ManageData.accounts()` / `people()`), so Home and those screens can never disagree.
  People shows only those with something open (at most five, the rest one tap away); when all
  is settled it says so in one quiet line.
- **Customise Home uses up and down buttons, not drag.** They work the same with TalkBack and
  switch access, and with three cards drag adds nothing. Each change saves at once; there is no
  Done step to forget. The mockup's "More you can add" cards (mini calendar, goals, saved views)
  arrive with phase 3, as decided on 18 Dec 2026.
- **The Home layout keeps rows it does not know.** A later phase's card (say `fixed_costs`) in a
  layout keeps its slot and its config when the user moves or hides other cards, and a known
  card with no row appears at the end, switched on. The stored words `this_month`, `accounts`,
  `people` are fixed (tested), matching the sample backup.
- **The layout has its own small writer** (`HomeLayoutStore`), like settings, because it is not
  money. It replaces all rows in one write.
- **Files go through the phone's own save and open dialogs** (Storage Access Framework). No
  storage permission, and the user can pick the phone, an SD card or Google Drive. A backup that
  fails half-way deletes the file it started, where the place allows it. The open dialog shows
  every type, because a `.hkbackup` file has no type of its own.
- **Restore is preview first.** The preview sets the backup's counts beside the phone's, and
  says so plainly when the backup has fewer transactions than the phone. After restoring, Undo
  stays on screen until the app next starts (thread 3 keeps the copy until then). A restore or
  undo resets every other tab to its root, since a screen there may show something now gone.
- **The backup screen says the file has no password yet.** Honest about phase 1; password
  backups are phase 4.
- **Delete everything asks once more in a dialog**, offers "Back up first" above the button, and
  says that saved backup files are not touched. Afterwards the app is on Home with a short note.
