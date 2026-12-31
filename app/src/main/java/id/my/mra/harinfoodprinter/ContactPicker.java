package id.my.mra.harinfoodprinter;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.provider.ContactsContract;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

/** Memilih nomor dari kontak HP untuk form di WebView (tombol kontak). */
public final class ContactPicker {
    public static final int REQ_CONTACT = 7751;
    private final Activity act;
    private final WebView web;

    public ContactPicker(Activity act, WebView web) {
        this.act = act;
        this.web = web;
    }

    /** Dipanggil dari JavaScript: window.HarinContact.pick() */
    @JavascriptInterface
    public void pick() {
        act.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                Intent i = new Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI);
                try {
                    act.startActivityForResult(i, REQ_CONTACT);
                } catch (Exception e) {
                    send("", "");
                }
            }
        });
    }

    /** Panggil dari onActivityResult MainActivity. Mengembalikan true bila hasil ini milik kontak. */
    public boolean handle(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQ_CONTACT) return false;
        String nama = "";
        String nomor = "";
        if (resultCode == Activity.RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            try (Cursor c = act.getContentResolver().query(uri, new String[]{
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER}, null, null, null)) {
                if (c != null && c.moveToFirst()) {
                    nama = c.getString(0) == null ? "" : c.getString(0);
                    nomor = c.getString(1) == null ? "" : c.getString(1);
                }
            } catch (Exception e) {
                // nomor dibiarkan kosong; pengguna bisa mengetik manual
            }
        }
        send(nama, nomor);
        return true;
    }

    private void send(String nama, String nomor) {
        final String js = "window.hfContactPicked && window.hfContactPicked(" + quote(nama) + "," + quote(normalize(nomor)) + ");";
        act.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                web.evaluateJavascript(js, null);
            }
        });
    }

    /** Nomor HP dalam bentuk 08xxxx (tanpa spasi, tanda hubung, atau +62). */
    static String normalize(String s) {
        String d = s == null ? "" : s.replaceAll("\\D", "");
        if (d.startsWith("00")) d = d.substring(2);
        if (d.startsWith("62")) d = "0" + d.substring(2);
        return d;
    }

    static String quote(String s) {
        String t = s == null ? "" : s.replace("\\", "\\\\").replace("'", "\\'").replace("\n", " ").replace("\r", " ");
        return "'" + t + "'";
    }
}
