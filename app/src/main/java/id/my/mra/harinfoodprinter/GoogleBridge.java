package id.my.mra.harinfoodprinter;

import android.content.Intent;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

/**
 * Jembatan JavaScript "HarinGoogle": halaman login memanggil HarinGoogle.signIn(clientId)
 * untuk memilih akun Google lewat layar akun Android (bukan popup WebView yang diblokir Google).
 */
public class GoogleBridge {
    static WebView target;
    private final WebView view;

    public GoogleBridge(WebView view) {
        this.view = view;
        target = view;
    }

    @JavascriptInterface
    public void signIn(String webClientId) {
        Intent i = new Intent(view.getContext(), GoogleAuthActivity.class);
        i.putExtra(GoogleAuthActivity.EXTRA_CLIENT_ID, webClientId == null ? "" : webClientId);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        view.getContext().startActivity(i);
    }

    /** Mengirim token ke halaman login (atau pesan galat) lewat fungsi JavaScript yang sudah ada. */
    static void deliver(final String idToken, final String error) {
        final WebView w = target;
        if (w == null) return;
        final String js = idToken != null
                ? "if(window.hfmpGoogle){hfmpGoogle({credential:'" + idToken + "'});}"
                : "if(window.hfmpGoogleError){hfmpGoogleError('" + escape(error) + "');}";
        w.post(() -> w.evaluateJavascript(js, null));
    }

    private static String escape(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("'", "\\'").replace("\n", " ");
    }
}
