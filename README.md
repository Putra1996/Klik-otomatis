# Klik Otomatis

Aplikasi Android untuk mengetuk satu tombol secara otomatis pada waktu yang ditentukan sampai milidetik, mengikuti jam server Shopee. Tanpa iklan, tanpa akun, tanpa pelacakan. Android 8.0 ke atas.

Ini aplikasi baru yang ditulis dari nol, bukan aplikasi Play Store yang diubah dan bukan fork Klick'r. © 2026 Pura Hutama Putra, lihat [LICENSE](LICENSE). Komponen pihak ketiga ada di [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

## Fitur

- **Waktu mulai** `tanggal || jam:menit:detik.milidetik` dalam WIB, misalnya `31-12-2026 || 11:59:59.858`.
- **Jam server Shopee**, dipertajam dengan NTP. Jam HP yang meleset tidak berpengaruh.
- **Kecepatan klik** 20–1000 ms. Pilihan cepat 30, 40, 50, dan 100 ms.
- **Berhenti otomatis** di aturan yang terpenuhi lebih dulu: durasi, jumlah klik, atau produk ter-checkout.
- **Mengikuti tombol beli** kalau letaknya pindah di lembar pilihan varian.
- **Penjaga harga**, menyala sejak awal: total di halaman checkout dibaca dan dibandingkan dengan batas Anda. **Mulai** menolak jalan sampai batasnya diisi, dan batas yang tidak di bawah harga sekarang tidak disimpan.
- **Rem lain**: tombol STOP, tombol volume (hanya saat klik berjalan), menyentuh layar, pindah aplikasi, layar mati, dan batas pengaman 30 detik.
- **Pengawas**: notifikasi berbunyi kalau Android menghentikan layanan saat jadwal terpasang. Run yang terputus dicatat "RUN GAGAL" di Riwayat beserta alasannya.
- **Uji presisi** di HP sendiri, sekali atau 20 kali, termasuk tiruan alur beli sampai halaman checkout.

## Memasang

1. Buka tab **Actions** di GitHub, pilih proses terbaru yang hijau, lalu unduh `KlikOtomatis-apk`. Isinya file zip berisi `app-release.apk`.
2. Pasang APK-nya. Kalau Play Protect bertanya, pilih "Detail lainnya", lalu "Tetap instal".
3. Buka aplikasi dan ikuti kartu **Sebelum dipakai**: layanan aksesibilitas, penghematan baterai, dan notifikasi.
4. Di Android 13 ke atas pilihan aksesibilitas bisa terkunci. Buka Info aplikasi, ketuk ⋮, lalu "Izinkan setelan terbatas".

Di HP Xiaomi, Oppo, Vivo, Realme, dan sejenisnya, izinkan juga mulai otomatis dan jalan di latar belakang lewat setelan bawaan HP.

| Versi | Kode versi | Commit | SHA-256 APK |
|---|---|---|---|
| **1.1.0-uji3** | 102 | `39d16e9` | `39871a834b94e4bb834a71b7e35e9932cdf32705f75b67f33a05342d5c76a330` |
| 1.1.0-uji2 | 2 | `66fc837` | `ac4e6355a9c3f841549eb4c247748dd296e965d40ab4dae9acf2e95afdbe1e35` |
| 1.1.0 | 2 | `d61411e` | `e6dd0d15deaf46f04f4964dad90117e71bf9cebee7448d0bcc9b97241d5a0546` |

Kartu **Tentang** di bagian bawah layar utama menampilkan versi, kode versi, dan SHA-256 APK yang benar-benar terpasang. Cocokkan dengan tabel ini. Versi baru bisa dipasang menimpa versi lama.

Hash itu dicetak ulang di setiap proses Actions. APK dari kode yang sama selalu menghasilkan hash yang sama, jadi commit yang hanya mengubah README tidak mengubah hash.

## Urutan uji sebelum flash sale sungguhan

Belum satu pun langkah ini pernah dijalankan di HP fisik. Jangan pakai untuk barang incaran sebelum nomor 1–6 lulus di HP Anda.

