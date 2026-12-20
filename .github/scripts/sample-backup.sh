#!/usr/bin/env bash
# Makes a sample backup on the running emulator and copies it to out/sample-backup/, so the
# Build workflow can upload it. Runs only on the API level given as $2 (default 35).
# See app/src/androidTest/java/com/hisaabkitaab/backup/SampleBackupGenerator.kt.
set -euo pipefail
api="${1:-}"
[ "$api" = "${2:-35}" ] || { echo "Sample backup is made on API ${2:-35} only"; exit 0; }

app_apk=$(ls app/build/outputs/apk/debug/*.apk | head -1)
test_apk=$(ls app/build/outputs/apk/androidTest/debug/*.apk | head -1)
adb install -r -t "$app_apk"
adb install -r -t "$test_apk"

result=$(adb shell am instrument -w -r \
  -e class com.hisaabkitaab.backup.SampleBackupGenerator \
  -e generateSampleBackup true \
  com.hisaabkitaab.debug.test/androidx.test.runner.AndroidJUnitRunner)
echo "$result" | tail -15
echo "$result" | grep -q "OK (1 test)" || { echo "Sample backup generator failed"; exit 1; }

mkdir -p out/sample-backup
name=$(grep -o 'const val NAME = "[^"]*"' app/src/androidTest/java/com/hisaabkitaab/backup/SampleBackupGenerator.kt | cut -d\" -f2)
for f in "$name.hkbackup" "$name.expected.json"; do
  adb exec-out run-as com.hisaabkitaab.debug cat "files/sample-backup/$f" > "out/sample-backup/$f"
  [ -s "out/sample-backup/$f" ] || { echo "$f is empty"; exit 1; }
done
ls -l out/sample-backup
