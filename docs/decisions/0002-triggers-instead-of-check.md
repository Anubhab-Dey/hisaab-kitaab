# 0002: Database triggers stand in for CHECK constraints

Date: 2026-12-19 · Phase 1, thread 1

## What changed

The design says fixed rules such as "a line is never zero" stay as database CHECKs. Room's
annotations cannot declare a CHECK constraint, so the rule is enforced by two triggers
(`line_amount_not_zero_insert`, `line_amount_not_zero_update`) that abort the write.

## Why this and not something else

- Hand-writing the `CREATE TABLE` to add a CHECK would make the table differ from what Room
  generates and validates, so every open would need custom validation. Fragile.
- Relying only on the ledger writer would leave raw SQL (migrations, restore, a future bug)
  unguarded. The design wants the database itself to refuse.
- Triggers give the same guarantee as a CHECK, and unlike a CHECK they can be changed later
  without rebuilding the table.

## How it stays correct

`SchemaExtras.apply` creates the triggers with `IF NOT EXISTS` every time the database opens, so
a database built by a migration or restored from a backup gets them too. `SchemaTest` checks
they exist after every open, and `LedgerWriterTest` checks raw SQL cannot write a zero line.
The bookkeeping buckets (Opening balances, Adjustments, Value changes) are seeded the same way.

## Note for future migrations

Room turns `PRAGMA foreign_keys` on for every connection. A migration that rebuilds a table
(create new, copy, drop old, rename) must account for that: dropping a table with foreign keys
on deletes child rows through `ON DELETE CASCADE`. Such a migration needs its own decision note.
