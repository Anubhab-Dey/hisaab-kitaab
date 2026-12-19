# 0012: App lock and private accounts

Phase 1, thread 9. Builds the PIN (salted hash) and fingerprint lock with a lock delay, the
lock screen, More › App lock, private accounts that hide from Home, lists, search and totals
until shown, and a device test that the installed app asks for no network permission.
**Schema 1 → 2**, with a hand-written, tested migration. Six earlier tests changed, listed
below with their reasons.

## Decided by Anubhab

- **Private accounts need their own "Show" step** (19 Dec 2026, decision card in the thread
  9 thread). Unlocking the app does not show them; showing them asks for the PIN or fingerprint
  again. Otherwise, with the app lock on, they would be showing whenever the app is open, and
  the phone could not be handed over open without them.

## Choices the plan left open

1. **One switch in the database decides what "hidden" means everywhere.** Thread 1 put the
   hiding in the live views (`live_txn`, `live_line`, `live_bucket`) so no screen could forget
   it, but left no way to show private accounts. The views now also read a one-row table,
   `private_shown`: empty means hidden (the default), a row means shown. Showing or hiding is
   one write, Room's change tracking then refreshes every open list and total, and no screen or
   query needed a second "unlocked" variant. The alternative, an `unlocked` flag passed to every
   query, touches about 20 queries and every data class, and any one forgotten would leak.
   `live_txn_all`, `live_line_all` and `SearchQuery.unlocked` still mean "always include
   private" (reconcile uses them), unchanged.
2. **"Shown" never outlives the session.** `SchemaExtras` empties `private_shown` each time the
   database opens: after a restart, a crash, a restore or delete everything, private accounts
   are hidden. A backup made while they show carries the row, and the restore's open empties it.
3. **Schema version 2 with a migration, not an edit to version 1.** Before v1.0 the plan allowed
   changing v1 in place, but Anubhab already uses the app, and sample backup #1 (schema 1) must
   keep restoring. `Migrations.FROM_1_TO_2` adds the table and recreates the two changed views
   (and `live_line`, which reads `live_txn`). `MigrationTest` checks it with Room's helper
   against `1.json` and `2.json`, including the exact view text, and that old rows come through
   and private accounts stay hidden. Restoring sample backup #1 now runs this migration too.
4. **What the lock keeps where.** In the `setting` table (so a backup brings it back, as the
   data model said): `lock_pin` (PBKDF2-HMAC-SHA256, 200,000 rounds, 16-byte random salt, stored
   as `pbkdf2-sha256:rounds:salt:hash`, so rounds can rise later), `lock_on_open` (`on`/`off`),
   `lock_delay` (`immediately`, `30s`, `1m`, `5m`, `15m`; default 1 minute). On the phone only
   (shared preferences, `allowBackup` is off): fingerprint on/off, because Android cannot move
   fingerprint keys to another phone, and the wrong-PIN count and wait.
5. **A PIN is 4 to 8 digits.** A first PIN turns "Lock when the app opens" on; it can be turned
   off and the PIN kept just for private accounts.
6. **Wrong PINs: four free tries, then 30 s, doubling to 15 min.** A right PIN clears it. Never
   wipes data, never a permanent lockout (calm by design). The wait uses the wall clock so a
   restart does not reset it; a clock moved back cannot stretch it past 15 minutes.
7. **When it locks again.** Time away is measured with the phone's uptime clock, which the user
   cannot change. After the chosen delay away, the app locks (if its lock is on) and private
   accounts hide (even with the app lock off). "Right away" locks as the app leaves, so the
   screen never shows on return. Coming back from a picker or the camera the app itself opened
   (backup file, restore file, receipt) does not lock within 10 minutes: every such launch goes
   through `MainActivity.startActivityForResult`, which tells the lock. Turning the phone is not
   leaving (`isChangingConfigurations`).
8. **The locked app composes nothing of itself.** Sheets and dialogs are separate windows and
   would draw over a cover, so while locked only the lock screen is composed. The shell's saved
   state waits in a `SaveableStateHolder`, so unlocking returns to the same tab, screen and even
   an open add sheet. With the lock on, Android 13+ is told not to keep a picture of the app in
   the app switcher.
9. **No PIN, no private.** `Ledger.saveAccount` refuses to make an account private while no PIN
   is set (nothing could ever show it again), and turning the PIN off is refused while any
   account is private. Making an account private while private accounts are hidden asks for the
   PIN first and shows them, so it does not vanish on save and is never a way round the PIN.
   `Ledger.createAccount(isPrivate = true)` (tests and seed data only) is unchanged.
10. **Forgot the PIN:** there is no recovery (no account, nothing leaves the phone). The lock
    screen says so plainly: use the fingerprint, or clear the app's storage in Android settings,
    which deletes its data; a backup brings the data back with the PIN it was made with.
11. **A restore, its undo, or delete everything** forget the fingerprint and wrong-try count
    (they belonged to the old data) and leave the app unlocked (the person doing it is inside).
12. **Fingerprint uses BiometricPrompt with strong biometrics only** (`androidx.biometric`
    1.4.0). `MainActivity` is now a `FragmentActivity`, which the prompt needs. The prompt's
    second button is "Use PIN". Fingerprint can only be turned on after the phone confirmed one.
13. **Where Show and Hide live:** an eye button on Home and Accounts (only once a PIN is set),
    More › App lock, and a thin "Private accounts are showing · Hide" bar on every screen while
    they show, so it is never forgotten.

## Changed behaviour

- More › App lock is a real screen. `Route.Later`, `LaterFeature` and `LaterScreen` are gone:
  App lock was the last "later" screen. A saved back stack with a `later:` key drops it, as
  unknown keys always were.
- Accounts show "private" in their second line; the account page's "gone" note also names
  "private and hidden" as a reason.
- `AccountSave` gains `isPrivate` (null = leave as it is, the old behaviour); `AccountForm`
  sends it only when it changed.
- `TxnListDao.touchesPrivate` became `hiddenAsPrivate` (also false while private accounts show).

## Changed tests

- `NavStateTest.survivesSavingAsText` pushed `Later(APP_LOCK)`; it pushes `Route.AppLock`. What
  it checks (a stack saves and reads back) is unchanged.
- `NavStateTest.everyRouteKeyReadsBack` listed every `LaterFeature`; it lists `Route.AppLock`.
- `NavStateTest.aSavedLaterScreenThatNowExistsIsDropped` expected `later:app_lock` to stay; it
  is now dropped like the others, which is what the test was written to check.
- `AppShellTest.laterScreensSayWhatIsComing` became `appLockOpensFromMoreAndBackReturns`: no
  screen is "still to come", so it opens App lock without data (it says so) and checks Back.
- `BackupRestoreTest.manifestComesFirstAndDescribesTheData` expected `schemaVersion` 1, and
  `backupsFromANewerAppAreRefused` used 2 as "newer". Both meant "the version this app writes"
  and "one above it", so they now say `AppDatabase.SCHEMA_VERSION` and `SCHEMA_VERSION + 1`, and
  the next schema step will not break them again.
