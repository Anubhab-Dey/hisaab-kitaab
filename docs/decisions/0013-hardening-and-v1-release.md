# 0013: Phase 1 hardening and the v1.0 release

Phase 1, thread 10. Checks the app as a whole before the first signed release, fixes what the
checks and Anubhab found, and freezes the database schema. No earlier test changed.

## A bug Anubhab found: "Right away away"

With App lock › Lock again set to "Right away", the row's second line read "Right away away.
Private accounts hide again too."

**Root cause.** One string was made to do two jobs. `LockDelay.label` is the name of a choice
in the picker ("Right away", "After 1 minute"), and the App lock screen also built a sentence
from it by adding " away" after it. That only reads right when every label has the shape
"After <time>". "Right away" doesn't, so it doubled the word. The picker never showed the
problem, and nothing tested the sentence, because it existed only as glue in the screen.

**Fix.** `LockDelay` now carries both texts, each written out whole beside the other:
`label` for the picker and `summary` for the sentence ("As soon as you leave the app.",
"After 1 minute away."). The screen shows `summary` as it is. A unit test pins every summary
and checks that none repeats a word.

**Lesson (kept narrow on purpose).** Don't build a sentence by adding words around a label that
was written to stand alone. When a value is shown both as a choice and inside a sentence, keep
both texts on the value itself, so whoever adds a new choice writes both and a test sees both.
Other screens were checked for the same pattern: they put names the user typed into sentences
("Merge Food into"), which is fine, because a name is a noun and fits any slot.

## What thread 10 checks

- **The release build runs.** Device tests run the debug build, which R8 never shrinks, so
  before this thread nobody had run the build that people install. The Build workflow now
  signs the release APK with the debug key on the emulator (never published) and
  `.github/scripts/release_smoke.py` walks it: every tab, the main More screens, adding an
  account, and the Add sheet's calculator, failing on any crash or missing screen. Runs on
  both API 29 and 35.
- **10,000 transactions** (`ScaleTest`). A real on-disk database filled through the ledger with
  10,000 transactions (plus edits, the bin, merges, receipts); each screen's read is timed and
  held to a budget set for the slow CI emulator. Timings are printed in the Build log under
  `HkScale`.
- **TalkBack and large text** (`AccessibilityTest`). Google's Accessibility Test Framework runs
  over the whole screen at every tap across the main screens (labels, touch target size,
  contrast, overlapping controls), at normal text and at 2x text, in dark and light. At 2x it
  also fails if any text is cut off (its box shorter than its lines).

## What the checks found

- **Speed (10,000 transactions, CI emulator):** Home 103 ms, Transactions first page 41-61 ms,
  search 50-63 ms, Accounts 44 ms, an account page 124 ms, People 90 ms, balances 19 ms, health
  check 74 ms, backup 0.5 s. Filling the 10,000 took 33-36 s. Nothing grows with the ledger.
- **A person's initial was cut off at 2x text.** `PersonAvatar` fixed its font size to the tile
  but inherited the theme's line height, which is in sp and grew to 44px in a 40px tile. The line
  height is now fixed with the font size. No other text was cut off on the screens walked.
- **No missing TalkBack labels, low contrast or overlapping controls** were reported by ATF on
  any screen walked, at either text size, in either theme.
- **ATF's touch-target check measures only the visible part of a control,** so a card half
  scrolled out of view failed as "4dp high" (API 35 only). That check is replaced by our own on
  controls shown whole (Compose's own bounds are clipped the same way).
- **The known flaky test** (`ManageScreensTest.addAnAccountWithWhatItHeld`, API 29). The screen
  dump, added for this, showed both times that the tap never reached the amount row: the name
  field was still focused (the row's tap clears focus) and the page had scrolled back to it.
  The focused field pulls itself back into view after the test's scroll, once the keyboard
  settles. Waiting for the keyboard alone did not fix it; tapping again until the calculator
  opens (at most three times) did. A person taps what is on screen, so the app is not at fault.
- **CI:** adding the R8 release build to the emulator job left large Gradle and Kotlin daemons
  running beside the Android 15 emulator, and the runner was shut down for lack of memory
  twice. The daemons are now stopped before the emulator starts.
- **Lesson kept:** a test that waits now fails with the screen's tree (`waitOrDump`, `orDump`),
  so a CI failure says why on the first run instead of after guessed fixes.

## Schema 2 is frozen

v1.0 ships schema 2 (`app/schemas/.../2.json`). From now on:

- `2.json` (and `1.json`) never change. The Build workflow fails if a build rewrites a committed
  schema file, which is what Room does when an entity changes without a new version.
- Any schema change is a new version with a migration in `Migrations.kt`, a `MigrationTest`
  case, and a new sample backup.
- **Sample backup 2** is made at schema 2 and frozen beside sample 1. Since decision 0012 a
  private account needs a PIN, so sample 2 has one (2580, lock on, 5 minutes) and
  `SampleBackupTest` checks that a restore brings that PIN back.

## The release

- The Release workflow can also be run by hand with a version (Actions › Release › Run workflow,
  version `1.0.0`), which makes the tag `v1.0.0` itself. Claude's sessions cannot push tags (the
  git proxy refuses them), so v1.0.0 was started this way, with Anubhab's approval.
- Tag `v1.0.0` (pushed, or made by the run above) runs the Release workflow: unit tests, lint, a signed and shrunk APK on GitHub
  Releases. The version name comes from the tag; the version code is the commit count, as
  before.
- The release app is `com.hisaabkitaab`; the builds Anubhab installed so far were the debug app
  `com.hisaabkitaab.debug`. Android treats them as two apps, side by side, each with its own
  data. To move real data across: Back up to a file in the debug app, Restore from a file in
  the release app. Updates from now on install over the release app and keep its data, as long
  as every release is signed with the same key.
