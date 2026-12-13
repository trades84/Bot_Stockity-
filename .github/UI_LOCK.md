# UI LOCK — Bot Stockity

**Status awal: LOCKED**

Dokumen ini adalah aturan kerja resmi untuk menjaga tampilan aplikasi tetap konsisten. Lock berlaku untuk tiga area:
1. **Mini Panel** — panel mengambang/compact.
2. **Full Screen** — layar utama/dashboard.
3. **Semua Dialog** — termasuk dialog faktor, market filter, sinyal, statistik, dan pengaturan.

## Aturan mutlak

Saat status **LOCKED**:
- Jangan mengubah layout, ukuran, posisi, warna, tipografi, animasi, ikon, navigasi, komponen, teks, maupun perilaku interaksi UI yang sudah disetujui.
- Jangan mengubah UI sebagai efek samping pekerjaan pada engine, parser, sinkronisasi data, atau perbaikan bug.
- Perubahan data yang ditampilkan boleh dilakukan hanya jika memang diperlukan untuk memperbaiki sumber/akurasi data; bentuk dan susunan UI tetap.
- Perubahan pada file campuran UI + logika harus diperiksa per bagian. Jangan menganggap perubahan file campuran otomatis aman.

## Area yang tidak boleh berubah tanpa izin terpisah

Lock UI **tidak memberi izin** untuk mengubah:
- Faktor indikator atau daftar faktor.
- Rumus, formula, bobot, skor, threshold, parameter, atau aturan penilaian.
- Keputusan BUY / SELL / WAIT dan logika pemilihan sinyal.
- Urutan SCAN, filter pasar, validasi candle, timeframe, atau aturan eksekusi.
- Logika trading/engine dan hasil keputusan.

Hal-hal tersebut tetap **beku** selama pekerjaan UI maupun pekerjaan lock ini. Perubahan hanya boleh dilakukan jika pengguna secara eksplisit meminta perubahan pada bagian tersebut.

## Prosedur buka/tutup

- Perintah pengguna **BUKA UI LOCK** berarti izin terbatas untuk mengerjakan perubahan UI yang disebutkan saja.
- Izin tersebut tidak mencakup faktor, rumus, formula, bobot, threshold, atau keputusan sinyal.
- Untuk PR yang menyentuh area UI terlindungi, judul PR wajib memuat **[UI-UNLOCKED]**. CI akan menolak PR tanpa penanda tersebut.
- Setelah perubahan UI disetujui, pengguna memberi perintah **KUNCI UI KEMBALI**. Status dokumen dan baseline harus dikembalikan ke LOCKED/diperbarui melalui PR tersendiri.
- Jangan membuka lock secara permanen hanya untuk mempermudah pekerjaan.

## File yang dilindungi CI

- `app/src/main/java/com/trades84/botstockity/OverlayService.kt` — file campuran; perubahan apa pun perlu izin UI eksplisit karena memuat panel/dialog sekaligus alur layanan.
- `app/src/main/java/com/trades84/botstockity/MainActivity.kt`
- `app/src/main/java/com/trades84/botstockity/PerformanceAnalysisActivity.kt`
- `app/src/main/java/com/trades84/botstockity/MiniChipRules.kt`
- `app/src/main/res/**`

Daftar ini sengaja konservatif. File campuran dapat memuat kode non-UI; jika perlu mengubahnya untuk bug engine, perubahan harus tetap ditinjau untuk memastikan tampilan dan perilaku UI tidak ikut berubah.

## Baseline

Spesifikasi baseline dan daftar bukti visual yang sudah tersedia dicatat di `ui-baseline/README.md`. Jangan mengarang screenshot yang belum pernah diberikan atau diverifikasi. Screenshot baru hanya ditambahkan setelah pengguna menyetujui tampilan hasilnya.

## Checklist setiap PR

- [ ] Tujuan PR dinyatakan jelas dan ruang lingkupnya terbatas.
- [ ] Tidak ada perubahan faktor, rumus, formula, bobot, skor, threshold, atau keputusan sinyal.
- [ ] Tidak ada perubahan UI terlindungi tanpa izin eksplisit.
- [ ] Jika file campuran disentuh, diff diperiksa untuk memastikan UI tidak berubah.
- [ ] Build dan tes yang relevan lulus.
- [ ] Jika UI berubah atas izin pengguna, baseline diperbarui setelah persetujuan.
