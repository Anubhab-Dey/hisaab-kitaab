# 0009: Accounts, categories, tags and people, choices the plan left open

Phase 1, thread 7. Builds More › Accounts (types and their fields, opening balance on create,
balance check with adjustment, running balance, archive), More › Categories and tags (nested
categories with icons and colours, move, merge, split, hide, tags), and a basic People tab (list,
balance, history). Also the time picker thread 5 left out of the add sheet. Schema unchanged
(v1, `1.json` untouched). One earlier test changed, listed below with its reason.

## Changed behaviour

- **More › Accounts and More › Categories and tags are real.** `LaterFeature.ACCOUNTS` and
  `LaterFeature.CATEGORIES` are gone. `AppShellTest.laterScreensSayWhatIsComing` opened Accounts
  as its example of a screen still to come; it now opens "Back up to a file" (thread 8), scrolled
  to first as the Appearance test already does. What it checks is unchanged.
- **`AddSheetTest` waits for a sheet to stop moving before tapping in it.** Its keypad presses,
  picker choices, the "Add “Paytm” as a new account" row and the Wallet option now go through
  `tapWhenStill` (`SheetWaits.kt`), and `save()` says what the sheet showed if it stays open.
  What each test presses and checks is unchanged. Why: on the API 26 emulator these tests have
  failed now and then since thread 5 (main at b16a9df; three different steps on this branch),
  each time because a tap landed while a bottom sheet (its own window) was still being placed,
  so it missed: one report showed a picker closed without its choice. `tapWhenStill` waits until
  the target has kept its place on screen for 250 ms. The new screen tests use the same waits.
- **Tapping an opening amount puts the keyboard away** before the calculator sheet opens, so the
  keyboard can't cover the keys (on API 26 it did, and a test's tap was refused).
- **The add sheet no longer loses what was typed while it loaded its suggestions.** The "last
  account" fill-in used the form as it was when the sheet opened, so on a slow phone an amount or
  choice made in that moment could be wiped. It now fills in on the form as it is.
- **The People tab lists people** when there is data. Its empty state (text unchanged) still
  shows when there is no one, and when the shell has no data, as in the shell's own tests.
- **The add sheet shows a time chip** ("Add time") next to the date. Untimed stays the default,
  so a new entry is saved exactly as before unless a time is picked. "No time" clears it.
- **`Ledger.createAccount` and `setOpeningBalance` keep their exact rules**; their bodies moved
  into private in-transaction helpers so the new `saveAccount` / `savePerson` can create a bucket
  and its opening balance in one write (a refused opening leaves no half-made account).
- **New ledger writes, none touching a line:** `saveAccount`, `savePerson`, `updateCategory`
  (name, icon, colour) and `renameTag` (names stay unique, letter case ignored). The SQL for
  them is in `OperationsDao`, called only by the ledger.
- **`AppDatabase` gained `manageDao()`**, read-only queries for these screens. DAO only.
- **`AppShell` takes `manageData`** (default null, so earlier tests compile and run unchanged).
- **`EntryRequest.PayBack(personId)`** opens the sheet as a repayment with that person.

## Choices

1. **Opening balance is typed as an amount and a direction**, never a minus sign: "It has this"
   or "I owe this" for an account, "They owe me" or "I owe them" for a person, with the day it was
   true (today unless changed). New cards and loans start on "I owe this". An edit only touches the
   opening transaction when the amount or its day changed; clearing it moves it to the bin, as the
   ledger already does for zero.
2. **Whether an account is private is not editable yet.** Making one private hides it everywhere
   until app lock exists (thread 9), with no way to see it again. `saveAccount` keeps the flag.
3. **The balance check** ("Check balance") asks what the account really had at the end of a day,
   shows what the app says and the adjustment it will add, and saves through
   `Ledger.reconcile`. The adjustment is not spending or income. It can be binned from its detail
   like any transaction; the check itself stays in the account's record.
4. **History shows the balance after every row**, newest first, 100 at a time. It reads the
   ledger's running balance over all time, so "then ₹X" is always right however far back it goes.
   "All transactions" opens the Transactions list already filtered to that account, category,
   person or tag, so filters, search and choosing several work there too.
5. **Accounts are grouped by type** in a fixed order (bank, cash, wallet, card, loan, deposit,
   investment), with a net worth: everything counted in net worth, money held less what is owed.
   "Count in net worth" can be turned off per account.
6. **Categories show as an indented tree** with this month's total rolled up from sub-categories.
   Icons come from a fixed set of 22 (one per picture); colours are the app's eight calm tints or
   "Automatic" (a steady tint from the category itself). Accounts and people keep their type icon
   or initial; the schema has no colour for them and phase 1 does not need one.
7. **Move, merge and split use the organiser from thread 2** and each offers Undo right after
   (merge and split through the merge log; move by moving back). A category can only move or merge
   within its own direction, never into itself or below itself; the pickers leave those out so the
   ledger's refusal is a last guard, not the usual path. Split is "Move some transactions": tap the
   ones that belong elsewhere, then pick where.
8. **Archive is "hide"**: hidden from pickers, kept in history and totals, listed under "Show
   archived" with "Bring back". Delete is only offered when nothing has ever used it.
9. **The People tab puts people with something open first**, then everyone else by name, with
   owed to you in mint and what you owe in amber (the sample screens' colours), and TalkBack says
   which ("owes you"). There are no reminders or nudges. Settle up and line-level settlements are
   phase 2; "Record repayment" opens the add sheet as a repayment with the amount owed filled in.
10. **Names of accounts, categories and people are not forced to be unique.** Two "Cash" accounts
    can be real. Tags stay unique, as thread 1 decided.
