package id.my.mra.harinfoodprinter;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.provider.MediaStore;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import androidx.core.content.FileProvider;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Pemilih file untuk WebView: kamera dan galeri, sesuai atribut capture pada input file. */
public final class CameraFileChooser {
    public static final int REQ_FILE = 7741;
    private static ValueCallback<Uri[]> pending;
    private static Uri cameraUri;

    public static boolean open(Activity act, ValueCallback<Uri[]> cb, WebChromeClient.FileChooserParams params) {
        cancel();
        pending = cb;
        Intent gallery = new Intent(Intent.ACTION_GET_CONTENT);
        gallery.addCategory(Intent.CATEGORY_OPENABLE);
        gallery.setType("image/*");

        Intent camera = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
        boolean hasCam = camera.resolveActivity(act.getPackageManager()) != null;
        if (hasCam) {
            try {
                File dir = new File(act.getCacheDir(), "foto");
                dir.mkdirs();
                File f = File.createTempFile("produk_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()), ".jpg", dir);
                cameraUri = FileProvider.getUriForFile(act, act.getPackageName() + ".fileprovider", f);
                camera.putExtra(MediaStore.EXTRA_OUTPUT, cameraUri);
                camera.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception e) {
                hasCam = false;
                cameraUri = null;
            }
        }

        Intent chooser;
        if (hasCam && params != null && params.isCaptureEnabled()) {
            chooser = camera;
        } else {
            chooser = Intent.createChooser(gallery, "Pilih foto");
            if (hasCam) chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, new Intent[]{camera});
        }
        try {
            act.startActivityForResult(chooser, REQ_FILE);
        } catch (Exception e) {
            cancel();
            return false;
        }
        return true;
    }

    /** Panggil dari onActivityResult MainActivity. */
    public static void onResult(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQ_FILE || pending == null) return;
        Uri[] res = null;
        if (resultCode == Activity.RESULT_OK) {
            if (data != null && data.getData() != null) res = new Uri[]{data.getData()};
            else if (cameraUri != null) res = new Uri[]{cameraUri};
        }
        ValueCallback<Uri[]> cb = pending;
        pending = null;
        cameraUri = null;
        cb.onReceiveValue(res);
    }

    public static void cancel() {
        if (pending != null) pending.onReceiveValue(null);
        pending = null;
        cameraUri = null;
    }
}
