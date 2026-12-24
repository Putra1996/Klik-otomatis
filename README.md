# Klik Otomatis

Aplikasi Android untuk mengetuk satu tombol secara otomatis pada waktu yang ditentukan sampai milidetik, mengikuti jam server Shopee. Tanpa iklan, tanpa akun, tanpa pelacakan. Android 8.0 ke atas.

Ini aplikasi baru yang ditulis dari nol, bukan aplikasi Play Store yang diubah dan bukan fork Klick'r. Komponen pihak ketiga ada di [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

## Fitur

- **Waktu mulai** `tanggal || jam:menit:detik.milidetik` dalam WIB, misalnya `31-12-2026 || 11:59:59.858`.
- **Jam server Shopee**, dipertajam dengan NTP. Jam HP yang meleset tidak berpengaruh.
- **Kecepatan klik** 20–1000 ms. Pilihan cepat 30, 40, 50, dan 100 ms.
- **Berhenti otomatis** di aturan yang terpenuhi lebih dulu: durasi, jumlah klik, atau produk ter-checkout.
- **Mengikuti tombol beli** kalau letaknya pindah di lembar pilihan varian.
- **Penjaga harga**, menyala sejak awal: total di halaman checkout dibaca dan dibandingkan dengan batas Anda. **Mulai** menolak jalan sampai batasnya diisi.
- **Rem lain**: tombol STOP, tombol volume (hanya saat klik berjalan), menyentuh layar, pindah aplikasi, layar mati, dan batas pengaman 30 detik.
- **Pengawas**: notifikasi berbunyi kalau Android menghentikan layanan saat jadwal terpasang. Run yang terputus dicatat "RUN GAGAL" di Riwayat beserta alasannya.
- **Uji presisi** di HP sendiri, sekali atau 20 kali, termasuk tiruan alur beli sampai halaman checkout.

## Memasang

1. Buka tab **Actions** di GitHub, pilih proses terbaru yang hijau, lalu unduh `KlikOtomatis-apk`. Isinya file zip berisi `app-release.apk`.
2. Pasang APK-nya. Kalau Play Protect bertanya, pilih "Detail lainnya", lalu "Tetap instal".
3. Buka aplikasi dan ikuti kartu **Sebelum dipakai**: layanan aksesibilitas, penghematan baterai, dan notifikasi.
4. Di Android 13 ke atas pilihan aksesibilitas bisa terkunci. Buka Info aplikasi, ketuk ⋮, lalu "Izinkan setelan terbatas".

Di HP Xiaomi, Oppo, Vivo, Realme, dan sejenisnya, izinkan juga mulai otomatis dan jalan di latar belakang lewat setelan bawaan HP.

SHA-256 APK 1.1.0-uji2: `ac4e6355a9c3f841549eb4c247748dd296e965d40ab4dae9acf2e95afdbe1e35`

Ini masih versi 1.1.0 untuk diuji di HP, bukan rilis baru. Akhiran `-uji2` hanya supaya laporannya tidak tertukar dengan 1.1.0 yang lama. Bisa dipasang menimpa versi lama.

Hash itu dicetak ulang di setiap proses Actions. APK dari kode yang sama selalu menghasilkan hash yang sama.

## Urutan uji sebelum flash sale sungguhan

Belum satu pun langkah ini pernah dijalankan di HP fisik. Jangan pakai untuk barang incaran sebelum nomor 1–6 lulus di HP Anda.