1. **Pasang** dan selesaikan kartu "Sebelum dipakai". Lalu ketuk **Cek teks** di halaman checkout Shopee yang asli, tanpa memesan. Yang harus terbaca: `Checkout: "Buat Pesanan"` dan `Total: Rp…`. Kalau "Buat Pesanan" tidak terbaca, berhenti di sini. Ketuk **Cek teks** juga di halaman produk dengan penanda di tombol beli; kalau teks tombolnya berbeda, tambahkan di **Teks tombol beli**.
2. **Uji 20 kali** di layar uji presisi. Kalau p95 klik pertama di atas 15 ms, atau p99 jeda lebih dari dua kali setelan Anda, pakai jeda 50 ms.
3. **Penjaga harga.** Isi batas *di bawah* total barang murah berharga normal, lalu jalankan. Klik harus berhenti di halaman checkout dan panel harus merah.
4. **Kondisi ragu.** Saat klik berjalan di produk bervarian, tutup lembar varian lalu buka lagi. Klik harus ditahan lalu lanjut. Menyentuh layar bisa menghentikan klik; kalau begitu, pakai sakelar **Tiru alur beli** di layar uji.
5. **Layanan mati.** Saat klik berjalan, matikan layanan aksesibilitas. Klik harus berhenti dan Riwayat harus menulis "RUN GAGAL" dengan alasannya.
6. **Salin hasil** dan **Salin laporan**, lalu simpan. Isinya median, p95, p99, nilai terburuk, model HP, versi Android, hash APK, dan hasil **Cek teks** terakhir, juga kalau hasilnya "tidak terbaca".
7. Coba satu barang flash sale murah. Untuk barang bervarian, lihat apakah ketukan pembuka hanya membuka lembar varian, bukan langsung checkout.
8. Baru barang yang benar-benar diincar.

## Memakai saat flash sale

1. Atur waktu, kecepatan, dan aturan berhenti. Dua hal wajib dijawab untuk tiap produk: **harga maksimum** dan **punya varian atau tidak**.
2. Nyalakan HP jauh sebelumnya, bukan sesaat sebelum sesi. Ketuk **Buka panel di Shopee**, lalu buka halaman produknya. Kalau ada varian, pilih dulu warna dan ukurannya: aplikasi ini hanya mengetuk tombol beli.
3. Seret penanda merah ke tombol **Beli Sekarang**. Tombol "Ingatkan Saya" juga boleh: aplikasi menunggu sampai berubah jadi tombol beli.
4. Ketuk **Mulai** paling lambat 6 detik sebelum waktunya; lebih baik 2 menit supaya jam sempat disinkronkan ulang. Biarkan layar menyala dan jangan disentuh.
5. Saat halaman checkout terbuka, klik berhenti dan panel menampilkan totalnya. Panel merah berarti harganya melewati batas: jangan beli. Periksa juga variannya, lalu tekan **Buat Pesanan** sendiri.

### Jam flash sale atau waktu klik manual?

- **Jam flash sale** (bawaan): isi jam mulainya persis, misalnya `12:00:00.000`. Klik dimajukan setengah ping supaya permintaan tiba di server tepat pada jamnya.
- **Waktu klik manual**: klik pertama mendarat persis di waktu yang diisi, misalnya `11:59:59.858`. Dengan jeda 40 ms, klik jatuh di .858, .898, .938, .978, lalu 12:00:00.018. Klik sebelum pukul 12 bisa membuka halaman beli dengan harga normal.

### Mengisi harga maksimum

Isi **harga flash sale ditambah ongkir dan biaya layanan**, bukan harga yang tampil sekarang. Sebelum sesi mulai yang tampil masih harga normal, jadi batas "harga sekarang + 5%" justru meloloskan harga normal.

Aplikasi bisa memeriksanya untuk Anda. Di Shopee, seret penanda lalu ketuk **Cek teks**:

- **Di daftar flash sale**, penanda di tombol "Ingatkan Saya": harga sesi terbaca, dan tombol **Isi harga sesi** muncul di bawah kolom harga. Tambahkan sendiri ongkirnya. Kalau Shopee menyamarkan harganya (misalnya "Rp?9.000"), panel menulis "disamarkan".
- **Di halaman produk**, penanda di tombol beli: harga sekarang terbaca dan tampil di bawah kolom harga. Batas yang sama atau lebih tinggi tidak disimpan.
- **Di halaman checkout**, tanpa memesan: total pada harga normal terbaca dan menggantikan harga produk sebagai pembanding. Ini yang paling tepat, karena batasnya juga berlaku untuk total. Perlu kalau diskonnya lebih kecil daripada ongkir.

