# 0010: The app needs Android 10 or newer

Decided by Anubhab, 2026-12-19, during phase 1 thread 7.

## What changed

- `minSdk` went from 26 (Android 8.0) to 29 (Android 10).
- CI's oldest device-test emulator went from API 26 to API 29. API 35 stays.

## Why

Android 8 was a wide default chosen when the build was set up, not a need. The app is for
Anubhab's own phone. Android 10 or newer still covers about 94% of active devices (October 2026
distribution). The API 26 emulator was the slowest part of CI, and the only place where tests failed
now and then.

## What it does not fix

`AddSheetTest.aPurchasePartlyForAFriend` failed now and then on API 26 (main at b16a9df, and on
the thread 7 branch). Its failure report showed the "For" part still empty after the test picked
Shopping. The cause was not found. Waiting for sheets to settle did not stop it, so that test
change was taken back out and the test is as it was on main. If it fails on API 29 too, the next
step is to find out why the pick did not stick, not to add waits.

No code checks the Android version, so nothing in the app had to change. Installed copies and
backups are not affected.
