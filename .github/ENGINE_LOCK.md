# ENGINE LOCK — Bot Stockity

**Status: LOCKED**

Dokumen ini melindungi mesin pemrosesan dan pengambilan keputusan Bot Stockity. Ini adalah aturan repository, bukan fitur/menu di APK.

## Cakupan yang dilindungi

1. **Alur SCAN** — urutan pemanggilan proses, orkestrasi analisis, dan hubungan antar-tahap.
2. **Analisis pasar** — pemrosesan data pasar dan pembentukan hasil analisis.
3. **Pipeline Stage 5B / 5C / Stage 6** — tahapan analisis dan penerusan hasil antartahap.
4. **Deteksi dan validasi candle** — deteksi candle yang dipakai engine serta validasi data waktunya.
5. **Pembentukan sinyal** — aturan yang menghasilkan BUY, SELL, atau WAIT.
6. **Eksekusi/otomasi terkait sinyal** — penghubung keputusan engine ke layanan otomasi aplikasi.

## Aturan saat LOCKED

- Dilarang mengubah alur, urutan, kondisi, percabangan, parameter, atau perilaku engine.
- Dilarang mengubah hasil keputusan BUY / SELL / WAIT, termasuk kondisi kapan sinyal diterbitkan atau ditahan, kecuali parameter selisih minimum BUY/SELL yang secara eksplisit diizinkan pengguna.
- Dilarang mengubah faktor, rumus, formula, bobot, skor, threshold lain, filter, atau aturan validasi yang memengaruhi keputusan. Satu-satunya pengecualian pada pekerjaan ini adalah parameter runtime selisih minimum BUY/SELL (default tetap 15 poin; rentang UI 1–50) yang boleh diatur pengguna.
- Dilarang mengubah cara data diteruskan antar-tahap jika dapat mengubah hasil analisis atau keputusan.
- Dilarang melakukan refactor, optimasi, atau pembersihan kode pada area terlindungi jika berpotensi mengubah perilaku.
- Perubahan UI, logging, atau statistik tidak boleh mengubah input, urutan, timing, maupun output keputusan engine.
- Jangan menganggap perubahan yang tampak kecil otomatis aman. Periksa diff dan dampaknya terhadap jalur keputusan.

## Perbaikan bug

ENGINE LOCK bukan larangan memperbaiki bug. Perbaikan boleh diusulkan melalui PR terpisah dengan seluruh ketentuan berikut:
- Pengguna memberi izin eksplisit untuk perubahan engine yang ruang lingkupnya disebutkan.
- Judul PR memuat **[ENGINE-UNLOCKED]**.
- PR menjelaskan bug, jalur kode yang disentuh, perilaku sebelum/sesudah, dan alasan perubahan.
- Perubahan dibatasi pada bug yang disetujui; tidak boleh sekaligus mengubah formula, bobot, faktor, threshold, atau keputusan lain di luar ruang lingkup izin.
- Tes relevan ditambahkan/diperbarui dan dijalankan.
- Hasil build dan tes dilaporkan apa adanya.
- Setelah perbaikan disetujui, status tetap LOCKED. Penanda PR bukan izin permanen.

## File engine yang dijaga CI

Daftar awal berdasarkan struktur repository saat lock dibuat:
- `app/src/main/java/com/trades84/botstockity/CandleDetector.kt`
- `app/src/main/java/com/trades84/botstockity/MarketAnalysis.kt`
- `app/src/main/java/com/trades84/botstockity/MarketParser.kt`
- `app/src/main/java/com/trades84/botstockity/Stage5BAnalysis.kt`
- `app/src/main/java/com/trades84/botstockity/Stage5CAnalysis.kt`
- `app/src/main/java/com/trades84/botstockity/Stage6Engine.kt`
- `app/src/main/java/com/trades84/botstockity/StockityAccessibilityService.kt`
- `app/src/main/java/com/trades84/botstockity/OverlayService.kt` — file campuran UI/layanan; perubahan apa pun perlu pemeriksaan khusus agar engine maupun UI tidak ikut berubah tanpa izin masing-masing.

File test engine juga dijaga:
- `app/src/test/java/com/trades84/botstockity/MarketAnalysisTest.kt`
- `app/src/test/java/com/trades84/botstockity/Stage5BAnalysisTest.kt`
- `app/src/test/java/com/trades84/botstockity/CandleAgeClockTest.kt`

Daftar ini harus ditinjau jika struktur atau nama file berubah. Penjagaan berbasis path tidak dapat menggantikan code review; perubahan pada file campuran harus diperiksa per bagian.

## Prosedur buka/tutup

- Perintah **BUKA ENGINE LOCK** hanya berlaku untuk bug atau perubahan engine yang disebutkan secara eksplisit oleh pengguna.
- Izin tidak mencakup perubahan faktor, rumus, formula, bobot, skor, threshold lain, atau keputusan lain. Pengecualian terbatas hanya berlaku pada parameter runtime selisih minimum BUY/SELL yang secara eksplisit diminta pengguna; default 15 poin dan syarat lain tetap.
- PR yang menyentuh file terlindungi wajib memuat **[ENGINE-UNLOCKED]** pada judul. CI akan menolak PR tanpa penanda.
- Penanda hanya membuka pemeriksaan otomatis untuk PR tersebut; bukan bukti persetujuan. Persetujuan pengguna dan review manual tetap wajib.
- Setelah perubahan yang disetujui selesai, ENGINE LOCK tetap aktif.

## Checklist setiap PR

- [ ] Tujuan dan batas perubahan dinyatakan jelas.
- [ ] Tidak mengubah formula, bobot, faktor, skor, threshold, filter, atau aturan keputusan.
- [ ] Tidak mengubah urutan dan alur SCAN di luar izin.
- [ ] Perubahan parameter selisih minimum BUY/SELL hanya dalam rentang yang disetujui; seluruh syarat keputusan lain tetap.
- [ ] Tidak mengubah hasil BUY / SELL / WAIT di luar izin.
- [ ] Diff seluruh file terlindungi diperiksa.
- [ ] Tes relevan lulus; build dilaporkan apa adanya.
- [ ] ENGINE LOCK tetap aktif setelah PR.
