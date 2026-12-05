# Bot Stockity

Aplikasi Android berbasis Kotlin untuk panel mengambang dan pembacaan teks market serta payout.

## Pembacaan market
Aplikasi menggunakan Android AccessibilityService untuk membaca teks dan content description dari jendela aktif dengan interval pembacaan ringan sekitar 1,5 detik. Pembacaan ini tidak menggunakan screenshot, OCR, ekstraksi grafik/candle, atau data harga historis.

Fitur hanya dapat membaca nama market dan payout jika aplikasi Stockity menampilkannya sebagai node teks yang dapat diakses. Teks yang digambar sebagai canvas/gambar tidak dapat dibaca dengan metode ini. Deteksi paket browser bersifat perkiraan dan tidak memverifikasi URL tab aktif. Umur candle yang ditampilkan merupakan perkiraan berdasarkan pergantian menit pada jam perangkat, bukan waktu candle server yang terverifikasi.

## Izin dan pengaturan awal
1. Pasang APK.
2. Buka Bot Stockity, lalu aktifkan izin overlay agar panel dapat tampil di atas aplikasi lain.
3. Buka Pengaturan Accessibility dan aktifkan layanan Pembaca Market.
4. Kembali ke aplikasi dan tekan TAMPILKAN PANEL MENGAMBANG.
5. Buka Stockity dan periksa apakah nama market serta payout terbaca.

Untuk pembaruan dari dalam aplikasi, Android juga meminta izin pemasangan aplikasi tidak dikenal. Aplikasi akan membuka konfirmasi pemasangan sistem Android; APK tidak dipasang secara diam-diam.

## Pembaruan otomatis
Aplikasi memeriksa GitHub Releases saat dibuka. Jika tersedia versi lebih baru, aplikasi menawarkan pengunduhan APK. Setelah selesai diunduh, Android meminta konfirmasi pemasangan. Tombol CEK PEMBARUAN juga tersedia.

## Penandatanganan APK
Pembaruan di atas instalasi yang sudah ada harus menggunakan signing key yang sama. Simpan keystore dan kata sandinya dengan aman. Jangan mengunggah keystore ke chat atau melakukan commit ke repository. Jika signing key hilang atau diganti, Android tidak akan menerima APK baru sebagai pembaruan langsung untuk aplikasi yang sudah terpasang.

Repository Actions menggunakan secrets penandatanganan yang sudah dikonfigurasi. Pertahankan nilai dan alias yang sesuai dengan keystore aktif.

## Rilis versi baru
Buat GitHub Release dengan tag versi, misalnya `v0.1.1`, dengan target branch `main`. Workflow Android akan membangun APK bertanda tangan dan melampirkannya ke release. Aplikasi memeriksa release terbaru saat dibuka.

Workflow: `.github/workflows/android.yml`.

## Build dan pengujian
Buka repository melalui Android Studio (Giraffe atau lebih baru), pasang Android SDK API 35, lalu pilih Build → Build APK(s). Build juga dapat dijalankan melalui GitHub Actions.

- [ ] Aplikasi terbuka dan menampilkan nomor versi.
- [ ] Panel mengambang muncul setelah izin overlay diberikan.
- [ ] Tombol perkecil dan tutup berfungsi.
- [ ] Enam faktor tetap menampilkan status awal sebelum pemindaian.
- [ ] Tombol SCAN menampilkan status mulai dan kembali menunggu; fitur ini belum menjalankan analisis.
- [ ] Izin Accessibility dapat diaktifkan.
- [ ] Saat Stockity terbuka, periksa pembacaan market dan payout.
- [ ] Saat aplikasi lain terbuka, periksa pesan status paket.
- [ ] Periksa GitHub Release terbaru dan konfirmasi pemasangan Android.

## Cakupan saat ini
Cakupan aplikasi adalah panel dan pembacaan teks market/payout. Penilaian faktor, deteksi candle, logika sinyal BUY/SELL, analisis otomatis, siklus M5, dan cooldown belum termasuk.
