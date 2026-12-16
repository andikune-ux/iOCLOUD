# iOCLOUD

iOCLOUD adalah aplikasi Android untuk mengelola file pribadi melalui satu channel Telegram khusus. Aplikasi ini bukan aplikasi chat dan tidak membaca media dari chat, grup, bot, atau channel lain.

## Arsitektur

- Kotlin, Jetpack Compose, dan TDLib.
- Satu-satunya ruang penyimpanan cloud adalah channel Telegram dengan judul persis `iOCLOUD`.
- Aplikasi memeriksa channel yang sudah ada terlebih dahulu. Channel baru hanya dibuat melalui tindakan eksplisit **BUAT iOCLOUD** setelah pencarian selesai.
- File disimpan sebagai dokumen/media di channel. Metadata folder, Sampah, dan penghapusan lintas perangkat disimpan sebagai event metadata di channel yang sama.
- Folder bersifat virtual. File dapat dipindahkan antar-folder tanpa memindahkan berkas di Telegram.
- Penghapusan ke Sampah bersifat soft-delete. Penghapusan permanen menghapus pesan file dan mengirim tombstone metadata agar perangkat lain ikut menghapus indeksnya.
- Indeks lokal menyimpan metadata file/folder yang dapat dibangun ulang dari event metadata di channel Telegram.
- Database indeks lokal ditempatkan di cache privat Android agar ikut terhapus melalui **Hapus cache**; saat cache kosong, daftar file dan folder dipulihkan melalui sinkronisasi channel.
- Thumbnail, preview, foto profil Telegram, dan berkas unduhan sementara TDLib ditempatkan di cache privat Android.
- Sesi/login TDLib, kunci enkripsi, kredensial, pengaturan, database Auto Backup, riwayat/antrean transfer, dan file staging upload yang masih diperlukan tetap berada di penyimpanan data aplikasi agar tidak ikut terhapus saat cache dibersihkan.
- Kredensial Telegram dan kunci database TDLib dilindungi Android Keystore.

## Fitur

- Login Telegram dengan nomor telepon, kode verifikasi, dan verifikasi dua langkah.
- Pemeriksaan channel khusus, verifikasi hak admin/pemilik, serta pembuatan channel melalui tombol khusus.
- Daftar file dari channel iOCLOUD, pencarian/penjelajahan folder virtual, pratinjau media, dan thumbnail.
- Upload beberapa file, foreground transfer, progres, kecepatan, perkiraan waktu, jeda, lanjutkan, dan riwayat.
- Download file dengan tujuan kategori otomatis di folder `iOCLOUD` pada penyimpanan internal.
- Sampah, pemulihan, dan penghapusan permanen yang disinkronkan.
- Pembaruan aplikasi dari GitHub Releases dengan pemilihan APK berdasarkan ABI aplikasi yang terpasang, verifikasi checksum, package ID, versi, dan sertifikat tanda tangan.
- Riwayat unduhan APK di Pengaturan.
- Mode developer untuk mengaktifkan seleksi dan penyalinan teks layar.

## Lokasi hasil unduhan

- APK: `iOCLOUD/Pembaruan Aplikasi`
- Video: `iOCLOUD/Video`
- Foto: `iOCLOUD/Foto`
- Dokumen: `iOCLOUD/Dokumen`
- Audio: `iOCLOUD/Audio`
- Lainnya: `iOCLOUD/Lainnya`

Akses semua file pada Android 11+ diminta saat pengguna menjalankan fitur yang memerlukan akses tersebut, bukan otomatis saat aplikasi dibuka.

## Build dan pengujian

Memerlukan JDK 17, Android SDK 35, dan Gradle 8.9.

```bash
gradle --no-daemon :app:assembleDebug
gradle --no-daemon :app:testDebugUnitTest
gradle --no-daemon :app:lintDebug
gradle --no-daemon :app:assembleRelease
```

GitHub Actions menjalankan build release, unit test, dan Android lint sebagai job terpisah secara paralel. Publikasi rilis dilakukan setelah validasi berhasil. Build release juga memeriksa bahwa seluruh APK memakai sertifikat permanen iOCLOUD yang sudah ditetapkan.

## Kompatibilitas

- Minimum Android: API 23 (Android 6.0).
- Target Android: API 35.
- APK release dipisah berdasarkan ABI yang didukung.
- Foreground transfer menangani batas waktu layanan data-sync Android 15 dengan menjeda transfer dan mempertahankan data untuk dilanjutkan.

## Struktur modul

- `ui/`: halaman, navigasi, dan komponen Compose.
- `data/telegram/`: autentikasi TDLib, channel, file, dan sinkronisasi metadata.
- `data/storage/`: indeks lokal, folder virtual, event metadata, dan lokasi unduhan.
- `data/transfer/`: layanan foreground transfer.
- `data/update/`: layanan unduhan dan validasi APK pembaruan.
- `data/security/`: penyimpanan kredensial dan kunci database.
