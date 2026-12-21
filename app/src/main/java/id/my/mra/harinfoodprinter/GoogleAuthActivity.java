package id.my.mra.harinfoodprinter;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

import com.google.android.gms.auth.api.signin.GoogleSignIn;
import com.google.android.gms.auth.api.signin.GoogleSignInAccount;
import com.google.android.gms.auth.api.signin.GoogleSignInClient;
import com.google.android.gms.auth.api.signin.GoogleSignInOptions;
import com.google.android.gms.common.api.ApiException;

/** Tanpa tampilan: membuka pemilih akun Google Android (layar penuh), lalu mengirim ID token ke halaman login. */
public class GoogleAuthActivity extends Activity {
    static final String EXTRA_CLIENT_ID = "client_id";
    private static final int REQ = 7301;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String cid = getIntent().getStringExtra(EXTRA_CLIENT_ID);
        if (cid == null || cid.isEmpty()) {
            GoogleBridge.deliver(null, "Login Google belum disiapkan di server");
            finish();
            return;
        }
        if (savedInstanceState != null) return; // jangan membuka pemilih lagi setelah layar berputar
        GoogleSignInOptions gso = new GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                .requestEmail()
                .requestIdToken(cid)
                .build();
        GoogleSignInClient client = GoogleSignIn.getClient(this, gso);
        // Lupakan akun Google yang dipakai sebelumnya, lalu tampilkan pemilih akun baru.
        // Dipanggil apa pun hasil signOut, supaya login tidak tertahan.
        client.signOut().addOnCompleteListener(t -> startActivityForResult(client.getSignInIntent(), REQ));
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ) return;
        try {
            GoogleSignInAccount acc = GoogleSignIn.getSignedInAccountFromIntent(data).getResult(ApiException.class);
            String token = acc == null ? null : acc.getIdToken();
            if (token == null || token.isEmpty()) {
                GoogleBridge.deliver(null, "Token Google tidak tersedia. Periksa Client ID Android");
            } else {
                GoogleBridge.deliver(token, null);
            }
        } catch (ApiException e) {
            int c = e.getStatusCode();
            String msg;
            if (c == 12501) msg = "Login Google dibatalkan";
            else if (c == 10) msg = "Login Google belum dikonfigurasi (kode 10). Periksa SHA-1 dan nama paket di Google Cloud";
            else msg = "Login Google gagal (kode " + c + ")";
            GoogleBridge.deliver(null, msg);
        } catch (Exception e) {
            GoogleBridge.deliver(null, "Login Google gagal. Coba lagi");
        } finally {
            finish();
        }
    }
}
