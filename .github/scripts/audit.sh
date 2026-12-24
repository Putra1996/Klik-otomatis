#!/usr/bin/env bash
# Pasang APK rilis di emulator, jalankan AuditTest, lalu kumpulkan angka dan tangkapan layar.
set -uo pipefail
out=audit; mkdir -p "$out"
adb install -r -t "$1" && adb install -r -t "$2" || exit 1
adb root >/dev/null; adb wait-for-device
keys=$(adb shell getevent -pl 2>/dev/null | tr -d '\r' | awk '/^add device/{d=$NF} /KEY_VOLUMEDOWN/{print d; exit}')
echo "::notice title=tombol volume::perangkat=$keys"
# Tanpa dialog "isn't responding" dari aplikasi emulator. Setelannya baru dibaca saat konfigurasi berubah.
adb shell "settings put global hide_error_dialogs 1; settings put system font_scale 1.1; sleep 2; settings put system font_scale 1.0"
sleep 45 # biarkan sistem selesai menyala, supaya yang terukur aplikasinya
adb logcat -c
# Tekan tombol volume fisik saat uji memintanya.
( adb logcat -v raw -s HOST:I | while read -r line; do
    [ "$line" = tekan-volume ] || continue
    adb shell "sendevent $keys 1 114 1; sendevent $keys 0 0 0; sleep 0.1; sendevent $keys 1 114 0; sendevent $keys 0 0 0" </dev/null
  done ) &
helper=$!
adb shell am instrument -w -r ${UJI:+-e class $UJI} id.klikotomatis.test/androidx.test.runner.AndroidJUnitRunner | tee "$out/instrumentasi.txt"
kill $helper 2>/dev/null
# Proses dimatikan saat menunggu, lalu layanannya dihidupkan lagi oleh sistem: tinggal catatan jadwal yang tersisa.
adb shell am force-stop id.klikotomatis
adb shell "echo '<map><string name=\"jadwal\">31-12-2026 || 12:00:00.000</string></map>' > /data/data/id.klikotomatis/shared_prefs/penjaga.xml"
adb shell settings delete secure enabled_accessibility_services >/dev/null
adb shell settings put secure enabled_accessibility_services id.klikotomatis/id.klikotomatis.ClickerService
sleep 8
adb shell screencap -p /data/local/tmp/audit-proses-mati.png
echo "::notice title=proses mati API $3::notifikasi: $(adb shell dumpsys notification --noredact | grep -c 'pkg=id.klikotomatis'), isi: $(adb shell dumpsys notification --noredact | grep -m1 -o 'Jadwal 31-12-2026[^.]*'), riwayat: $(adb shell cat /data/data/id.klikotomatis/shared_prefs/riwayat.xml | grep -m1 -o 'RUN GAGAL[^.]*. [^.]*')"
adb logcat -d -s AUDIT:I -v raw | grep -v '^---' > "$out/angka.txt"
adb logcat -d > "$out/logcat.txt"
adb logcat -d -s LIHAT:I -v raw | grep -v '^---' > "$out/lihat.txt"
for f in $(adb shell 'ls /data/local/tmp/audit-*.png' | tr -d '\r'); do adb pull "$f" "$out/" >/dev/null; done
# '%0A' = baris baru di anotasi GitHub.
echo "::notice title=audit Android API $3::$(sed 's/%/%25/g' "$out/angka.txt" | awk '{printf "%s%%0A", $0}')"
if ! grep -q '^OK (' "$out/instrumentasi.txt"; then
  echo "::error title=audit gagal API $3::$(grep -vE '^INSTRUMENTATION_STATUS(_CODE)?: (class|current|id|numtests|stream|test)' "$out/instrumentasi.txt" | sed 's/%/%25/g' | head -c 6000 | awk '{printf "%s%%0A", $0}')"
  [ -s "$out/lihat.txt" ] && echo "::warning title=yang dilihat layanan API $3::$(sed 's/%/%25/g' "$out/lihat.txt" | head -c 12000 | awk '{printf "%s%%0A", $0}')"
  exit 1
fi
