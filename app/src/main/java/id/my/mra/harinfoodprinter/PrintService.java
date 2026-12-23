package id.my.mra.harinfoodprinter;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Base64;
import android.webkit.CookieManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Layanan latar depan: mencetak pesanan otomatis ke printer Bluetooth, mengambil notifikasi marketplace
 * (dengan suara MP3 dari admin), dan memberi tahu bila printer atau Bluetooth bermasalah.
 * Notifikasi status layanan (persisten) senyap.
 */
public class PrintService extends Service {
    private static final String BASE = "https://toko.harinfood.mra.my.id/";
    private static final String CHANNEL = "harin_print";
    private static final int NOTIF_ID = 4101;
    private static final long NOTIF_MS = 10000;
    /** User-Agent seperti browser HP, agar sistem keamanan hosting tidak menganggap aplikasi sebagai bot. */
    private static final String UA = "Mozilla/5.0 (Linux; Android 13; HARINSHOP-Printer) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36";

    private volatile boolean running = false;
    private Thread worker;
    private PowerManager.WakeLock wakeLock;
    private String mainText = "Menunggu pesanan…";
    private String notifState = "Notifikasi: menunggu";
    private String lastText = "";
    private long lastNotifCheck = 0;
    private Thread watcher;

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        SharedPreferences prefs = getSharedPreferences("harin", Context.MODE_PRIVATE);
        try {
            Notification n = buildNotification(mainText + "\n" + notifState);
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
            else startForeground(NOTIF_ID, n);
        } catch (Exception e) { stopSelf(); return START_NOT_STICKY; }
        if (!running) {
            running = true;
            try {
                PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "harin:print");
                wakeLock.acquire();
            } catch (Exception ignored) {}
            worker = new Thread(this::loop, "harin-print");
            worker.start();
            watcher = new Thread(this::watchLoop, "harin-notif");
            watcher.start();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        if (worker != null) worker.interrupt();
        if (watcher != null) watcher.interrupt();
        try { if (wakeLock != null && wakeLock.isHeld()) wakeLock.release(); } catch (Exception ignored) {}
        super.onDestroy();
    }

    // ---------- notifikasi layanan (persisten, senyap) ----------
    private Notification buildNotification(String text) {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Cetak otomatis", NotificationManager.IMPORTANCE_LOW);
            ch.setSound(null, null);
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(ch);
        }
        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        b.setContentTitle(headline())
         .setContentText(text)
         .setStyle(new Notification.BigTextStyle().bigText(text))
         .setSmallIcon(R.drawable.ic_stat_harin)
         .setColor(0xFFF28C28)
         .setContentIntent(pi)
         .setOngoing(true);
        return b.build();
    }

    private synchronized void publish() {
        String t = mainText + "\n" + notifState;
        if (t.equals(lastText)) return;
        lastText = t;
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(NOTIF_ID, buildNotification(t));
        } catch (Exception ignored) {}
    }

    private synchronized void status(String text) {
        mainText = text;
        publish();
    }

    /** Baris kedua notifikasi persisten: menjelaskan kondisi notifikasi marketplace. */
    private synchronized void setNotifState(String okText) {
        String p = AlertNotifier.problem(this);
        notifState = p.isEmpty() ? "Notifikasi: " + okText : "Notifikasi: " + p;
        publish();
    }

    // ---------- loop utama ----------
    private void loop() {
        while (running) {
            long wait = 4000;
            try {
                SharedPreferences prefs = getSharedPreferences("harin", Context.MODE_PRIVATE);
                boolean printOn = prefs.getBoolean("bgservice", false);
                String cookie = CookieManager.getInstance().getCookie(BASE);
                if (!printOn) {
                    status(idleText());
                    wait = 10000;
                } else if (cookie == null || cookie.isEmpty()) {
                    status("Belum login kasir — buka aplikasi & login");
                    wait = 10000;
                } else {
                    JSONObject q = http("GET", BASE + "api_print.php?action=auto_print_queue", null, cookie);
                    if (q == null || !"success".equals(q.optString("status"))) {
                        status(cetakMessage(q));
                        wait = 10000;
                    } else {
                        JSONArray ids = q.getJSONObject("data").getJSONArray("ids");
                        if (ids.length() == 0) status(idleText());
                        for (int i = 0; i < ids.length() && running; i++) {
                            if (!processOrder(ids.getInt(i), cookie)) { wait = 10000; break; }
                        }
                    }
                    if (System.currentTimeMillis() - lastNotifCheck >= NOTIF_MS) {
                        lastNotifCheck = System.currentTimeMillis();
                        checkBluetooth();
                    }
                }
            } catch (InterruptedException ie) {
                return;
            } catch (Exception e) {
                wait = 8000; // jaringan putus / server sibuk: coba lagi nanti
            }
            try { Thread.sleep(wait); } catch (InterruptedException ie) { return; }
        }
    }

    /**
     * Ambil notifikasi marketplace (pesanan baru, invoice, dsb.), tampilkan, dan bunyikan.
     * Akun yang baru login di HP ini hanya menyimpan posisi terakhir, sehingga notifikasi lama
     * tidak dibunyikan ulang.
     */
    private void checkNotifications(String cookie) {
        SharedPreferences sp = getSharedPreferences("harin_notif", Context.MODE_PRIVATE);
        try {
            long since = sp.getLong("last", 0);
            JSONObject r = httpWait(BASE + "api_notif.php?action=wait&timeout=20&since=" + since, cookie);
            if (r == null || !"success".equals(r.optString("status"))) {
                setNotifState(notifMessage(r));
                sleepQuiet(3000);
                return;
            }
            JSONObject d = r.getJSONObject("data");
            long uid = d.getLong("uid");
            long latest = d.getLong("latest");
            JSONArray items = d.getJSONArray("items");
            String role = d.optString("role", "");
            if (!role.isEmpty()) getSharedPreferences("harin", Context.MODE_PRIVATE).edit().putString("role", role).apply();
            syncSound(d);

            if (sp.getLong("uid", -1) != uid) {
                sp.edit().putLong("uid", uid).putLong("last", latest).apply();
                setNotifState("aktif, menunggu pesanan baru");
                return;
            }
            long last = since;
            for (int i = 0; i < items.length(); i++) {
                JSONObject it = items.getJSONObject(i);
                long id = it.getLong("id");
                String title = it.optString("title", "");
                if (title.isEmpty()) title = "Notifikasi HARINSHOP";
                AlertNotifier.show(this, "notif:" + id, title, it.optString("message", ""));
                last = Math.max(last, id);
            }
            if (last != since) sp.edit().putLong("last", last).apply();
            setNotifState("aktif, menunggu pesanan baru");
        } catch (Exception e) {
            setNotifState("error " + e.getClass().getSimpleName());
            sleepQuiet(3000);
        }
    }

    /** Balasan gagal dalam bentuk JSON, supaya pesan status bisa menyebut kode HTTP-nya. */
    private JSONObject errJson(String message) {
        try { return new JSONObject().put("status", "error").put("message", message); }
        catch (Exception e) { return null; }
    }

    private String safeCode(HttpURLConnection c) {
        try {
            int code = c.getResponseCode();
            String loc = c.getHeaderField("Location");
            if (loc == null) return String.valueOf(code);
            return code + " → " + (loc.length() > 70 ? loc.substring(0, 70) + "…" : loc);
        } catch (Exception e) { return "?"; }
    }

    /** Judul notifikasi layanan yang menarik perhatian, disesuaikan dengan peran akun. */
    private String headline() {
        String role = getSharedPreferences("harin", Context.MODE_PRIVATE).getString("role", "");
        switch (role) {
            case "seller":      return "Toko Anda sedang aktif, ayo cek laporannya!";
            case "cashier":     return "Siap melayani pelanggan hari ini!";
            case "buyer":       return buyerHeadline();
            case "super_admin": return "Pantau marketplace hari ini";
            default:            return "HARINSHOP siap melayani Anda";
        }
    }

    /** Judul untuk pembeli, berganti bersama kalimat ajakan agar keduanya selalu selaras. */
    private String buyerHeadline() {
        String[] h = {
            "Temukan produk pilihan hari ini!",
            "Lagi cari sesuatu?",
            "Dukung usaha warga desa",
            "Ada yang Anda butuhkan?"
        };
        return h[(int) ((System.currentTimeMillis() / 45000L) % h.length)];
    }

    /** Pesan singkat di notifikasi layanan, disesuaikan dengan peran akun yang sedang login. */
    private String idleText() {
        String role = getSharedPreferences("harin", Context.MODE_PRIVATE).getString("role", "");
        switch (role) {
            case "seller":      return "Cek laporan penjualan hari ini agar toko selalu on time";
            case "cashier":     return "Pantau pesanan masuk dan pastikan setiap transaksi tercatat";
            case "buyer":       return buyerPromo();
            case "super_admin": return "Pantau pendaftar toko dan aktivitas marketplace";
            default:            return "Aplikasi siap menerima pesanan";
        }
    }

    /** Ajakan belanja yang sopan untuk pembeli. Bergantian setiap 45 detik agar tidak monoton. */
    private String buyerPromo() {
        String[] pesan = {
            "Selamat datang di HARINSHOP! Temukan produk pilihan dari toko-toko desa sekitar.",
            "Lagi cari sesuatu? Belanja di toko desa jadi lebih mudah, cukup pesan lewat HARINSHOP.",
            "Dukung usaha warga desa dengan berbelanja di HARINSHOP. Kami siap melayani pesanan Anda.",
            "Ada yang Anda butuhkan hari ini? Yuk pesan sekarang, toko-toko desa siap melayani."
        };
        int i = (int) ((System.currentTimeMillis() / 45000L) % pesan.length);
        return pesan[i];
    }

    /** Pesan status cetak yang menjelaskan penyebab sebenarnya. */
    private String cetakMessage(JSONObject q) {
        if (q == null) return "Cetak: server tidak menjawab, cek koneksi";
        String m = q.optString("message", "");
        if (m.contains("Belum login")) return "Belum login — buka aplikasi & login";
        if (m.contains("bukan penjual")) return idleText();
        if (m.contains("Toko")) return "Toko belum dipilih — cetak tidak tersedia";
        return "Cetak: " + (m.isEmpty() ? "tidak bisa dibaca" : m);
    }

    /** Pesan status notifikasi yang menjelaskan penyebab sebenarnya. */
    private String notifMessage(JSONObject r) {
        if (r == null) return "server tidak menjawab — pastikan api_notif.php sudah diupload";
        String m = r.optString("message", "");
        if (m.contains("Belum login")) return "belum login — buka aplikasi & login";
        return "server: " + (m.isEmpty() ? "tidak bisa dibaca" : m);
    }

    /** Pemantau notifikasi terpisah dari antrean cetak: menunggu di server dan langsung menerima pesanan baru. */
    private void watchLoop() {
        while (running) {
            String cookie = CookieManager.getInstance().getCookie(BASE);
            if (cookie == null || cookie.isEmpty()) { sleepQuiet(5000); continue; }
            checkNotifications(cookie);
        }
    }

    private void sleepQuiet(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); }
    }

    /** GET yang menunggu lebih lama (untuk long-polling): batas baca 35 detik. */
    private JSONObject httpWait(String url, String cookie) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setRequestMethod("GET");
            c.setRequestProperty("User-Agent", UA);
            c.setConnectTimeout(8000);
            c.setReadTimeout(35000);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("Cookie", cookie);
            c.setRequestProperty("Accept", "application/json");
            InputStream is = c.getResponseCode() >= 400 ? c.getErrorStream() : c.getInputStream();
            if (is == null) return errJson("HTTP " + safeCode(c));
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
            is.close();
            try { return new JSONObject(bo.toString("UTF-8")); } catch (Exception e) { return errJson("Balasan bukan JSON (HTTP " + safeCode(c) + ")"); }
        } finally {
            c.disconnect();
        }
    }

    /** Unduh atau hapus berkas suara notifikasi sesuai pengaturan admin (hanya bila versinya berubah). */
    private void syncSound(JSONObject d) {
        SharedPreferences sp = getSharedPreferences("harin_sound", Context.MODE_PRIVATE);
        long ver = d.optLong("sound_v", 0);
        if (ver == sp.getLong("ver", 0)) return;
        String rel = d.optString("sound", "");
        File f = new File(getFilesDir(), AlertNotifier.SOUND_FILE);
        try {
            if (rel.isEmpty()) {
                f.delete();
            } else {
                final long MAX = 2L * 1024 * 1024;
                File tmp = new File(getFilesDir(), "notif_sound.tmp");
                HttpURLConnection c = (HttpURLConnection) new URL(BASE + rel).openConnection();
                c.setConnectTimeout(10000);
                c.setRequestProperty("User-Agent", UA);
                c.setReadTimeout(20000);
                long total = 0;
                try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(tmp)) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        total += n;
                        if (total > MAX) break;
                        out.write(buf, 0, n);
                    }
                } finally {
                    c.disconnect();
                }
                if (total == 0 || total > MAX) { tmp.delete(); return; }
                f.delete();
                if (!tmp.renameTo(f)) return;
            }
            sp.edit().putLong("ver", ver).apply();
        } catch (Exception ignored) {
            // dicoba lagi pada pengecekan berikutnya
        }
    }

    /** Beri tahu bila Bluetooth HP mati padahal printer sudah dipilih. */
    private void checkBluetooth() {
        SharedPreferences prefs = getSharedPreferences("harin", Context.MODE_PRIVATE);
        if (prefs.getString("printer", "").isEmpty()) return;
        BluetoothAdapter ad = BluetoothAdapter.getDefaultAdapter();
        if (ad == null || !ad.isEnabled()) {
            AlertNotifier.notifyOnce(this, "local:bt", "Bluetooth HP mati",
                    "Nyalakan Bluetooth agar pesanan bisa dicetak otomatis.");
        } else {
            AlertNotifier.clear(this, "local:bt");
        }
    }

    private static Bitmap logoBmp = null;

    /** Unduh gambar header struk (receipt_header.png) sekali saja (dipakai bila pengaturan "Logo & Header di Struk" aktif). */
    private Bitmap logo(String cookie) {
        if (logoBmp != null) return logoBmp;
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(BASE + "receipt_header.png").openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            if (cookie != null) c.setRequestProperty("Cookie", cookie);
            InputStream in = c.getInputStream();
            Bitmap b = BitmapFactory.decodeStream(in);
            in.close();
            logoBmp = b;
            return b;
        } catch (Exception e) {
            return null;
        }
    }

    /** Mengembalikan false bila pencetakan gagal (supaya jeda lebih lama sebelum mencoba lagi). */
    private boolean processOrder(int id, String cookie) throws Exception {
        JSONObject res = http("POST", BASE + "api_print.php?action=claim_auto_print", "id=" + id, cookie);
        if (res == null || !"success".equals(res.optString("status"))) return true;
        JSONObject d = res.optJSONObject("data");
        if (d == null || d.optBoolean("skip", false)) return true; // sudah dicetak perangkat lain
        String invoice = d.optString("invoice");

        byte[] bytes;
        try {
            JSONObject rcp = d.getJSONObject("receipt");
            Bitmap lg = rcp.optBoolean("logo", false) ? logo(cookie) : null;
            bytes = ReceiptRenderer.render(rcp, lg);
        } catch (Exception e) {
            bytes = Base64.decode(d.getString("escpos"), Base64.DEFAULT); // cadangan: struk teks
        }
        String result = BtPrinter.send(this, bytes);
        if ("OK".equals(result)) {
            // tandai selesai di server supaya tidak dicetak ulang
            try { http("POST", BASE + "api_print.php?action=done", "id=" + id, cookie); } catch (Exception ignored) {}
            status("Tercetak #" + invoice + " • " + new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date()));
            Thread.sleep(800);
            return true;
        }
        // gagal: lepaskan klaim supaya dicoba lagi
        try { http("POST", BASE + "api_print.php?action=release_auto_print", "id=" + id, cookie); } catch (Exception ignored) {}
        status("Gagal cetak #" + invoice + ": " + result);
        return false;
    }

    private JSONObject http(String method, String url, String body, String cookie) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setRequestMethod(method);
            c.setRequestProperty("User-Agent", UA);
            c.setConnectTimeout(8000);
            c.setReadTimeout(15000);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("Cookie", cookie);
            c.setRequestProperty("Accept", "application/json");
            if (body != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
                OutputStream os = c.getOutputStream();
                os.write(body.getBytes("UTF-8"));
                os.close();
            }
            int code = c.getResponseCode();
            InputStream is = code >= 400 ? c.getErrorStream() : c.getInputStream();
            if (is == null) return errJson("HTTP " + safeCode(c));
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
            is.close();
            try { return new JSONObject(bo.toString("UTF-8")); } catch (Exception e) { return errJson("Balasan bukan JSON (HTTP " + safeCode(c) + ")"); }
        } finally {
            c.disconnect();
        }
    }
}