**Mulai** membaca harga di halaman produk sekali lagi. Kalau batasnya tidak di bawah harga itu, Anda diminta mengetuk Mulai sekali lagi untuk memastikan. Di mode Pesanan dibuat, Mulai menolak. Bacaan berlaku dua jam; ketuk **Produk lain** untuk menghapusnya.

### Ketukan pembuka

Kalau Anda memilih **Punya varian**, satu ketukan dikirim 800 ms sebelum klik utama supaya lembar varian sudah terbuka saat jam mulai. Kalau **Tanpa varian**, ketukan itu tidak dikirim: ia akan membuka checkout sebelum sesi mulai, klik berhenti di sana, dan sesinya terlewat. Penjaga harga mencegah salah bayar, tapi tidak mengembalikan waktu yang hilang.

### Memperbarui dari versi lama

Setelan lama disesuaikan sekali: penjaga harga dinyalakan, dan jadwal seperti `11:59:59.858` menjadi `12:00:00.000` dalam mode Jam flash sale. Perubahannya ditampilkan di layar utama. Pilihan Anda sesudah itu tidak diubah lagi.

## Pengaman checkout

"Beli Sekarang" dan "Buat Pesanan" bisa berada di titik yang sama, jadi:

- Ketukan berikutnya baru dikirim setelah layar diperiksa ulang *sesudah* ketukan sebelumnya, dan klik berhenti begitu kata kunci checkout terlihat. Kalau aplikasinya lama menjawab, klik ikut melambat: ia mungkin sedang membuka halaman baru.
- Di halaman baru, ketukan hanya dilanjutkan kalau tombol beli terlihat. Halaman yang masih memuat tidak diketuk.
- Titik klik dipindah ke tombol beli baru yang selebar minimal 30% layar. Kalau ada beberapa, klik ditahan 400 ms, lalu yang terdekat dengan target terakhir dipakai dan dicatat di Riwayat. Di mode Pesanan dibuat pilihan seperti ini tidak ditebak.
- Kalau tidak ada tombol beli sama sekali, klik ditahan sampai tombolnya muncul, paling lama sampai batas durasi (bawaan 5 detik), lalu dicatat "RUN GAGAL". Saat dicoba melanjutkan setelah 400 ms, 15 dari 36 run di emulator menekan "Buat Pesanan" tanpa izin.
- Kalau setelah 0,8 detik layar menampilkan captcha, halaman masuk, atau gangguan jaringan, run langsung dihentikan sebagai "RUN GAGAL" dengan tulisan yang terlihat. Halaman lain tidak dihentikan secepat itu, karena checkout yang lambat dimuat juga belum punya tombol.
- Setelah klik berhenti di checkout, layar masih dipantau 5 detik. Kalau pesanan ternyata jadi dan totalnya melewati batas atau tidak terbaca, spanduk merah "PESANAN SUDAH DIBUAT — CEK HARGA" muncul di panel, layar utama, dan Riwayat.
- Kalau layarnya tidak bisa dibaca, klik ditahan sejak pembacaan pertama yang gagal. Setelah tiga kali berturut-turut selama satu detik, run dihentikan dan ditandai gagal.

Mode **Halaman checkout terbuka** (bawaan) tidak pernah sengaja menekan "Buat Pesanan": itu bagian Anda. Mode **Pesanan dibuat** terus mengetuk sampai pesanan jadi, termasuk menekan "Buat Pesanan". Mode ini wajib memakai harga maksimum: "Buat Pesanan" hanya ditekan kalau totalnya terbaca dan tidak melewati batas.

## Hasil audit

Setiap perubahan diuji otomatis dengan APK rilis di emulator Android 10, 14, dan 16. Rentang di bawah berasal dari ketiganya.

