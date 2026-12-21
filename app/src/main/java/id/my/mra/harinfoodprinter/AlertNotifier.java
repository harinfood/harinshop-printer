package id.my.mra.harinfoodprinter;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.os.Build;

import java.util.HashSet;
import java.util.Set;

/** Notifikasi prioritas tinggi: berbunyi, bergetar, dan tampil di layar terkunci. */
public final class AlertNotifier {
    static final String CHANNEL = "harin_order_v2";
    private static final String CHANNEL_NAME = "Pesanan & tindak lanjut";
    private static final String PREF = "harin_alert";
    private static final String SEEN = "seen";

    private AlertNotifier() {}

    private static NotificationManager nm(Context ctx) {
        return (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
    }

    /** Kosong bila sudah siap. Selain itu, penjelasan singkat apa yang menghalangi bunyi. */
    public static String problem(Context ctx) {
        if (Build.VERSION.SDK_INT >= 33
                && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return "izin notifikasi belum diberikan";
        }
        NotificationManager m = nm(ctx);
        if (m == null) return "";
        if (!m.areNotificationsEnabled()) return "notifikasi aplikasi dimatikan di Pengaturan HP";
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = m.getNotificationChannel(CHANNEL);
            if (ch != null && ch.getImportance() < NotificationManager.IMPORTANCE_HIGH) {
                return "kanal Pesanan & tindak lanjut dibuat senyap (ubah ke Penting)";
            }
        }
        return "";
    }

    private static void ensureChannel(Context ctx) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager m = nm(ctx);
        if (m == null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL, CHANNEL_NAME, NotificationManager.IMPORTANCE_HIGH);
        ch.setDescription("Pesanan baru dan tindak lanjut dari marketplace");
        ch.enableVibration(true);
        ch.setVibrationPattern(new long[]{0, 400, 200, 400});
        ch.enableLights(true);
        ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        AudioAttributes aa = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();
        ch.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION), aa);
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
         .setSmallIcon(android.R.drawable.ic_dialog_alert)
         .setContentIntent(pi)
         .setAutoCancel(true)
         .setCategory(Notification.CATEGORY_MESSAGE)
         .setVisibility(Notification.VISIBILITY_PUBLIC);
        if (Build.VERSION.SDK_INT < 26) {
            b.setPriority(Notification.PRIORITY_HIGH)
             .setDefaults(Notification.DEFAULT_SOUND | Notification.DEFAULT_VIBRATE);
        }
        NotificationManager m = nm(ctx);
        if (m != null) m.notify(idFor(key), b.build());
    }

    /** Tampilkan sekarang juga. Pengecekan duplikat dilakukan pemanggil lewat id terakhir. */
    public static void show(Context ctx, String key, String title, String body) {
        post(ctx, key, title, body);
    }

    /** Beri tahu sekali untuk setiap kunci sampai kunci itu dihapus dengan clear(). */
    public static synchronized void notifyOnce(Context ctx, String key, String title, String body) {
        SharedPreferences sp = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE);
        Set<String> seen = new HashSet<>(sp.getStringSet(SEEN, new HashSet<String>()));
        if (seen.contains(key)) return;
        post(ctx, key, title, body);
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
