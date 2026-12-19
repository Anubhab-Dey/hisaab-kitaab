# 0004: Money operations, choices the design left open

Date: 2026-12-19 · Phase 1, thread 2 (money operations)

Thread 2 adds operations on top of the thread 1 ledger. The schema is unchanged (still version 1,
no table or column added). No earlier test changed. Thread 1 behaviour changed in one place, listed
first with its reason. The rest are choices the approved design did not spell out.

## Changed behaviour

1. **Every create and update now writes an edit-history row** (`txn_revision`). The design asks
   for "edits keep a revision". `Ledger.create` and `Ledger.update` keep their signatures and
   checks; each now also stores a snapshot. Bin, restore and undo write one too.

## Choices

2. **A revision stores the state *after* the change**, as versioned JSON (`"v": 1`). The edit
   history screen reads the list as it is; undo returns to the state before the latest change.
   Undoing again steps further back. Undoing the creation moves the transaction to the bin
   (never a hard delete). Revision actions are fixed codes: created, edited, binned, restored,
   undone; an undone revision names the one it reversed in `"undoes"`.
3. **Undo refuses when something else changed the transaction.** A merge or split moves lines
   without writing revisions, so the last saved state no longer matches. Undo compares the
   current state with the latest revision first, and refuses with a plain message if they differ.
   Undoing the merge makes the transaction undoable again. Line ids are ignored in that
   comparison, because an undo may recreate a removed line under a new id.
4. **Undo may bring back an archived category, person or tag** that the old state used. The old
   state was valid; archiving later only hides things from pickers.
5. **The bin keeps a transaction for 30 days from when it was binned.** `Ledger.emptyBin()`
   deletes what is older and is safe to run any number of times. Scheduling it daily is part of
   the app shell (thread 4 or 8); the logic and its test are here.
6. **Refunds are checked against their purchase.** A refund linked with `refund_of` may only
   use spending categories the purchase used, and all live refunds of a purchase can never give
   back more to a category than was spent there. Checked after every create, edit, restore and
   undo of either side. Only a `spend` can be refunded, and a refund links to one purchase.
   An unlinked `refund` (thread 1 behaviour) is still allowed.
7. **One opening balance per account or person.** `setOpeningBalance` edits the same opening
   transaction; zero moves it to the bin.
8. **Reconcile compares the balance at the end of the chosen day**, including private accounts,
   and only adds an adjustment when the difference is not zero. Every check is logged.
9. **Archiving a category archives its sub-categories at the same moment.** Bringing it back
   brings back the ones archived with it (same timestamp) and any archived parents, but not a
   sub-category archived separately before.
10. **Delete is only for things never used** (no lines, templates, children, "with" marks,
    reconciliations or merge-log entries). Anything with history is archived.
11. **Merge moves every row, including binned transactions' lines and templates**, then archives
    the merged-away bucket or tag. Splits move chosen lines (category) or chosen transactions
    (tag). Both are logged in `merge_log` with the row ids moved, and with
    `"action": "merge" | "split"` inside the JSON (the table has no action column; adding one
    was not worth a schema change). Undo moves back only rows still where the merge put them,
    then deletes the log row. Accounts are not merged (the stored kinds are category, tag, person).
12. **Templates always store amounts**, and using one with a different total scales every line in
    proportion (leftover paise by largest remainder). `template_line.amount` stays nullable as
    designed, but nothing writes null in phase 1; reading one asks the caller for amounts.
13. **Search** matches every word (AND) against title, note, line note, bucket names on lines,
    tags on the transaction or its lines, and "with" people. A word that reads as an amount also
    matches a transaction of that size or a line of that size. User text is always a bound
    argument, and `%` and `_` are literal.
14. **Calculator** works in exact decimals and rounds to the paisa once, at the end, half up.
    Percent works like a phone calculator (`2000-10%` is 1,800).
15. **Compact amounts** use K, L, Cr (Indian) or K, M, B (international), with at most two
    decimals, rounded half up into the next unit (99,999 is "1 L").
16. **Months starting on day 29 to 31** start on the last day of shorter months. The financial
    year starts on the 1st of its month regardless of the month start day.
