package me.hegelty.kitkatwrapper;

import android.database.Cursor;
import android.util.Log;
import com.taobao.android.dexposed.DexposedBridge;
import com.taobao.android.dexposed.XC_MethodHook;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/** KitKat compatibility for Room 2.7.2's SupportSQLite invalidation tracker. */
public final class RoomCompatProvider extends UiCompatProvider {
    private static final String QUERY_ONLY = "PRAGMA query_only";

    @Override protected void installVersionHooks(ClassLoader loader) throws ReflectiveOperationException {
        installTracker(loader);
    }

    static void installTracker(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> tracker = loader.loadClass("androidx.room.TriggerBasedInvalidationTracker");
        Class<?> connection = loader.loadClass("androidx.sqlite.SQLiteConnection");
        Class<?> support = loader.loadClass("androidx.room.driver.SupportSQLiteConnection");
        Class<?> database = loader.loadClass("androidx.sqlite.db.SupportSQLiteDatabase");
        Method getDatabase = support.getMethod("getDb");
        Method query = database.getMethod("query", String.class);
        Method readOnly = database.getMethod("isReadOnly");
        Method prepare = connection.getMethod("prepare", String.class);
        Method configure = tracker.getDeclaredMethod("configureConnection", connection);
        DexposedBridge.hookMethod(configure, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                Object original = param.args[0];
                if (!support.isInstance(original)) return;
                Object db = invoke(getDatabase, original);
                try (Cursor probe = (Cursor) invoke(query, db, QUERY_ONLY)) {
                    if (probe.getColumnCount() > 0) return;
                }
                // SQLite 3.7.11 has no query_only mode. Use this database's open mode.
                boolean read = (Boolean) invoke(readOnly, db);
                param.args[0] = Proxy.newProxyInstance(loader, new Class<?>[]{connection}, (proxy, method, args) -> {
                    if (method.equals(prepare) && QUERY_ONLY.equals(args[0])) {
                        return invoke(prepare, original, read ? "SELECT 1" : "SELECT 0");
                    }
                    return invoke(method, original, args);
                });
                Log.i("MillieRoom", "Tracker using database open mode, readOnly=" + read);
            }
            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (!param.hasThrowable()) Log.i("MillieRoom", "Tracker configured");
            }
        });
    }

    private static Object invoke(Method method, Object receiver, Object... args) throws Throwable {
        try {
            return method.invoke(receiver, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }
}
