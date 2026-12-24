package me.hegelty.kitkatwrapper;

import android.content.Context;
import android.util.Log;
import dalvik.system.DexFile;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** One provider's synchronous hook registration. Never reuse optimized files across launches. */
final class KitKatAdapters {
    private Context source;
    private ClassLoader owner;
    private File input;
    private File optimized;
    private DexFile dex;

    Class<?> load(Context context, ClassLoader loader, String... names) throws ReflectiveOperationException {
        if (dex == null || source != context || owner != loader) {
            close();
            try {
                open(context, loader);
            } catch (IOException e) {
                throw new ReflectiveOperationException("Could not load KitKat AndroidX adapters", e);
            } finally {
                if (dex == null) close();
            }
        }
        Class<?> type = null;
        for (String name : names) {
            type = dex.loadClass(name, loader);
            if (type == null) throw new ClassNotFoundException(name);
        }
        return type;
    }

    private void open(Context context, ClassLoader loader) throws IOException {
        File dir = context.getDir("kitkat-androidx", Context.MODE_PRIVATE);
        input = File.createTempFile("builder", ".dex", dir);
        optimized = new File(input.getPath() + ".odex");
        try (InputStream in = context.getAssets().open("kitkat-androidx.dex");
                FileOutputStream out = new FileOutputStream(input)) {
            byte[] bytes = new byte[8192];
            int count;
            while ((count = in.read(bytes)) != -1) out.write(bytes, 0, count);
        }
        dex = DexFile.loadDex(input.getPath(), optimized.getPath(), 0);
        source = context;
        owner = loader;
    }

    void close() {
        try {
            if (dex != null) dex.close();
        } catch (IOException e) {
            Log.w("MillieUiCompat", "Could not close KitKat adapters", e);
        } finally {
            if (input != null) input.delete();
            if (optimized != null) optimized.delete();
            input = optimized = null;
            dex = null;
            source = null;
            owner = null;
        }
    }
}
