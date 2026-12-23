HARINSHOP PRINTER (aplikasi Android untuk mencetak struk HARINSHOP)

Fungsi:
- Mencetak struk pesanan online dan transaksi kasir secara otomatis ke printer Bluetooth termal.
- Fitur bel iTag dari aplikasi HARINFOOD sudah dihapus dari aplikasi ini.
- Penjual mengatur printer dan cetak otomatis dari kartu "Printer struk" di Dashboard Toko.

Cara membuat APK tanpa PC (lewat Termux + GitHub):
1. Pasang Termux dari F-Droid (disarankan) atau Play Store.
2. Di Termux jalankan:  pkg update && pkg install git unzip
3. Ekstrak zip ini (taruh zip di folder Download HP), contoh:
     termux-setup-storage
     unzip ~/storage/downloads/harinshop-printer.zip -d ~/harinshop-printer
4. Buat repository baru di github.com (lewat browser HP), misalnya nama: harinshop-printer.
5. Buat Personal Access Token di GitHub (Settings > Developer settings > Personal access tokens),
   centang scope "repo" dan "workflow". Simpan tokennya.
6. Di Termux:
     cd ~/harinshop-printer
     git init && git branch -M main
     git add . && git commit -m "HARINSHOP Printer"
     git remote add origin https://github.com/USERNAME/harinshop-printer.git
     git push -u origin main
   (username GitHub = USERNAME; saat diminta password, tempel token.)
7. Buka repository di GitHub > tab Actions > "Build APK" berjalan otomatis. Tunggu sampai hijau.
8. Buka run tersebut > Artifacts > unduh "HarinshopPrinter-apk" > ekstrak > pasang app-debug.apk.
   Izinkan "Pasang aplikasi tidak dikenal" untuk browser/pengelola file.

Memakai aplikasi:
1. Pasangkan printer Bluetooth di Pengaturan HP dulu.
2. Buka HARINSHOP Printer, login sebagai penjual.
3. Buka Dashboard Toko, pilih printer di kartu "Printer struk", lalu tekan "Aktifkan cetak otomatis".
4. Tekan "Tes cetak" untuk memastikan printer menyala.

Memperbarui aplikasi: ubah kode, lalu di Termux:
     git add . && git commit -m "update" && git push
Setiap push otomatis membuat APK baru. Pasang APK baru di atas versi lama (ID aplikasi sama).


PEMBARUAN 1.4.17 (COMMERCIAL HARDENING)
- Mixed content WebView dinonaktifkan (HTTPS only).
- Akses file/content lokal dinonaktifkan pada WebView utama dan popup.
- Safe Browsing WebView diaktifkan pada Android 8.0+.
- Navigasi/redirect WebView utama dibatasi ke HTTPS dan host toko yang dikonfigurasi.
- Versi aplikasi dinaikkan ke 1.4.17 (versionCode 23).

Catatan: APK release perlu ditandatangani dengan keystore rilis milik penerbit.
Build dari source ZIP ini tidak menyertakan keystore produksi. Uji cetak Bluetooth, popup struk,
unduhan laporan, login Google, dan geolokasi pada perangkat fisik sebelum distribusi.
