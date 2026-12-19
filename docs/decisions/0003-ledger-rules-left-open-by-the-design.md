# 0003: Ledger choices the design left open

Date: 2026-12-19 · Phase 1, thread 1

Small choices made while building the ledger core. None changes the approved data model; each
is listed so a later phase can see why it is so.

1. **Edits keep line ids.** Updating a transaction matches draft lines to existing lines by id
   and updates them in place, instead of deleting and re-inserting every line. Phase 2's
   settlement table points at line ids, so replacing lines would silently cut those ties.
2. **Ids are never reused.** Room's auto ids use SQLite `AUTOINCREMENT`, so an id freed by
   emptying the bin is never handed to a new row. Old references in revisions or backups can
   never point at the wrong transaction.
3. **Default views hide private accounts.** `live_txn`, `live_line` and `live_bucket` leave out
   the bin *and* everything touching a private account; a transaction with any private line is
   hidden whole so its category line cannot leak the amount. `live_txn_all` and
   `live_line_all` include private accounts and are for use only while unlocked. The safe
   choice has the short name, so forgetting gives the private-safe answer.
4. **Phase 1 lines are INR only.** The writer always stores `orig_amount = amount`,
   `orig_currency = "INR"`, `rate = "1"`. Phase 4 adds foreign-currency fields to the line
   draft with defaults, which is an addition, not a change.
5. **What each kind needs** (checked in Kotlin, so later phases can add kinds):
   - spend: a spending category, categories add up to more than zero; no income category, no
     bookkeeping bucket. Accounts and people may pay or share (a friend's share is a line).
   - refund: spending categories add up to less than zero; no income category or bookkeeping.
   - income: income categories add up to less than zero (money comes out of the income
     bucket); no spending category or bookkeeping.
   - transfer: accounts and people only, at least one account (lending is a transfer).
   - repayment: accounts and people only, at least one person.
   - opening: exactly one account *or person* line against Opening balances. A person is
     allowed so dues from before you started using the app can be entered.
   - adjustment: exactly one account line against Adjustments.
   The Value changes bucket is not usable by any phase 1 kind (revaluation is phase 4).
6. **Archived buckets and tags** are refused on new transactions but may stay on a transaction
   that already used them, so old history stays editable.
7. **Dates** are stored as ISO text (`2026-12-14`) and times as `HH:mm`, so they read clearly in
   SQL and sort correctly.
8. **Tag names** are unique regardless of letter case.
