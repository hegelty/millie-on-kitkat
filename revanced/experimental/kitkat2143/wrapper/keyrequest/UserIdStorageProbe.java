package me.hegelty.kitkatwrapper;

import android.content.Context;
import android.os.Build;
import android.util.Log;
import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/** Real DAO and key agent; fixed synthetic record in a separate, named Room database. */
public final class UserIdStorageProbe {
    private static final String DB = "kitkat-synthetic-id-probe.db";
    private static final String ID = "synthetic-room-id-2143";
    private static final String TAG = "MillieIdStorage";

    public static void start(Context context, Object agent) {
        Context app = context.getApplicationContext();
        new Thread(() -> {
            try {
                run(app, agent);
            } catch (Exception | LinkageError e) {
                Throwable cause = e;
                while (cause instanceof InvocationTargetException && cause.getCause() != null) {
                    cause = cause.getCause();
                }
                Log.e(TAG, "fixture failed: " + cause.getClass().getName());
            }
        }, "synthetic-id-storage").start();
    }

    private static void run(Context context, Object agent) throws ReflectiveOperationException, IOException {
        ClassLoader owner = agent.getClass().getClassLoader();
        String pkg = "kr.co.millie.eink.core.database.";
        Class<?> dbClass = owner.loadClass(pkg + "UserInfoDatabase");
        Class<?> rowClass = owner.loadClass(pkg + "entity.UserInfoEntity");
        Class<?> daoClass = owner.loadClass(pkg + "dao.UserInfoDao");
        Class<?> room = owner.loadClass("androidx.room.Room");
        Method builder = room.getMethod("databaseBuilder", Context.class, Class.class, String.class);
        Object config = builder.invoke(null, context, dbClass, DB);
        Object db = config.getClass().getMethod("build").invoke(config);
        try {
            Object dao = dbClass.getMethod("userInfoDao").invoke(db);
            Method read = daoClass.getMethod("getUserInfo");
            Object row = read.invoke(dao);
            boolean reopen = row != null;
            if (!reopen) {
                String encoded = (String) agent.getClass().getMethod("encrypt", String.class).invoke(agent, ID);
                boolean same = ID.equals(encoded);
                if (encoded == null || encoded.isEmpty() || same != (Build.VERSION.SDK_INT == 19)) {
                    throw new IllegalStateException("Unexpected synthetic encryption result");
                }
                if (!same && !ID.equals(agent.getClass().getMethod("decrypt", String.class).invoke(agent, encoded))) {
                    throw new IllegalStateException("Ciphertext did not round trip");
                }
                row = rowClass.getConstructor().newInstance();
                rowClass.getMethod("setUserId", String.class).invoke(row, encoded);
                daoClass.getMethod("insert", rowClass).invoke(dao, row);
                row = read.invoke(dao);
            }
            String stored = (String) rowClass.getMethod("getUserId").invoke(row);
            boolean same = ID.equals(stored);
            if (same != (Build.VERSION.SDK_INT == 19) || stored == null || stored.isEmpty()) {
                throw new IllegalStateException("Unexpected stored ID");
            }
            boolean decrypted = !same && ID.equals(agent.getClass().getMethod("decrypt", String.class)
                    .invoke(agent, stored));
            if (!same && !decrypted) throw new IllegalStateException("Stored ID did not decrypt");
            Log.i(TAG, "reopen=" + reopen + " storedIdEqualsSyntheticPlaintext=" + same
                    + " distinctCiphertextDecrypted=" + decrypted);
        } finally {
            dbClass.getMethod("close").invoke(db);
        }
        File file = context.getDatabasePath(DB);
        File wal = new File(file.getPath() + "-wal");
        Log.i(TAG, "fixture database contains raw synthetic ID=" + containsMarker(file)
                + " walPresent=" + wal.exists() + " walContainsMarker=" + (wal.exists() && containsMarker(wal)));
    }

    /** Scan only the fixture's files. No file contents are logged or exported. */
    private static boolean containsMarker(File file) throws IOException {
        byte[] marker = ID.getBytes("US-ASCII");
        try (BufferedInputStream in = new BufferedInputStream(new FileInputStream(file))) {
            int next;
            while ((next = in.read()) != -1) {
                if (next != marker[0]) continue;
                in.mark(marker.length);
                int i = 1;
                while (i < marker.length && in.read() == marker[i]) i++;
                if (i == marker.length) return true;
                in.reset();
            }
            return false;
        }
    }
}
