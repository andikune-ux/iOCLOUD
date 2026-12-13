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

### Penandatanganan APK

- Build debug tetap digunakan selama pengembangan.
- Build release wajib menggunakan satu keystore permanen yang sama untuk seluruh versi.
- Private keystore dan password tidak pernah ditanam di APK atau disimpan di repositori publik.
- Untuk build lokal, konfigurasi dapat dibaca dari file `keystore.properties` di root proyek (file ini diabaikan Git), Gradle properties, atau environment `IOCLOUD_*`.
- Nama properti: `storeFile`, `storePassword`, `keyAlias`, dan `keyPassword`.
- Environment yang didukung: `IOCLOUD_STORE_FILE`, `IOCLOUD_STORE_PASSWORD`, `IOCLOUD_KEY_ALIAS`, dan `IOCLOUD_KEY_PASSWORD`.
- Build release akan dihentikan dengan pesan yang jelas jika konfigurasi atau file keystore belum tersedia. Jangan pernah membuat ulang keystore setelah APK release pertama dibagikan.

Keystore permanen akan dibuat dan dipasang pada tahap finalisasi, setelah repositori dipindahkan ke Private. Sampai saat itu, hanya konfigurasi aman untuk signing yang disiapkan; tidak ada kunci privat di repositori publik.

```bash
gradle :app:assembleDebug
gradle :app:testDebugUnitTest
gradle :app:lintDebug
```

## Referensi integrasi Telegram

Fondasi TDLib yang akan diaudit/diadaptasi dari [NSiO](https://github.com/andikune-ux/NSiO), terutama manajemen klien, penyimpanan kredensial Android Keystore, dan build TDLib Android. Kode NSiO yang terkait Firebase atau fitur media/chat tidak akan dibawa ke iOCLOUD.