1. **Pasang** dan selesaikan kartu "Sebelum dipakai". Lalu ketuk **Cek teks** di halaman checkout Shopee yang asli, tanpa memesan. Yang harus terbaca: `Checkout: "Buat Pesanan"` dan `Total: Rp…`. Kalau "Buat Pesanan" tidak terbaca, berhenti di sini. Ketuk **Cek teks** juga di halaman produk dengan penanda di tombol beli; kalau teks tombolnya berbeda, tambahkan di **Teks tombol beli**.
2. **Uji 20 kali** di layar uji presisi. Kalau p95 klik pertama di atas 15 ms, atau p99 jeda lebih dari dua kali setelan Anda, pakai jeda 50 ms.
3. **Penjaga harga.** Isi batas *di bawah* total barang murah berharga normal, lalu jalankan. Klik harus berhenti di halaman checkout dan panel harus merah.
4. **Kondisi ragu.** Saat klik berjalan di produk bervarian, tutup lembar varian lalu buka lagi. Klik harus ditahan lalu lanjut. Menyentuh layar bisa menghentikan klik; kalau begitu, pakai sakelar **Tiru alur beli** di layar uji.
5. **Layanan mati.** Saat klik berjalan, matikan layanan aksesibilitas. Klik harus berhenti dan Riwayat harus menulis "RUN GAGAL" dengan alasannya.
6. **Salin hasil** dan **Salin laporan**, lalu simpan. Isinya median, p95, p99, nilai terburuk, model HP, dan versi Android.
7. Coba satu barang flash sale murah. Untuk barang bervarian, lihat apakah ketukan pembuka hanya membuka lembar varian, bukan langsung checkout.
8. Baru barang yang benar-benar diincar.

## Memakai saat flash sale

1. Atur waktu, kecepatan, dan aturan berhenti. Dua hal wajib dijawab untuk tiap produk: **harga maksimum** dan **punya varian atau tidak**.
2. Ketuk **Buka panel di Shopee**, lalu buka halaman produknya. Kalau ada varian, pilih dulu warna dan ukurannya: aplikasi ini hanya mengetuk tombol beli.
3. Seret penanda merah ke tombol **Beli Sekarang**. Tombol "Ingatkan Saya" juga boleh: aplikasi menunggu sampai berubah jadi tombol beli.
4. Ketuk **Mulai** paling lambat 6 detik sebelum waktunya; lebih baik 2 menit supaya jam sempat disinkronkan ulang. Biarkan layar menyala dan jangan disentuh.
5. Saat halaman checkout terbuka, klik berhenti dan panel menampilkan totalnya. Panel merah berarti harganya melewati batas: jangan beli. Periksa juga variannya, lalu tekan **Buat Pesanan** sendiri.

### Jam flash sale atau waktu klik manual?

- **Jam flash sale** (bawaan): isi jam mulainya persis, misalnya `12:00:00.000`. Klik dimajukan setengah ping supaya permintaan tiba di server tepat pada jamnya.
- **Waktu klik manual**: klik pertama mendarat persis di waktu yang diisi, misalnya `11:59:59.858`. Dengan jeda 40 ms, klik jatuh di .858, .898, .938, .978, lalu 12:00:00.018. Klik sebelum pukul 12 bisa membuka halaman beli dengan harga normal.

### Mengisi harga maksimum

Isi **harga flash sale ditambah ongkir dan biaya layanan**, bukan harga yang tampil sekarang. Sebelum sesi mulai yang tampil masih harga normal, jadi batas "harga sekarang + 5%" justru meloloskan harga normal. Cara memeriksanya: **Cek teks** di halaman checkout sebelum sesi harus menulis "ditolak batas", bukan "LOLOS batas".

### Ketukan pembuka

Kalau Anda memilih **Punya varian**, satu ketukan dikirim 800 ms sebelum klik utama supaya lembar varian sudah terbuka saat jam mulai. Kalau **Tanpa varian**, ketukan itu tidak dikirim: ia akan membuka checkout sebelum sesi mulai, klik berhenti di sana, dan sesinya terlewat. Penjaga harga mencegah salah bayar, tapi tidak mengembalikan waktu yang hilang.

### Memperbarui dari versi lama

Setelan lama disesuaikan sekali: penjaga harga dinyalakan, dan jadwal seperti `11:59:59.858` menjadi `12:00:00.000` dalam mode Jam flash sale. Perubahannya ditampilkan di layar utama. Pilihan Anda sesudah itu tidak diubah lagi.

## Pengaman checkout

"Beli Sekarang" dan "Buat Pesanan" bisa berada di titik yang sama, jadi:

