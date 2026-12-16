# Bot Stockity

Aplikasi Android berbasis Kotlin untuk panel mengambang, pembacaan nama market/payout melalui Android AccessibilityService, dan tangkapan layar yang diminta secara manual.

## Pembacaan market dan payout

Android AccessibilityService membaca teks dan content description dari jendela aktif dengan interval pembacaan ringan sekitar 1,5 detik. Data yang dikenali otomatis hanya nama market dan payout. Pembacaan ini bukan analisis trading.

Fitur hanya dapat membaca nama market dan payout jika Stockity menampilkannya sebagai node teks yang dapat diakses. Teks yang digambar sebagai canvas/gambar tidak dapat dibaca dengan metode ini. Deteksi paket browser bersifat perkiraan dan tidak memverifikasi URL tab aktif. Umur candle yang ditampilkan merupakan perkiraan berdasarkan pergantian menit pada jam perangkat, bukan waktu candle server yang terverifikasi.

## Tangkapan layar melalui Accessibility

Tombol **SCAN** meminta Android AccessibilityService mengambil tangkapan layar melalui API screenshot aksesibilitas (Android 11/API 30 atau lebih baru). Panel dilepas sementara agar tidak menutupi layar yang ditangkap, lalu dipasang kembali.

Kartu **HASIL TANGKAPAN** menampilkan hasil operasi yang benar-benar diterima:
- **OK** beserta lebar × tinggi bitmap dalam piksel dan thumbnail jika bitmap berhasil diterima.
- **GAGAL** beserta alasan spesifik jika API screenshot menolak atau gagal mengambil/menyediakan bitmap.
- Sebelum ada hasil, kartu menampilkan **Belum ada tangkapan**.

SCAN saat ini hanya melakukan permintaan tangkapan layar. Tombol ini **tidak menjalankan analisis trading**, tidak menghasilkan sinyal, dan tidak memproses candle atau indikator.

## Izin dan pengaturan awal

1. Pasang APK.
2. Buka Bot Stockity, lalu aktifkan izin overlay agar panel dapat tampil di atas aplikasi lain.
3. Buka Pengaturan Accessibility dan aktifkan layanan Pembaca Market.
4. Kembali ke aplikasi dan tekan TAMPILKAN PANEL MENGAMBANG.
5. Buka Stockity dan periksa apakah nama market serta payout terbaca.
6. Tekan **SCAN** hanya ketika ingin meminta tangkapan layar. Periksa status dan ukuran bitmap pada kartu HASIL TANGKAPAN.

Tangkapan layar memerlukan layanan aksesibilitas yang aktif dan Android 11/API 30 atau lebih baru. Aplikasi lain atau jendela aman (secure window) dapat menolak tangkapan. Untuk pembaruan dari dalam aplikasi, Android juga meminta izin pemasangan aplikasi tidak dikenal. APK tidak dipasang secara diam-diam.

## Pembaruan otomatis

Aplikasi memeriksa GitHub Releases saat dibuka. Jika tersedia versi lebih baru, aplikasi menawarkan pengunduhan APK. Setelah selesai diunduh, Android meminta konfirmasi pemasangan. Tombol CEK PEMBARUAN juga tersedia.

## Penandatanganan APK

Pembaruan di atas instalasi yang sudah ada harus menggunakan signing key yang sama. Simpan keystore dan kata sandinya dengan aman. Jangan mengunggah keystore ke chat atau melakukan commit ke repository. Jika signing key hilang atau diganti, Android tidak akan menerima APK baru sebagai pembaruan langsung untuk aplikasi yang sudah terpasang.

Repository Actions menggunakan secrets penandatanganan yang sudah dikonfigurasi. Pertahankan nilai dan alias yang sesuai dengan keystore aktif. Jangan menghapus atau mengganti secrets tersebut untuk pekerjaan biasa.

## Rilis versi baru

Buat GitHub Release dengan tag versi, misalnya `v0.1.1`, dengan target branch `main`. Workflow Android akan membangun APK bertanda tangan dan melampirkannya ke release. Aplikasi memeriksa release terbaru saat dibuka.

Workflow: `.github/workflows/android.yml`.

## Build dan pengujian

Buka repository melalui Android Studio, pasang Android SDK API 35, lalu pilih Build → Build APK(s). Build juga dapat dijalankan melalui GitHub Actions.

- [ ] Aplikasi terbuka dan menampilkan nomor versi.
- [ ] Panel mengambang muncul setelah izin overlay diberikan.
- [ ] Tombol perkecil dan tutup berfungsi.
- [ ] Enam faktor menampilkan **Belum dipindai** sebelum SCAN.
- [ ] SCAN meminta tangkapan layar melalui AccessibilityService, bukan analisis trading.
- [ ] Kartu HASIL TANGKAPAN menampilkan status, ukuran bitmap, dan thumbnail hanya untuk hasil nyata.
- [ ] Izin Accessibility dapat diaktifkan.
- [ ] Saat Stockity terbuka, periksa pembacaan market dan payout.
- [ ] Uji tangkapan pada perangkat Android 11/API 30+ dan periksa alasan jika layar menolak screenshot.
- [ ] Periksa GitHub Release terbaru dan konfirmasi pemasangan Android.

## Cakupan saat ini

Cakupan aplikasi adalah panel, pembacaan nama market/payout, dan tangkapan layar manual melalui AccessibilityService. Analisis trading, scoring, deteksi candle, logika sinyal BUY/SELL, analisis otomatis, siklus M5, cooldown, dan Uji Mode tidak termasuk dalam cakupan saat ini.
