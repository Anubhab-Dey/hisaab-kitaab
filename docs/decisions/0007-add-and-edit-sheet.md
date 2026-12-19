# 0007: Add and edit sheet, choices the plan left open

Phase 1, thread 5. Turns the Add sheet frame from thread 4 into the working add and edit sheet:
three-tap add, calculator in every amount, splits across categories, people and accounts, tags
per transaction or line, "with" people, refunds linked to purchases, receipts, copy, templates
and edit. Schema unchanged (v1, `1.json` untouched). No earlier test changed.

## Changed behaviour

- **The Add sheet saves.** Thread 4 left Save off. `AddSheet(onDismiss)` still works as before
  (the shell's own test opens it without data); it gained optional parameters for the request,
  the data and what happens after saving.
- **The Transactions tab lists transactions** once there are any, newest day first, each opening
  the edit sheet. Its empty state is unchanged. Grouping totals, search, filters, the detail
  screen and bulk edit are still thread 6; the list is here only so that edit can be reached.
- **After a save, a snackbar offers Undo** (`Ledger.undoLast`: a new entry goes to the bin, an
  edit goes back). Thread 6 adds the bin screen to bring binned ones back.
- **The manifest gained a FileProvider** (not exported) so the phone's camera app can write a
  receipt photo into the app's cache. The app still asks for no permissions.
- **`AppDatabase` gained `entryDao()`**, read-only queries for pickers and lists. DAO only.

## Choices

1. **One form model, pure and JVM-tested** (`entry/EntryForm`). Money leaves the "from" parts
   and goes into the "to" parts. Spent, Received and Transfer are the three modes; refund is an
   option of Received and "paying back" an option of Transfer, as the sample screen shows three
   segments. What each side may hold follows decision 0003 (a friend's share is a person line
   on the spend; someone who paid for you is a person on the paying side).
2. **A part without an amount takes a share of what is left,** split equally. One blank part takes
   the rest; clearing every amount splits equally; "Split equally" just clears them. No split rule
   is stored: remembered split methods (`split_rule`) are phase 2. When a saved transaction is
   opened, the first part of each side is left blank, so changing the total moves that part
   (usually "my share") and keeps the others.
3. **Three taps:** a new entry starts on the account used most recently for that kind (by when it
   was entered, skipping archived and private), and offers the six most recently used categories
   as one-tap chips. Nothing is stored for this; it is read from the ledger.
4. **Accounts, categories, people and tags can be added from the pickers.** Typing a name that
   does not exist offers "Add “X” as a new …". A new account asks only its type (bank, cash,
   card, wallet); the account screen with every field is thread 7. Category icons and colours
   are thread 7 too.
5. **Refund link, receipts and content save together** in one write (`Ledger.saveEntry`). A refund
   may link to one purchase and nothing else may; moving a refund to another purchase drops the
   old link before the new amounts are checked, so the check never compares with the wrong
   purchase.
6. **Receipts and the refund link are not part of edit history** (thread 3 left this open). A
   revision is a snapshot of the money (lines, tags, people); undoing an edit puts the money
   back and leaves receipts and the link as they are. Putting them in the snapshot would change
   the stored revision format (`"v": 1`) for little gain, and a receipt is evidence, not money.
   A binned transaction keeps its receipts, as thread 3 already does.
7. **Copy** makes a new transaction with the same lines, tags and people, dated today (or the
   date already in the sheet), with no receipts and no refund link (a second link could break the
   refund limit of the purchase). Templates store amounts (decision 0004); using one fills the
   sheet, and Save records it, so a template is two taps.
8. **Opening balances and adjustments are not edited in this sheet.** They belong to the account
   (thread 7). The list still shows them.
9. **Messages name things.** The ledger's refusals name ids; the sheet words them with names
   ("That gives back more for Shopping than the purchase spent there"), in amber, never red.
10. **The half-filled sheet survives rotation and Android closing the app** (the form is kept as
    text in the saved state, never in the database).
11. **Time of day** stays as it was on an edited transaction; the sheet does not show a time
    picker yet. Foreign currency is phase 4, recurring is phase 3, as in the sample screen's chips.
