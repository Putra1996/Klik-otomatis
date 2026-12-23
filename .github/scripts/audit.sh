#!/usr/bin/env bash
# Pasang APK rilis di emulator, jalankan AuditTest, lalu kumpulkan angka dan tangkapan layar.
set -uo pipefail
out=audit; mkdir -p "$out"
adb install -r -t "$1" && adb install -r -t "$2" || exit 1
sleep 45 # biarkan sistem selesai menyala, supaya yang terukur aplikasinya
adb logcat -c
# Tekan tombol volume fisik saat uji memintanya.
( adb logcat -v raw -s HOST:I | while read -r line; do
    [ "$line" = tekan-volume ] || continue
    adb emu event send EV_KEY:KEY_VOLUMEDOWN:1 EV_SYN:0:0 >/dev/null; sleep 0.1
    adb emu event send EV_KEY:KEY_VOLUMEDOWN:0 EV_SYN:0:0 >/dev/null
  done ) &
helper=$!
adb shell am instrument -w -r id.klikotomatis.test/androidx.test.runner.AndroidJUnitRunner | tee "$out/instrumentasi.txt"
kill $helper 2>/dev/null
adb logcat -d -s AUDIT:I -v raw | grep -v '^---' > "$out/angka.txt"
adb logcat -d > "$out/logcat.txt"
for f in $(adb shell 'ls /data/local/tmp/audit-*.png' | tr -d '\r'); do adb pull "$f" "$out/" >/dev/null; done
# '%0A' = baris baru di anotasi GitHub.
echo "::notice title=audit Android API $3::$(sed 's/%/%25/g' "$out/angka.txt" | awk '{printf "%s%%0A", $0}')"
if ! grep -q '^OK (' "$out/instrumentasi.txt"; then
  echo "::error title=audit gagal API $3::$(grep -vE '^INSTRUMENTATION_STATUS(_CODE)?: (class|current|id|numtests|stream|test)' "$out/instrumentasi.txt" | sed 's/%/%25/g' | head -c 6000 | awk '{printf "%s%%0A", $0}')"
  exit 1
fi
