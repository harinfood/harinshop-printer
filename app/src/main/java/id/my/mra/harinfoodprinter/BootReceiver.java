package id.my.mra.harinfoodprinter;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

/** Menyalakan kembali layanan notifikasi setelah HP dinyalakan ulang atau aplikasi diperbarui. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent intent) {
        String a = intent == null ? null : intent.getAction();
        if (!(Intent.ACTION_BOOT_COMPLETED.equals(a)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)
                || "android.intent.action.QUICKBOOT_POWERON".equals(a))) return;
        SharedPreferences p = ctx.getSharedPreferences("harin", Context.MODE_PRIVATE);
        if (!p.getBoolean("autostart", false)) return;
        try {
            Intent s = new Intent(ctx, PrintService.class);
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(s); else ctx.startService(s);
        } catch (Exception ignored) {
            // akan dinyalakan saat aplikasi dibuka berikutnya
        }
    }
}
