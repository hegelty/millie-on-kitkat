import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicReference;

/** Run with app_process and the tested APK's classes4.dex on its class path. */
public final class Dalvik22RuntimeTest {
    public static void main(String[] args) throws Exception {
        Class<?> helper = Class.forName("kotlinx.coroutines.CoroutineId$$ExternalSyntheticBackport0");
        check(((Integer) helper.getMethod("m").invoke(null)) == 65536);
        Method hashLong = helper.getMethod("m", long.class);
        for (long value : new long[]{0, 1L << 32, -1L, Long.MIN_VALUE, 0x1234567887654321L}) {
            check(((Integer) hashLong.invoke(null, value)) == (int) (value ^ (value >>> 32)));
        }
        Method hashBoolean = helper.getMethod("m", boolean.class);
        check(((Integer) hashBoolean.invoke(null, true)) == 1231);
        check(((Integer) hashBoolean.invoke(null, false)) == 1237);
        Object before = new Object();
        Object after = new Object();
        AtomicReference<Object> ref = new AtomicReference<Object>(before);
        Method exchange = helper.getMethod("m", AtomicReference.class, Object.class, Object.class);
        check((Boolean) exchange.invoke(null, ref, before, after));
        check(ref.get() == after);
        check(!(Boolean) exchange.invoke(null, ref, before, null));
        check(ref.get() == after);
        System.out.println("Dalvik 2.2 helper checks passed");
    }

    private static void check(boolean condition) {
        if (!condition) throw new AssertionError();
    }
}
