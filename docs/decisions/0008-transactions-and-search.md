# 0008: Transactions list and search, choices the plan left open

Phase 1, thread 6. Builds the Transactions tab (grouped by day, filters), search everywhere, the
transaction detail screen with its edit history, bulk edit, and the bin screen. Schema unchanged
(v1, `1.json` untouched). Four earlier tests changed, each listed below with its reason.

## Changed behaviour

- **A row opens the transaction's detail, not the edit sheet.** Thread 5 put rows straight into
  the sheet "only so that edit can be reached" (0007). The detail screen is now the place for
  edit, copy, refund, undo and the bin, so a row opens it and **Edit** there opens the sheet.
  `AddSheetTest.editingFromTheListKeepsLineIds` gained one tap (Edit) and passes the list's data
  to the shell; what it checks (an edit keeps line ids) is unchanged.
- **Search is real.** The search icons on Home and Transactions open search instead of the
  "upcoming" note. `LaterFeature.SEARCH` is gone. `AppShellTest.laterScreensSayWhatIsComing`
  now opens Accounts (still to come) instead of Search; a new test covers search opening.
  `NavStateTest` used the search placeholder as its example route; it now uses `Route.Search`
  and `Route.TxnDetail`, and checks the new routes read back from their keys.
- **More has a Bin row** under "Your data". It moves Appearance down, below the bottom bar on
  the Android 15 test phone, so `AppShellTest.appearanceSavesTheChoiceAndBackLeavesTheScreen`
  now scrolls to Appearance before tapping it, as the large-text test already did. Tapping a
  row hidden under the bar was luck before; the row belongs with the user's data.
- **`SearchQuery` gained `alsoBucketSets`** (default empty, so every earlier search is the same).
  A filter of "from HDFC" and "on Food" must match both; one `bucketIds` set could only match
  either. Each set is widened to sub-categories like `bucketIds`.
- **`Ledger.deleteForever(ids)`**, all or nothing, next to the single-id one, as for bin and
  restore.
- **`AppShell` takes `txnData`.** The shell no longer reads `EntryData.recentFlow()` (kept, as
  its own tests use it). Messages with Undo now go through one `Messenger`, so a newer message
  replaces the one showing.
- **`EntryRequest.CopyOf`** opens the sheet as a copy, dated today (the detail's Copy button).
- **`SubScreenTopBar`** gained optional `actions`; **`AppDatabase`** gained `txnListDao()`
  (read-only, DAO only).

## Choices

1. **One search path.** The list, filters and search all run through the ledger's search
   (`LedgerQueries.search`), which reads the live views, so the bin and private accounts can
   never leak into a list. A second read-only query then fills in the rows for the chosen ids.
2. **The day's total is what you spent:** spending-category lines added up, so refunds come off
   and a friend's share is not counted (it was not your spending). Days with nothing spent show
   no total. TalkBack hears "spent …".
3. **Filters:** when (all time, this month, last month, this year, or picked dates; month and year
   follow the user's calendar), kind, accounts, categories, people, tags and an amount range.
   Inside one group any value matches; the groups must all match. Amounts typed the wrong way
   round are read as meant. Changes apply as they are tapped. Saved views (the "Food" and
   "With Kaushik" chips in the sample screen) are not in phase 1; the filters are what they will
   save.
4. **"Search everywhere"** searches transactions by every word (title, note, categories,
   accounts, people, tags, amounts, as in 0004) and offers accounts, categories, people and tags
   whose names match as one-tap filters ("Show everything for").
5. **Choosing several:** long press a row, then tap others. At once you can change the date,
   change one category to another, add or remove a tag, mark or unmark "with" a person, or move
   to the bin. Every bulk change offers Undo (`undoLast` on the ids that changed); the bin offers
   Undo by bringing them back. Removing a person only takes off "with"; money owed is an edit.
6. **The detail screen** shows where the money came from and went (each line, its note and tags),
   tags, "with", note, receipts by name, the purchase a refund belongs to and a purchase's
   refunds, and the edit history in plain sentences, newest first ("Amount: ₹500 → ₹650").
   Undo last change is offered when the ledger says it can. Opening balances and adjustments
   are not edited here (0007, choice 8).
7. **Delete for good** is only offered in the bin, after a confirm, and cannot be undone. Live
   transactions go to the bin first.
8. **A transaction touching a private account has no detail** until app lock arrives (thread 9),
   matching the lists.
9. **More rows load as you scroll**, 200 at a time. The 10,000-transaction speed check is
   thread 10.