| | Hasil |
|---|---|
| Jam server | ±3,2–4,3 ms menurut NTP. **Dari Shopee sendiri hanya bisa dipastikan ±0,1 detik** |
| Klik pertama diterima dibanding jadwal, terhadap jam di atas (300 jadwal) | median 0,6–1,0 ms, p95 2,2–4,1 ms, p99 3,4–5,4 ms, terburuk 6,7 ms (22,1 ms di putaran lain; sistem yang baru menyala lebih buruk, lihat Batasannya) |
| Jeda 30 / 40 / 50 ms, rata-rata terukur | 30,0–30,2 / 40,0–40,1 / 50,0–50,1 ms |
| Jeda 30 / 40 / 50 ms, p95 | 32,4–33,2 / 42,0–44,7 / 51,9–54,7 ms |
| Jeda 30 / 40 / 50 ms, p99 | 36,0–37,1 / 44,8–49,0 / 55,2–61,1 ms |
| Jeda terlama dalam 100 jadwal | 59–91 ms (338 ms di putaran lain) |
| Jeda 40 ms saat aplikasinya 75% / 83% sibuk, rata-rata terukur | 42 / 53 ms |
| Klik terkirim yang hilang | 0 dari 9.849 (1 di putaran lain) |
| Batas 15 klik | tepat 15 |
| Alur beli tiruan (54 percobaan: tombol varian pindah, tetap, satu jendela, dengan ketukan pembuka) | selalu berhenti di checkout, 0 klik mengenai "Buat Pesanan" |
| Lembar varian tertutup lalu terbuka lagi saat klik berjalan (15 percobaan) | ditahan paling lama 0,8 detik (1,2 detik di putaran lain), lalu lanjut sampai checkout; 0 klik mengenai "Buat Pesanan" |
| Dua tombol beli sekaligus (9 percobaan) | ditahan, lalu yang terdekat dipakai; 0 klik di tombol yang salah |
| Halaman "Pemeriksaan Keamanan" muncul saat klik berjalan, sesudah aplikasi sibuk 0–100 ms (24 percobaan) | 0 klik di halaman itu, "RUN GAGAL" setelah 0,9–1,1 detik |
| Checkout langsung muncul dengan "Buat Pesanan" aktif, sesudah aplikasi sibuk 0–100 ms (24 percobaan) | 0 klik mengenai "Buat Pesanan" |
| Checkout yang baru muncul setelah 2,5 detik (9 percobaan) | ditunggu, total terbaca, 0 klik mengenai "Buat Pesanan" |
| Tombol berubah di halaman yang sama (15 percobaan) | 0 klik mengenai "Buat Pesanan" |
| Pesanan jadi 0,6 detik setelah klik berhenti, total di atas batas (3 percobaan) | spanduk merah di panel, layar utama, dan Riwayat |
| Batas Rp95.000 untuk barang Rp90.000 dengan total normal Rp99.000 (3 percobaan) | tidak disimpan; diterima setelah total checkout terbaca |
| Sampai pesanan dibuat, total Rp1 di atas batas (9 percobaan) | 0 klik di "Buat Pesanan" |
| Sampai pesanan dibuat, total pas di batas (18 percobaan) | selalu ditekan, tepat 1 klik |
| "Ingatkan Saya" sampai 300 ms setelah jam mulai (9 percobaan) | 0 klik sebelum tombolnya berubah, klik pertama 27–52 ms sesudahnya |
| Klik pertama setelah ketukan pembuka (15 percobaan) | median 1,3 ms, terburuk 44,2 ms (135,7 ms di putaran lain) |
| Layar tidak terbaca saat klik berjalan | paling banyak 1 klik lagi, lalu "RUN GAGAL" setelah 1,0 detik |
| Layanan dimatikan saat klik berjalan (9 percobaan) | berhenti, "RUN GAGAL" beserta alasannya di Riwayat |
| Tombol volume, pindah aplikasi, halaman baru di aplikasi lain | berhenti |
| Layanan dimatikan saat menunggu | notifikasi muncul; alarm cadangan setelah 30 detik |

Tiga baris tentang halaman dan tombol yang berubah juga dibandingkan langsung dengan cara 1.1.0-uji2, yang mengirim ketukan lagi setelah 40 ms walaupun layar belum menjawab. Masing-masing 288 percobaan:

