# Uji Manual Pembacaan Market INTERNAL — v0.1.541

## Tujuan
Memastikan nama market dan payout di panel selalu berasal dari chip market aktif yang sama, tidak mewarisi data market sebelumnya, dan status halaman dibedakan dari status pembacaan chip.

## Persiapan
- Pasang APK v0.1.541 dari artifact GitHub Actions yang lulus.
- Buka mode INTERNAL dan halaman Stockity.
- Buka dialog panel full screen → bagian DIAGNOSTIK MARKET.
- Catat screenshot chart, panel, dan bagian diagnostik untuk setiap langkah.

## Checklist market
- [ ] Crypto IDX — chip Crypto IDX 82%; panel harus Crypto IDX dan 82%.
- [ ] Ethereum (OTC) — chip Ethereum (OTC) 80%; panel harus Ethereum (OTC) dan 80%.
- [ ] GBP/CHF (OTC) — chip GBP/CHF (OTC) 80%; panel harus GBP/CHF (OTC) dan 80%.
- [ ] Bitcoin (OTC) — chip Bitcoin (OTC) 80%; panel harus Bitcoin (OTC) dan 80%.
- [ ] EUR/CHF — chip EUR/CHF 80%; panel harus EUR/CHF dan 80%.

## Checklist pergantian market
- [ ] Ganti Crypto IDX → Ethereum (OTC); panel tidak boleh menampilkan Crypto IDX lagi setelah chip berubah.
- [ ] Ganti Ethereum (OTC) → GBP/CHF (OTC); panel tidak boleh menyimpan Ethereum.
- [ ] Ganti GBP/CHF (OTC) → Bitcoin (OTC); panel tidak boleh menyimpan GBP/CHF atau EUR/CHF.
- [ ] Ganti Bitcoin (OTC) → EUR/CHF; panel mengikuti market baru.
- [ ] Ulangi pergantian cepat beberapa kali dan pastikan tidak ada nama lama yang tertinggal.

## Yang harus diperiksa pada DIAGNOSTIK MARKET
- Waktu pembacaan terakhir bergerak sesuai pembacaan.
- Sumber menunjukkan DOM atau OCR.
- Teks mentah DOM chip menampilkan teks chip, termasuk (OTC) bila ada.
- Teks mentah OCR tersedia ketika OCR digunakan.
- Jumlah kandidat DOM dan posisi/ukuran kandidat tercatat.
- Nama dan payout sebelum/sesudah normalisasi sesuai chip.
- Alasan parser menunjukkan DITERIMA untuk pasangan yang valid.
- Jika chip tidak terbaca sementara halaman/chart hidup, status harus Market tidak terbaca, bukan Stockity tidak aktif.
- Jika halaman memang tidak hidup, status boleh Stockity tidak aktif.

## Pemeriksaan penolakan payout berlabel
- [ ] Jika OCR menampilkan teks seperti `Ethereum (OTC) Payout 80%`, parser harus menolak kandidat tersebut; angka dari label payout terpisah tidak boleh dipasangkan ke nama market.

## Kriteria lulus
Semua lima market harus terbaca persis dan seluruh pergantian market harus membersihkan data lama. Saat chip tidak terbaca, CSV harus menyimpan market UNKNOWN, bukan nama sebelumnya. Formula, bobot, deteksi candle, dan keputusan BUY/SELL/WAIT harus tetap sama.

## Formulir hasil uji
Catat untuk tiap market: tanggal/jam, nama chip, payout chip, nama panel, payout panel, status, sumber, parser reason, hasil (LULUS/GAGAL), dan lampiran screenshot.
