# 0005: Backup, restore and receipts, choices the design left open

Date: 2026-12-19 · Phase 1, thread 3 (backup, restore and receipts)

Thread 3 adds receipts storage, the .hkbackup file, restore and "delete everything". The schema
is unchanged (still version 1, no table or column added; a new DAO does not change the schema).
No earlier test changed. Thread 1 and 2 behaviour changed in one place, listed first.

## Changed behaviour

1. **The health check can now look at receipt files.** `HealthCheck(db)` behaves exactly as
   before. `HealthCheck(db, receiptsDir)` also checks that every receipt row has its file at the
   recorded size, that every file in the folder has a row, and (always) that every stored hash
   is well formed. The design lists "every attachment row has its file, and every file has a
   row" among the health rules; making the folder an optional argument keeps every earlier
   caller and test unchanged.

## Choices

2. **One owner for the data files: `AppData`.** It opens the database, and is the only code
   that backs up, restores, swaps or deletes files. Backup, restore, receipt changes and delete
   everything share one lock, so a backup never sees a half-added receipt. Restore and delete
   everything replace the open database with a new instance, published as a `StateFlow`, so
   screens (thread 4 on) must read the database from it rather than keep their own reference.
3. **Layout of the .hkbackup zip:** `manifest.json` first, then `database.db`, then
   `receipts/<sha256>`. The manifest holds format version, schema version, app version, created
   time, `"encryption": "none"`, counts (transactions not in the bin, accounts, people,
   receipts), every account's balance by bucket id plus their total, and each file's SHA-256
   and size. It holds no names, notes or amounts per transaction, because it is readable
   without unlocking anything. Unknown keys are ignored, so a later phase can add one.
4. **"Newer app" means newer *format*, *schema* or an unknown *encryption*,** not a higher app
   version number. The design says to refuse a file made by a newer app; what actually makes a
   file unreadable is its format and database version, so those are what is checked (the
   database's own `user_version` too, not just the manifest's claim). A backup from a newer
   build with the same schema restores fine, which avoids a pointless refusal after a bug-fix
   release. The message still names the app version that made it.
5. **Backup refuses data that could not be restored.** Before writing, it runs the health check
   (with receipt files) and re-hashes every receipt. A backup that restore would refuse is worse
   than a clear message now, because the user would only find out when they need it. Nothing is
   written in that case.
6. **Restore checks, in order, on a private copy:** zip and manifest readable; not newer; every
   listed file present, no extra file, each the recorded size and hash; database not newer than
   the app; upgrade by opening with Room (the same migrations an app update runs, never the
   destructive fallback); health check with receipt files; counts and every account balance
   equal to the manifest. Only then a clean copy (VACUUM INTO) is swapped in.
7. **The swap is recoverable, not a single rename.** The database and the receipts folder are
   two things, so the swap writes a marker file, moves the live files into `before-restore/`
   (database companions first, main file last, then receipts), moves the new ones in, and
   deletes the marker as the commit point. An I/O error rolls back at once; a killed app is
   rolled back at the next start, before the database opens. JVM tests stop the swap at every
   move, both ways, and check the old data comes back whole.
8. **The before-restore copy can be undone, and goes at the next successful start.** The app
   shell calls `confirmStarted()` after its first screen; until then `undoRestore()` swaps the
   old data back (and the restored data becomes the kept copy).
9. **Receipts:** only photos (`image/*`) and PDFs, never empty. The same bytes are stored once;
   adding them again returns the existing row with its first name. A receipt is stored before
   it is attached, and an unused one is kept for a day (so a photo picked in the add sheet
   survives until the transaction is saved). `Receipts.cleanUp()` then removes it, any file
   with no row, and stale half-copied files; the app shell runs it daily after `emptyBin()`.
   A binned transaction still uses its receipts, so restoring it from the bin brings them back.
   Attaching or detaching is not part of edit history or undo in phase 1; thread 5 decides that
   when the add sheet attaches receipts (the snapshot format is versioned, so it can).
10. **Delete everything** removes the database, receipts, the before-restore copy and any
    staging files, then opens a fresh database (with its bookkeeping buckets). No safety copy is
    kept: the user asked for everything to go. The screen (thread 8) asks first and offers a
    backup.
11. **Sample backup #1.** The Build workflow runs `SampleBackupGenerator` on the Android 15
    emulator and uploads `sample-1.hkbackup` with `sample-1.expected.json` (figures read from the
    live data before backing up, not from a restore). The pair is committed under
    `src/androidTest/assets/backups/`, and `SampleBackupTest` restores every committed sample and
    compares. Until the v1.0 release the schema may still change; if it does, sample 1 is
    regenerated with a note. From v1.0 on, samples are frozen and each release adds one.
