package me.hegelty.kitkattls;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.util.Log;
import java.security.Provider;
import java.security.Security;
import javax.net.ssl.SSLContext;
import org.conscrypt.Conscrypt;

/** Registers the TLS implementation for the local app process before Application.onCreate. */
public final class TlsProvider extends ContentProvider {
    private static final String TAG = "MillieTls23";

    @Override public boolean onCreate() {
        if (Build.VERSION.SDK_INT != 19) return true;
        Log.i(TAG, "provider onCreate sdk=19");
        try {
            Provider provider = Conscrypt.newProvider();
            int position = Security.insertProviderAt(provider, 1);
            Log.i(TAG, "insert=" + position + " first=" + Security.getProviders()[0].getName()
                    + " tls=" + SSLContext.getInstance("TLS").getProvider().getName());
        } catch (Exception | LinkageError failure) {
            Log.e(TAG, "provider registration failed: " + failure.getClass().getName());
        }
        return true;
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) { return null; }
    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String selection, String[] args) { return 0; }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { return 0; }
}