| | 1.1.0-uji2 | 1.1.0-uji3 |
|---|---|---|
| Ada ketukan yang dikirim saat halaman keamanan sedang dibuka | di 238 percobaan | 0 |
| Ada ketukan yang dikirim saat lembar varian atau checkout sedang dibuka | di 241 percobaan | 0 |
| Tombol berubah di halaman yang sama, "Buat Pesanan" tertekan | di 35 percobaan, semuanya Android 10 | 0 |

Ketukan seperti itu hampir selalu masih mendarat di halaman lama. Di putaran lain, 1 dari 200 mendarat di halaman keamanan yang baru muncul. Harganya: di Android 10, jeda di atas 100 ms naik dari 0,2% menjadi 0,7% dari semua jeda, dan rata-ratanya dari 41,0 menjadi 41,3 ms.

Ulangi dengan membuka catatan proses di tab Actions.

## Batasannya

- Audit berjalan di emulator dengan aplikasi tiruan. Belum diuji di HP fisik atau di aplikasi Shopee yang sebenarnya.
- Server Shopee hanya mengirim jam dalam detik bulat. Dari situ jamnya bisa dipastikan sampai kira-kira ±0,1 detik; ketelitian beberapa milidetik datang dari NTP, dengan anggapan server Shopee juga mengikuti jam standar.
- HP yang baru dinyalakan belum bisa diandalkan. Dari 1.800 jadwal di Android 10, tiga klik pertama hilang dan penggantinya baru masuk 0,2–0,6 detik kemudian. Ketiganya terjadi sekitar dua menit setelah emulator menyala. Sesudah pemanasan, yang terburuk 18 ms. Jangan memulai ulang HP menjelang flash sale.
- Presisi berlaku sampai klik diterima aplikasi. Setelah itu ada jaringan, antrean server, dan stok, jadi tidak ada jaminan dapat barang.
- Satu ketukan masih mungkin mengenai "Buat Pesanan" kalau layar diperiksa tepat sebelum aplikasinya sempat memproses ketukan terakhir. Di emulator ini tidak terjadi dalam 864 percobaan dengan cara sekarang; di HP Anda belum diketahui. Ini berlaku juga untuk harga maksimum.
- Total harga dibaca dari teks di layar. Kalau ada beberapa angka di baris total, yang terbesar dipakai. Kalau tidak terbaca, panel mengatakannya.
- Sejak Android 14 aplikasi bisa menyembunyikan tombol sensitif dari layanan aksesibilitas. Kalau Shopee melakukannya, checkout tidak terdeteksi: klik tetap ditahan di halaman baru, tapi baru berakhir di batas durasi.
- Pengawas tidak bisa memberi tahu kalau HP menutup paksa aplikasi (force stop), karena Android ikut menghapus alarmnya. Peringatannya baru muncul saat layanan hidup lagi.
- Captcha, halaman masuk, dan gangguan jaringan hanya dikenali dari tulisannya, dan tulisan itu belum dicocokkan dengan aplikasi Shopee yang sekarang. Aplikasi ini berhenti di sana; menyelesaikannya tetap tugas Anda.
- Harga produk dan harga sesi dibaca dengan tebakan (teks harga terbesar di halaman, dan harga terkecil di kartu). Bandingkan dengan yang Anda lihat sebelum memakainya.
- Pembatasan akun tidak ditangani. Periksa aturan Shopee tentang alat otomatis sebelum memakainya.

## Mengembangkan

```
./gradlew :app:testReleaseUnitTest :app:assembleRelease
```

Logika waktu dan klik ada di `app/src/main/java/id/klikotomatis/core` tanpa ketergantungan Android. Audit di perangkat ada di `AuditTest.kt` dan dijalankan `.github/scripts/audit.sh`.

`app/sideload.p12` adalah kunci tanda tangan tetap supaya pembaruan bisa dipasang menimpa versi lama. Kunci dan sandinya ada di repo publik ini, jadi siapa pun bisa membuat APK bertanda tangan sama. Pasang APK hanya dari repo Anda sendiri, dan jangan pakai kunci ini untuk Play Store.
