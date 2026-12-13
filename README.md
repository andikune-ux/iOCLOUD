# iOCLOUD

Aplikasi Android cloud storage pribadi dengan Telegram Saved Messages sebagai penyimpanan file.

## Keputusan arsitektur

- Android native dengan Kotlin dan Jetpack Compose.
- Telegram TDLib/MTProto sebagai backend penyimpanan.
- File disimpan pada Saved Messages akun Telegram yang terhubung.
- Folder bersifat virtual dan dikelola melalui cloud manifest iOCLOUD.
- Penghapusan menggunakan soft-delete ke Sampah; penghapusan Telegram permanen dilakukan setelah konfirmasi.
- Database lokal hanya cache dan indeks kerja, bukan satu-satunya sumber metadata.
- Tidak menggunakan Firebase, Supabase, Cloudflare, VPS, atau server penyimpanan eksternal.
- Tidak menyediakan fitur chatting.

## Status

Fondasi proyek dan kerangka UI awal. Integrasi TDLib, upload, download, sinkronisasi manifest, dan operasi Sampah belum diimplementasikan pada tahap ini.

## Rencana modul

- `ui/`: halaman dan navigasi aplikasi.
- `domain/model/`: model file, folder, dan Sampah.
- `domain/repository/`: kontrak operasi penyimpanan.
- `data/telegram/`: adapter TDLib yang akan diporting dan disederhanakan dari NSiO.
- `data/cloud/`: upload, download, dan manifest cloud.
- `data/trash/`: pemulihan dan penghapusan permanen.

## Build

Memerlukan JDK 17, Android SDK 35, dan Gradle 8.9.

```bash
gradle :app:assembleDebug
gradle :app:testDebugUnitTest
gradle :app:lintDebug
```

## Referensi integrasi Telegram

Fondasi TDLib yang akan diaudit/diadaptasi dari [NSiO](https://github.com/andikune-ux/NSiO), terutama manajemen klien, penyimpanan kredensial Android Keystore, dan build TDLib Android. Kode NSiO yang terkait Firebase atau fitur media/chat tidak akan dibawa ke iOCLOUD.
