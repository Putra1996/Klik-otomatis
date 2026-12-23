# Klik Otomatis

Aplikasi Android untuk mengetuk satu tombol secara otomatis pada waktu yang ditentukan sampai milidetik, mengikuti jam server Shopee. Tanpa iklan, tanpa akun, tanpa pelacakan. Android 8.0 ke atas.

Ini aplikasi baru yang ditulis dari nol, bukan aplikasi Play Store yang diubah.

## Fitur

- **Waktu mulai** `tanggal || jam:menit:detik.milidetik` dalam WIB, misalnya `31-12-2026 || 11:59:59.858`.
- **Jam server Shopee**, dipertajam dengan NTP. Jam HP yang meleset tidak berpengaruh.
- **Kecepatan klik** 20–1000 ms. Pilihan cepat 30, 40, 50, dan 100 ms.
- **Berhenti otomatis** di aturan yang terpenuhi lebih dulu: durasi, jumlah klik, atau produk ter-checkout.
- **Mengikuti tombol beli** kalau letaknya pindah di lembar pilihan varian.
- **Harga maksimum**: total di halaman checkout dibaca dan dibandingkan dengan batas Anda.
- **Rem lain**: tombol STOP, tombol volume (hanya saat klik berjalan), menyentuh layar, pindah aplikasi, layar mati, dan batas pengaman 30 detik.
- **Pengawas**: notifikasi berbunyi kalau Android menghentikan layanan saat jadwal terpasang.
- **Uji presisi** di HP sendiri, sekali atau 20 kali, termasuk tiruan alur beli sampai halaman checkout.

## Memasang

1. Buka tab **Actions** di GitHub, pilih proses terbaru yang hijau, lalu unduh `KlikOtomatis-apk`. Isinya file zip berisi `app-release.apk`.
2. Pasang APK-nya. Kalau Play Protect bertanya, pilih "Detail lainnya", lalu "Tetap instal".
3. Buka aplikasi dan ikuti kartu **Sebelum dipakai**: layanan aksesibilitas, penghematan baterai, dan notifikasi.
4. Di Android 13 ke atas pilihan aksesibilitas bisa terkunci. Buka Info aplikasi, ketuk ⋮, lalu "Izinkan setelan terbatas".

Di HP Xiaomi, Oppo, Vivo, Realme, dan sejenisnya, izinkan juga mulai otomatis dan jalan di latar belakang lewat setelan bawaan HP.

SHA-256 APK 1.1.0: `e6dd0d15deaf46f04f4964dad90117e71bf9cebee7448d0bcc9b97241d5a0546`

Hash itu dicetak ulang di setiap proses Actions. APK dari kode yang sama selalu menghasilkan hash yang sama.

## Urutan uji sebelum flash sale sungguhan

1. **Pasang** dan selesaikan kartu "Sebelum dipakai".
2. **Cek teks** di halaman checkout Shopee yang asli, tanpa memesan. Yang harus terbaca: `Checkout: "Buat Pesanan"` dan `Total: Rp…`. Kalau "Buat Pesanan" tidak terbaca, jangan lanjut ke flash sale: klik tidak akan berhenti karena checkout.
3. Ketuk **Cek teks** juga di halaman produk, dengan penanda di tombol beli. Kalau teks tombolnya berbeda dari daftar, tambahkan di **Teks tombol beli**. Kata tunggal harus persis sama; frasa boleh diikuti teks lain.
4. **Uji 20 kali** di layar uji presisi. Kalau p95 klik pertama di atas 15 ms, atau p95 jeda jauh di atas setelan Anda, pakai jeda 50 ms.
5. Coba satu barang murah dengan harga normal, sampai halaman checkout.
6. Coba satu barang flash sale murah.
7. Baru barang yang benar-benar diincar.

Tombol **Salin laporan** di bagian Riwayat menyalin versi Android, model HP, setelan, dan hasil terakhir.

## Memakai saat flash sale

1. Atur waktu, kecepatan, aturan berhenti, dan harga maksimum.
2. Ketuk **Buka panel di Shopee**, lalu buka halaman produknya.
3. Seret penanda merah ke tombol **Beli Sekarang**. Tombol "Ingatkan Saya" juga boleh: aplikasi menunggu sampai berubah jadi tombol beli.
4. Ketuk **Mulai** paling lambat 6 detik sebelum waktunya; lebih baik 2 menit supaya jam sempat disinkronkan ulang. Biarkan layar menyala dan jangan disentuh.
5. Saat halaman checkout terbuka, klik berhenti dan panel menampilkan totalnya. Panel merah berarti harganya melewati batas. Periksa juga variannya, lalu tekan **Buat Pesanan** sendiri.

### Jam flash sale atau waktu klik manual?

- **Jam flash sale** (bawaan): isi jam mulainya persis, misalnya `12:00:00.000`. Klik dimajukan setengah ping supaya permintaan tiba di server tepat pada jamnya.
- **Waktu klik manual**: klik pertama mendarat persis di waktu yang diisi, misalnya `11:59:59.858`. Dengan jeda 40 ms, klik jatuh di .858, .898, .938, .978, lalu 12:00:00.018. Klik sebelum pukul 12 bisa membuka halaman beli dengan harga normal.

### Ketukan pembuka

Satu ketukan 800 ms sebelum klik utama, supaya lembar pilihan varian sudah terbuka saat jam mulai. Bawaannya mati. Nyalakan hanya untuk produk yang punya varian: tanpa varian, ketukan itu bisa langsung membuka checkout sebelum harga flash sale berlaku.

