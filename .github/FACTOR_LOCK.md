# FACTOR LOCK — Bot Stockity

**Status: LOCKED**

Dokumen ini melindungi definisi faktor dan seluruh parameter penilaian yang memengaruhi hasil analisis/sinyal. Lock ini melengkapi ENGINE LOCK; bukan pengganti atau pembukaan ENGINE LOCK.

## Cakupan yang dikunci

1. Daftar faktor/indikator yang digunakan engine.
2. Rumus dan formula setiap faktor.
3. Bobot masing-masing faktor dan kontribusi bobot.
4. Cara normalisasi, agregasi, dan perhitungan skor.
5. Threshold, batas minimum/maksimum, rentang, dan kondisi kelulusan faktor. Pengecualian terbatas: parameter runtime selisih minimum BUY/SELL (default 15 poin) dapat diatur pengguna sesuai permintaan eksplisit ini; bukan perubahan formula atau bobot.
6. Aturan validasi, penggabungan, pembulatan, dan interpretasi hasil faktor.
7. Pemetaan skor/faktor ke status atau keputusan BUY / SELL / WAIT.
8. Default dan konfigurasi faktor yang dapat mengubah perhitungan, termasuk nilai fallback.

## Aturan saat LOCKED

- Dilarang mengubah, menghapus, menambah, mengganti nama, menukar urutan bermakna, atau menonaktifkan faktor tanpa izin eksplisit.
- Dilarang mengubah rumus, konstanta, bobot, skor, threshold faktor/threshold lain, rentang, kondisi, normalisasi, pembulatan, atau pemetaan keputusan. Hanya parameter runtime selisih minimum BUY/SELL yang dikecualikan sesuai izin eksplisit pengguna.
- Dilarang mengubah default, fallback, konfigurasi, atau cara membaca parameter jika berdampak pada hasil faktor.
- Dilarang melakukan refactor/optimasi pada kode faktor jika dapat mengubah hasil, presisi, urutan evaluasi, atau perilaku.
- Perubahan UI yang hanya mengubah cara menampilkan faktor diperbolehkan sesuai UI LOCK, selama nilai dan hasil perhitungan tidak diubah.
- Perbaikan sumber data atau pencatatan tidak boleh diam-diam mengubah rumus atau nilai faktor yang dipakai engine.
- Jangan menganggap perubahan yang tampak kosmetik atau kecil otomatis aman; tinjau diff dan dampak numeriknya.

## Data yang ditampilkan vs perhitungan faktor

- Nama, label, deskripsi, dan tampilan faktor dapat diperbaiki secara terpisah jika tidak mengubah identitas faktor atau perhitungan.
- Nilai faktor yang ditampilkan harus mencerminkan data/perhitungan sebenarnya; jangan mengarang atau mengubah nilai untuk mempercantik UI.
- Mengubah data masukan, sumber data, satuan, skala, atau waktu pengambilan yang memengaruhi hasil termasuk perubahan faktor dan memerlukan izin khusus.
- Mengubah rumus/bobot/threshold tidak boleh disamarkan sebagai perbaikan tampilan, sinkronisasi, atau refactor.

## Perbaikan bug

FACTOR LOCK bukan larangan memperbaiki bug. Perbaikan pada area faktor hanya boleh diusulkan melalui PR terpisah apabila:
- Pengguna memberi izin eksplisit untuk perubahan faktor yang ruang lingkupnya disebutkan.
- Judul PR memuat **[FACTOR-UNLOCKED]**.
- PR menjelaskan faktor/parameter yang disentuh, bug, contoh input-output sebelum/sesudah, dan alasan perubahan.
- Perubahan dibatasi pada ruang lingkup izin; faktor lain tetap tidak berubah.
- Tes regresi membuktikan bagian yang tidak disetujui tetap mempertahankan hasil yang sama.
- Hasil build dan tes dilaporkan apa adanya.
- Setelah pekerjaan selesai, status FACTOR LOCK tetap LOCKED.

## File yang dijaga CI

Daftar awal ditentukan dari struktur repository saat lock dibuat:
- `app/src/main/java/com/trades84/botstockity/MarketAnalysis.kt`
- `app/src/main/java/com/trades84/botstockity/Stage5BAnalysis.kt`
- `app/src/main/java/com/trades84/botstockity/Stage5CAnalysis.kt`
- `app/src/main/java/com/trades84/botstockity/Stage6Engine.kt`

File tes yang mengunci hasil/perilaku faktor:
- `app/src/test/java/com/trades84/botstockity/MarketAnalysisTest.kt`
- `app/src/test/java/com/trades84/botstockity/Stage5BAnalysisTest.kt`
- `app/src/test/java/com/trades84/botstockity/Stage5CAnalysisTest.kt`
- `app/src/test/java/com/trades84/botstockity/Stage6EngineTest.kt`
- `app/src/test/java/com/trades84/botstockity/Stage5DSymmetryTest.kt`
- `app/src/test/java/com/trades84/botstockity/Stage5DReplayAuditTest.kt`

Daftar path adalah pagar awal, bukan jaminan bahwa seluruh faktor hanya berada di file-file tersebut. Jika kode faktor dipindahkan atau ditambahkan ke file baru, daftar CI dan dokumen ini wajib diperbarui. Code review tetap diperlukan untuk perubahan pada file lain yang memengaruhi nilai masukan/perhitungan.

## Prosedur buka/tutup

- Perintah **BUKA FACTOR LOCK** hanya berlaku untuk faktor/parameter yang secara eksplisit disebutkan pengguna.
- Izin tidak mencakup faktor lain, ENGINE LOCK, atau perubahan alur SCAN kecuali disebutkan secara terpisah dan tegas.
- PR yang menyentuh file terlindungi wajib memuat **[FACTOR-UNLOCKED]** pada judul. CI akan menolak PR tanpa penanda.
- Penanda hanya melewati pemeriksaan path otomatis; bukan bukti persetujuan. Izin pengguna dan review manual tetap wajib.
- Setelah perubahan yang disetujui selesai, FACTOR LOCK tetap aktif.

## Checklist setiap PR

- [ ] Tujuan dan ruang lingkup perubahan dinyatakan jelas.
- [ ] Daftar faktor dan identitasnya tidak berubah di luar izin.
- [ ] Rumus, formula, bobot, skor, threshold lain, konstanta, dan pemetaan keputusan tidak berubah; hanya parameter selisih minimum BUY/SELL yang boleh berubah sesuai izin.
- [ ] Input, satuan, skala, fallback, dan urutan evaluasi tidak berubah diam-diam.
- [ ] Tes regresi relevan lulus.
- [ ] Diff file faktor dan file lain yang memengaruhi perhitungan diperiksa.
- [ ] FACTOR LOCK tetap aktif setelah PR.
