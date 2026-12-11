package me.hegelty.kitkatwrapper;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.util.Log;
import me.crema.millietls.TlsInstaller;

/** Installs process-local compatibility code during ordinary application startup. */
public class LocaleProvider extends ContentProvider {
    @Override public boolean onCreate() {
        if (Build.VERSION.SDK_INT != 19) return true;
        Context context = getContext();
        TlsInstaller.install();
        try {
            Log.i("MillieLocaleHook", "startupInstalled=" + install(context));
        } catch (ReflectiveOperationException | LinkageError e) {
            Log.e("MillieLocaleHook", "Startup hook failed", e);
        }
        return true;
    }

    protected boolean install(Context context) throws ReflectiveOperationException {
        Class<?> target = Class.forName("androidx.appcompat.app.AppCompatDelegateImpl$Api21Impl",
                false, context.getClassLoader());
        return LocaleHook.install(context, target) != null;
    }

    @Override public String getType(Uri uri) { return null; }
    @Override public Cursor query(Uri uri, String[] cols, String sel, String[] args, String order) {
        throw new UnsupportedOperationException();
    }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String sel, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String sel, String[] args) {
        throw new UnsupportedOperationException();
    }
}
