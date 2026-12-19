# 0001: Replace the placeholder schema instead of migrating it

Date: 2026-12-19 · Phase 1, thread 1 (ledger core and schema)

## What changed

The build-setup thread shipped a one-table placeholder schema (`account` with an opening
balance column) as database version 1, plus a device test for it. Thread 1 replaces both with
the real phase 1 schema, still numbered version 1, and removes the placeholder test.

## Why

The approved data model says schema version 1 is the first release that holds real data, and
that the placeholder "is replaced, not migrated, because it has never held real data". A
migration from the placeholder would add a permanent upgrade step for a table nobody used.

## Effect

A debug APK from before this change cannot open its old database file (Room refuses a schema
that does not match). Uninstall it, or clear the app's storage, before installing a new build.
From the v1.0 release on, this never happens again: every schema change gets a tested upgrade.