- Layar diperiksa di antara dua ketukan, dan klik berhenti begitu kata kunci checkout terlihat.
- Di halaman baru, ketukan hanya dilanjutkan kalau tombol beli terlihat. Halaman yang masih memuat tidak diketuk.
- Titik klik dipindah ke tombol beli baru yang selebar minimal 30% layar. Kalau ada beberapa, klik ditahan 400 ms, lalu yang terdekat dengan target terakhir dipakai dan dicatat di Riwayat. Di mode Pesanan dibuat pilihan seperti ini tidak ditebak.
- Kalau tidak ada tombol beli sama sekali, klik ditahan sampai tombolnya muncul. Penahanan ini sengaja tanpa batas waktu: saat dicoba melanjutkan setelah 400 ms, 15 dari 36 run di emulator menekan "Buat Pesanan" tanpa izin. Panel menampilkan lamanya dan alasannya, jadi Anda bisa mengambil alih.
- Kalau layarnya tidak bisa dibaca, klik ditahan sejak pembacaan pertama yang gagal. Setelah tiga kali berturut-turut selama satu detik, run dihentikan dan ditandai gagal.

Mode **Halaman checkout terbuka** (bawaan) tidak pernah sengaja menekan "Buat Pesanan": itu bagian Anda. Mode **Pesanan dibuat** terus mengetuk sampai pesanan jadi, termasuk menekan "Buat Pesanan". Mode ini wajib memakai harga maksimum: "Buat Pesanan" hanya ditekan kalau totalnya terbaca dan tidak melewati batas.

## Hasil audit

Setiap perubahan diuji otomatis dengan APK rilis di emulator Android 10, 14, dan 16. Rentang di bawah berasal dari ketiganya.

| | Hasil |
|---|---|
| Jam server | ±3,0–9,7 ms menurut NTP. **Dari Shopee sendiri hanya bisa dipastikan ±0,1 detik** |
| Klik pertama diterima dibanding jadwal, terhadap jam di atas (300 jadwal) | median 1,0–1,3 ms, p95 2,9–4,6 ms, p99 4,1–6,3 ms, terburuk 8,6 ms (22,1 ms di putaran lain) |
| Jeda 30 / 40 / 50 ms, rata-rata terukur | 30,1–30,5 / 40,0–40,1 / 50,0 ms |
| Jeda 30 / 40 / 50 ms, p95 | 33,6–34,6 / 41,9–43,1 / 53,8–55,6 ms |
| Jeda 30 / 40 / 50 ms, p99 | 38,8–47,0 / 44,5–49,4 / 57,9–60,2 ms |
| Klik terkirim yang hilang | 0 dari 9.842 |
| Batas 15 klik | tepat 15 |
| Alur beli tiruan (54 percobaan: tombol varian pindah, tetap, satu jendela, dengan ketukan pembuka) | selalu berhenti di checkout, 0 klik mengenai "Buat Pesanan" |
| Lembar varian tertutup lalu terbuka lagi saat klik berjalan (15 percobaan) | ditahan paling lama 1,2 detik, lalu lanjut sampai checkout; 0 klik mengenai "Buat Pesanan" |
| Dua tombol beli sekaligus (9 percobaan) | ditahan, lalu yang terdekat dipakai; 0 klik di tombol yang salah |
| Tombol berubah di halaman yang sama (15 percobaan) | paling banyak 1 klik tambahan, terjadi 1 kali (3 kali di putaran lain) |
| Sampai pesanan dibuat, total Rp1 di atas batas (9 percobaan) | 0 klik di "Buat Pesanan" |
| Sampai pesanan dibuat, total pas di batas (18 percobaan) | selalu ditekan, tepat 1 klik |
| "Ingatkan Saya" sampai 300 ms setelah jam mulai (9 percobaan) | 0 klik sebelum tombolnya berubah, klik pertama 26–71 ms sesudahnya |
| Klik pertama setelah ketukan pembuka (15 percobaan) | median 1,4 ms, terburuk 12,9 ms (135,7 ms di putaran lain) |
| Layar tidak terbaca saat klik berjalan | paling banyak 1 klik lagi, lalu "RUN GAGAL" setelah 1,0 detik |
| Layanan dimatikan saat klik berjalan (9 percobaan) | berhenti, "RUN GAGAL" beserta alasannya di Riwayat |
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
