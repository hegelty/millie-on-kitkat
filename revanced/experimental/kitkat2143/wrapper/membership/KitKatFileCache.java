package me.hegelty.kitkatwrapper;

import com.taobao.android.dexposed.DexposedBridge;
import com.taobao.android.dexposed.XC_MethodHook;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * Let KitKat readers use the EPUB file cache concurrently.
 *
 * The original getData method held a class-wide monitor while reading a file
 * and copying it through ByteArrayOutputStream. Large font entries blocked
 * image requests and allocated a second multi-megabyte buffer. Reads now use
 * a shared lock and one exact-sized array. Existing writes and removals keep
 * an exclusive lock, so a reader never observes a partially written entry.
 */
final class KitKatFileCache {
    private static final ReentrantReadWriteLock LOCK = new ReentrantReadWriteLock();
    private static final String LOCKED = KitKatFileCache.class.getName();

    private KitKatFileCache() {}

    static void install(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> storage = loader.loadClass("kr.co.millie.core.utils.FileCacheStorage");
        Field base = storage.getDeclaredField("mBasePath");
        base.setAccessible(true);

        DexposedBridge.hookMethod(storage.getDeclaredMethod("getData", String.class),
                new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) {
                        Object key = param.args[0];
                        if (!(key instanceof String)) return;
                        String path;
                        try {
                            path = (String) base.get(param.thisObject);
                        } catch (IllegalAccessException ignored) {
                            return;
                        }
                        if (path == null) return;
                        LOCK.readLock().lock();
                        param.setObjectExtra(LOCKED, Boolean.TRUE);
                        param.setResult(read(new File(path + key)));
                    }

                    @Override protected void afterHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(param.getObjectExtra(LOCKED))) {
                            param.setObjectExtra(LOCKED, null);
                            LOCK.readLock().unlock();
                        }
                    }
                });

        DexposedBridge.hookMethod(storage.getDeclaredMethod("insertData", String.class,
                byte[].class), exclusive());
        DexposedBridge.hookMethod(storage.getDeclaredMethod("removeData", String.class),
                exclusive());
        DexposedBridge.hookMethod(storage.getDeclaredMethod("removeAll"), exclusive());
    }

    private static XC_MethodHook exclusive() {
        return new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                LOCK.writeLock().lock();
                param.setObjectExtra(LOCKED, Boolean.TRUE);
            }

            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (Boolean.TRUE.equals(param.getObjectExtra(LOCKED))) {
                    param.setObjectExtra(LOCKED, null);
                    LOCK.writeLock().unlock();
                }
            }
        };
    }

    // The file cache is private to the app. Missing or unreadable entries have
    // the same null result as the original implementation.
    static byte[] read(File file) {
        long length = file.length();
        if (length < 0 || length > Integer.MAX_VALUE) return null;
        byte[] data = new byte[(int) length];
        int offset = 0;
        try (FileInputStream input = new FileInputStream(file)) {
            while (offset < data.length) {
                int count = input.read(data, offset, data.length - offset);
                if (count < 0) return null;
                offset += count;
            }
            return offset == data.length ? data : null;
        } catch (IOException ignored) {
            return null;
        }
    }
}
