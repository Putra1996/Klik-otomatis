# Klik Otomatis

Aplikasi Android untuk mengetuk satu titik layar secara otomatis pada waktu yang ditentukan sampai milidetik, mengikuti jam server Shopee. Tanpa iklan, tanpa akun, tanpa pelacakan. Android 8.0 ke atas.

Ini aplikasi baru yang ditulis dari nol, bukan aplikasi Play Store yang diubah.

## Fitur

- **Waktu mulai** `tanggal || jam:menit:detik.milidetik` dalam WIB, misalnya `31-12-2026 || 11:59:59.858`.
- **Jam server Shopee**, dipertajam dengan NTP. Jam HP yang meleset tidak berpengaruh.
- **Kecepatan klik** 20–1000 ms. Pilihan cepat 30, 40, 50, dan 100 ms.
- **Berhenti otomatis** di aturan yang terpenuhi lebih dulu: durasi, jumlah klik, atau produk ter-checkout.
- **Rem lain**: tombol STOP, tombol volume, menyentuh layar, pindah aplikasi, layar mati, dan batas pengaman 30 detik.
- **Uji presisi** di HP sendiri, termasuk tiruan alur beli sampai halaman checkout.

## Memasang

1. Buka tab **Actions** di GitHub, pilih proses terbaru yang hijau, lalu unduh `KlikOtomatis-apk`. Isinya file zip berisi `app-release.apk`.
2. Pasang APK-nya. Kalau Play Protect bertanya, pilih "Detail lainnya", lalu "Tetap instal".
3. Buka aplikasi dan ikuti kartu **Sebelum dipakai** untuk mengaktifkan layanan aksesibilitas dan mematikan penghematan baterai.
4. Di Android 13 ke atas pilihan aksesibilitas bisa terkunci. Buka Info aplikasi, ketuk ⋮, lalu "Izinkan setelan terbatas".

Di HP Xiaomi, Oppo, Vivo, Realme, dan sejenisnya, izinkan juga mulai otomatis dan jalan di latar belakang lewat setelan bawaan HP.

## Memakai saat flash sale

1. Atur waktu, kecepatan, dan aturan berhenti. Jalankan **Uji presisi** sekali.
2. Ketuk **Buka panel di Shopee**, lalu buka halaman produknya.
3. Seret penanda merah ke tombol **Beli Sekarang**. Tombol di lembar pilihan varian harus berada di titik yang sama; kalau tidak, klik berhenti di lembar itu.
4. Ketuk **Mulai** paling lambat 6 detik sebelum waktunya; lebih baik 2 menit supaya jam sempat disinkronkan ulang. Biarkan layar menyala dan jangan disentuh.
5. Saat halaman checkout terbuka, klik berhenti. Periksa harga dan varian, lalu tekan **Buat Pesanan** sendiri.

Buka halaman checkout satu produk biasa sebelumnya dan ketuk **Cek teks** di panel. Kalau kata kuncinya terbaca, deteksi checkout akan bekerja di HP itu.

### `11:59:59.858` atau `12:00:00.000`?

Waktu yang diisi adalah saat klik pertama mendarat. Dengan `.858` dan jeda 40 ms, klik jatuh di .858, .898, .938, .978, lalu 12:00:00.018. Klik sebelum pukul 12 bisa saja membuka halaman beli dengan harga normal, jadi selalu periksa harganya.

Pilihan lain: nyalakan **Majukan otomatis sesuai ping** dan isi `12:00:00.000`. Klik dimajukan setengah ping supaya permintaan tiba di server tepat pada jamnya.

## Pengaman checkout

"Beli Sekarang" dan "Buat Pesanan" bisa berada di titik yang sama, jadi:

- Layar diperiksa di antara dua ketukan, dan klik berhenti begitu kata kunci checkout terlihat.
- Di halaman baru, ketukan hanya dilanjutkan kalau tombol beli terlihat di titik klik. Halaman yang masih memuat tidak diketuk.

Mode **Pesanan dibuat** terus mengetuk sampai pesanan jadi, termasuk menekan "Buat Pesanan". Pakai hanya kalau memang itu yang diinginkan.

## Hasil audit

Setiap perubahan diuji otomatis dengan APK rilis di emulator Android 10, 14, dan 16. Rentang di bawah berasal dari ketiganya.

| | Hasil |
|---|---|
| Klik pertama diterima dibanding jadwal (27 jadwal) | median 0,7–2,0 ms, terburuk 8,3 ms |
| Jeda 30 / 40 / 50 ms, rata-rata terukur | 30,0–37,7 / 40,1–48,6 / 49,9–50,0 ms |
| Klik terkirim yang hilang | 0 dari 671 |
| Batas 15 klik | tepat 15 |
| Alur beli tiruan (15 percobaan) | selalu berhenti di checkout, 0 klik mengenai "Buat Pesanan" |
| Tombol berubah di halaman yang sama (15 percobaan) | 0 klik tambahan; di putaran sebelumnya paling banyak 1 |
| Tombol volume, pindah aplikasi, halaman baru di aplikasi lain | berhenti |

Ulangi dengan membuka catatan proses di tab Actions.

## Batasannya

- Audit berjalan di emulator dengan aplikasi tiruan. Belum diuji di HP fisik atau di aplikasi Shopee yang sebenarnya.
- Server Shopee hanya mengirim jam dalam detik bulat. Dari situ jamnya bisa dipastikan sampai kira-kira ±0,1 detik; ketelitian beberapa milidetik datang dari NTP, dengan anggapan server Shopee juga mengikuti jam standar.
- Presisi berlaku sampai klik diterima aplikasi. Setelah itu ada jaringan, antrean server, dan stok, jadi tidak ada jaminan dapat barang.
- Kalau tombol berubah menjadi "Buat Pesanan" di halaman yang sama, satu ketukan yang sudah terkirim masih bisa mengenainya.
- Sejak Android 14 aplikasi bisa menyembunyikan tombol sensitif dari layanan aksesibilitas. Kalau Shopee melakukannya, checkout tidak terdeteksi: klik tetap ditahan di halaman baru, tapi baru berakhir di batas durasi.
- Captcha dan pembatasan akun tidak ditangani. Periksa aturan Shopee tentang alat otomatis sebelum memakainya.

## Mengembangkan

```
./gradlew :app:testReleaseUnitTest :app:assembleRelease
```

Logika waktu dan klik ada di `app/src/main/java/id/klikotomatis/core` tanpa ketergantungan Android. Audit di perangkat ada di `AuditTest.kt` dan dijalankan `.github/scripts/audit.sh`.

`app/sideload.p12` adalah kunci tanda tangan tetap supaya pembaruan bisa dipasang menimpa versi lama. Kunci dan sandinya ada di repo publik ini, jadi siapa pun bisa membuat APK bertanda tangan sama. Pasang APK hanya dari repo Anda sendiri, dan jangan pakai kunci ini untuk Play Store.