## Pengaman checkout

"Beli Sekarang" dan "Buat Pesanan" bisa berada di titik yang sama, jadi:

- Layar diperiksa di antara dua ketukan, dan klik berhenti begitu kata kunci checkout terlihat.
- Di halaman baru, ketukan hanya dilanjutkan kalau tombol beli terlihat. Halaman yang masih memuat tidak diketuk.
- Titik klik hanya dipindah kalau pilihannya jelas: tepat satu tombol beli baru, selebar minimal 30% layar. Kalau meragukan, klik ditahan dan panel menampilkan alasannya.

Mode **Pesanan dibuat** terus mengetuk sampai pesanan jadi, termasuk menekan "Buat Pesanan". Mode ini wajib memakai harga maksimum: "Buat Pesanan" hanya ditekan kalau totalnya terbaca dan tidak melewati batas.

## Hasil audit

Setiap perubahan diuji otomatis dengan APK rilis di emulator Android 10, 14, dan 16. Rentang di bawah berasal dari ketiganya.

| | Hasil |
|---|---|
| Jam server | ±1,6–3,0 ms menurut NTP. **Dari Shopee sendiri hanya bisa dipastikan ±0,1 detik** |
| Klik pertama diterima dibanding jadwal, terhadap jam di atas (60 jadwal) | median 0,6–1,4 ms, p95 1,9–5,6 ms, terburuk 10,3 ms (22,1 ms di putaran lain) |
| Jeda 30 / 40 / 50 ms, rata-rata terukur | 30,1–31,2 / 40,0–40,1 / 50,0–50,6 ms |
| Jeda 30 / 40 / 50 ms, p95 | 33,5–42,0 / 42,7–43,8 / 52,8–53,4 ms |
| Klik terkirim yang hilang | 0 dari 1.001 |
| Batas 15 klik | tepat 15 |
| Alur beli tiruan (54 percobaan: tombol varian pindah, tetap, satu jendela, dengan ketukan pembuka) | selalu berhenti di checkout, 0 klik mengenai "Buat Pesanan" |
| Tombol berubah di halaman yang sama (15 percobaan) | paling banyak 1 klik tambahan, terjadi 3 kali |
| Sampai pesanan dibuat, total Rp1 di atas batas (9 percobaan) | 0 klik di "Buat Pesanan" |
| Sampai pesanan dibuat, total pas di batas (9 percobaan) | selalu ditekan, tepat 1 klik |
| "Ingatkan Saya" sampai 300 ms setelah jam mulai (9 percobaan) | 0 klik sebelum tombolnya berubah, klik pertama 19–58 ms sesudahnya |
| Klik pertama setelah ketukan pembuka (15 percobaan) | median 1,3 ms, terburuk 32,3 ms (135,7 ms di putaran lain) |
| Tombol volume, pindah aplikasi, halaman baru di aplikasi lain | berhenti |
| Layanan dimatikan saat menunggu | notifikasi muncul; alarm cadangan setelah 30 detik |

Ulangi dengan membuka catatan proses di tab Actions.

## Batasannya

- Audit berjalan di emulator dengan aplikasi tiruan. Belum diuji di HP fisik atau di aplikasi Shopee yang sebenarnya.
- Server Shopee hanya mengirim jam dalam detik bulat. Dari situ jamnya bisa dipastikan sampai kira-kira ±0,1 detik; ketelitian beberapa milidetik datang dari NTP, dengan anggapan server Shopee juga mengikuti jam standar.
- Presisi berlaku sampai klik diterima aplikasi. Setelah itu ada jaringan, antrean server, dan stok, jadi tidak ada jaminan dapat barang.
- Kalau tombol berubah menjadi "Buat Pesanan" di halaman yang sama, satu ketukan yang sudah terkirim masih bisa mengenainya. Ini berlaku juga untuk harga maksimum.
- Total harga dibaca dari teks di layar. Kalau ada beberapa angka di baris total, yang terbesar dipakai. Kalau tidak terbaca, panel mengatakannya.
- Sejak Android 14 aplikasi bisa menyembunyikan tombol sensitif dari layanan aksesibilitas. Kalau Shopee melakukannya, checkout tidak terdeteksi: klik tetap ditahan di halaman baru, tapi baru berakhir di batas durasi.
- Pengawas tidak bisa memberi tahu kalau HP menutup paksa aplikasi (force stop), karena Android ikut menghapus alarmnya. Peringatannya baru muncul saat layanan hidup lagi.
- Captcha dan pembatasan akun tidak ditangani. Periksa aturan Shopee tentang alat otomatis sebelum memakainya.

## Mengembangkan

```
./gradlew :app:testReleaseUnitTest :app:assembleRelease
```

Logika waktu dan klik ada di `app/src/main/java/id/klikotomatis/core` tanpa ketergantungan Android. Audit di perangkat ada di `AuditTest.kt` dan dijalankan `.github/scripts/audit.sh`.

`app/sideload.p12` adalah kunci tanda tangan tetap supaya pembaruan bisa dipasang menimpa versi lama. Kunci dan sandinya ada di repo publik ini, jadi siapa pun bisa membuat APK bertanda tangan sama. Pasang APK hanya dari repo Anda sendiri, dan jangan pakai kunci ini untuk Play Store.
