package id.my.mra.harinfoodprinter;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.io.File;
import java.util.HashSet;
import java.util.Set;

/**
 * Notifikasi pesanan dan tindak lanjut. Suara diputar dari berkas MP3 yang diatur admin
 * (atau suara standar HP bila belum diatur). Kanal dibuat tanpa suara agar suara tidak dobel.
 */
public final class AlertNotifier {
    static final String CHANNEL = "harin_alert_v3";
    private static final String CHANNEL_NAME = "Notifikasi pesanan";
    private static final String PREF = "harin_alert";
    private static final String SEEN = "seen";
    /** Berkas suara hasil unduhan dari pengaturan admin. */
    static final String SOUND_FILE = "notif_sound.mp3";
    private static long lastPlay = 0;

    private AlertNotifier() {}

    private static NotificationManager nm(Context ctx) {
        return (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
    }

    /** Kosong bila sudah siap. Selain itu, penjelasan singkat apa yang menghalangi notifikasi. */
    public static String problem(Context ctx) {
        if (Build.VERSION.SDK_INT >= 33
                && ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            return "izin notifikasi belum diberikan";
        }
        NotificationManager m = nm(ctx);
        if (m == null) return "";
        if (!m.areNotificationsEnabled()) return "notifikasi aplikasi dimatikan di Pengaturan HP";
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = m.getNotificationChannel(CHANNEL);
            if (ch != null && ch.getImportance() < NotificationManager.IMPORTANCE_HIGH) {
                return "kanal Notifikasi pesanan dibuat senyap (ubah ke Penting)";
            }
        }
        return "";
    }

    private static void ensureChannel(Context ctx) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager m = nm(ctx);
        if (m == null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL, CHANNEL_NAME, NotificationManager.IMPORTANCE_HIGH);
        ch.setDescription("Pesanan baru, pesanan menunggu konfirmasi, dan tindak lanjut");
        ch.enableVibration(true);
        ch.setVibrationPattern(new long[]{0, 400, 200, 400});
        ch.setSound(null, null); // suara diputar dari MP3 (lihat playSound)
        ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        m.createNotificationChannel(ch);
    }

    private static int idFor(String key) {
        return 10000 + (key.hashCode() & 0x7fffffff) % 900000;
    }

    private static void post(Context ctx, String key, String title, String body) {
        ensureChannel(ctx);
        Intent open = new Intent(ctx, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(ctx, idFor(key), open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(ctx, CHANNEL)
                : new Notification.Builder(ctx);
        b.setContentTitle(title)
         .setContentText(body)
         .setStyle(new Notification.BigTextStyle().bigText(body))
         .setSmallIcon(R.drawable.ic_stat_harin)
         .setColor(0xFFF28C28)
         .setContentIntent(pi)
         .setAutoCancel(true)
         .setCategory(Notification.CATEGORY_MESSAGE)
         .setVisibility(Notification.VISIBILITY_PUBLIC);
        if (Build.VERSION.SDK_INT < 26) {
            b.setPriority(Notification.PRIORITY_HIGH).setDefaults(Notification.DEFAULT_VIBRATE);
        }
        NotificationManager m = nm(ctx);
        if (m != null) m.notify(idFor(key), b.build());
    }

    /**
     * Putar suara notifikasi: MP3 dari admin bila ada, jika belum ada memakai suara standar HP.
     * Dibatasi agar beberapa notifikasi sekaligus tidak membunyikan suara bertumpuk.
     */
    static synchronized void playSound(Context ctx) {
        long now = SystemClock.elapsedRealtime();
        if (now - lastPlay < 1500) return;
        lastPlay = now;
        final Context app = ctx.getApplicationContext();
        new Handler(Looper.getMainLooper()).post(() -> {
            MediaPlayer mp = null;
            try {
                mp = new MediaPlayer();
                mp.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build());
                File f = new File(app.getFilesDir(), SOUND_FILE);
                if (f.isFile() && f.length() > 0) {
                    mp.setDataSource(f.getAbsolutePath());
                } else {
                    Uri def = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
                    mp.setDataSource(app, def);
                }
                mp.setOnCompletionListener(p -> p.release());
                mp.setOnErrorListener((p, what, extra) -> { p.release(); return true; });
                mp.prepare();
                mp.start();
            } catch (Exception e) {
                if (mp != null) mp.release();
            }
        });
    }

    /** Tampilkan notifikasi dan bunyikan. */
    public static void show(Context ctx, String key, String title, String body) {
        post(ctx, key, title, body);
        playSound(ctx);
    }

    /** Beri tahu sekali untuk setiap kunci sampai kunci itu dihapus dengan clear(). */
    public static synchronized void notifyOnce(Context ctx, String key, String title, String body) {
        SharedPreferences sp = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE);
        Set<String> seen = new HashSet<>(sp.getStringSet(SEEN, new HashSet<String>()));
        if (seen.contains(key)) return;
        post(ctx, key, title, body);
        playSound(ctx);
        seen.add(key);
        sp.edit().putStringSet(SEEN, seen).apply();
    }

    /** Hapus tanda dan notifikasi untuk satu kunci (misalnya printer sudah pulih). */
    public static synchronized void clear(Context ctx, String key) {
        SharedPreferences sp = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE);
        Set<String> seen = new HashSet<>(sp.getStringSet(SEEN, new HashSet<String>()));
        if (seen.remove(key)) sp.edit().putStringSet(SEEN, seen).apply();
        NotificationManager m = nm(ctx);
        if (m != null) m.cancel(idFor(key));
    }
}
