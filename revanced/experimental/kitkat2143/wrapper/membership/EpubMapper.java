package me.hegelty.kitkatwrapper;

import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import com.taobao.android.dexposed.DexposedBridge;
import com.taobao.android.dexposed.XC_MethodHook;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.HashMap;

/** Reuse Jackson's type metadata within one attached EPUB reader on KitKat. */
final class EpubMapper {
    private static final String EXT = "com.fasterxml.jackson.module.kotlin.ExtensionsKt";
    private static final String FACTORY = "jacksonObjectMapper";
    private static final String BRIDGE = "com.taobao.android.dexposed.DexposedBridge";
    private static final String MODEL = "kr.co.millie.core.epubbase.model.";
    private static final String EXTRA = EpubMapper.class.getName();
    private static EpubMapper active;

    // The model constructors and their JSON writers have separate defaults.
    // Check only the immediate caller. A model deeper on the stack does not
    // qualify nested code (e.g. a custom deserializer) for reuse.
    static String site(StackTraceElement[] stack) {
        boolean dispatched = false;
        for (StackTraceElement frame : stack) {
            String name = frame.getClassName();
            String method = frame.getMethodName();
            if (!dispatched) {
                if (BRIDGE.equals(name) && "handleHookedMethod".equals(method)) dispatched = true;
                continue;
            }
            // Dalvik can include a frame for the hooked factory itself.
            if (EXT.equals(name) && FACTORY.equals(method)) continue;
            if (!name.startsWith(MODEL)) return null;
            String model = name.substring(MODEL.length());
            if ("<init>".equals(method) && ("PageLocation".equals(model) || "Book".equals(model)
                    || "BookToc".equals(model) || "BookMetadata".equals(model)
                    || "ContentEvent".equals(model) || "PreloadData".equals(model))) return model;
            if ("getToJson".equals(method) && "PreloadData".equals(model)) return "PreloadData.getToJson";
            return null;
        }
        return null;
    }

    private final HashMap<String, Slot> sites = new HashMap<>();

    Slot slot(String name) {
        Slot slot = sites.get(name);
        if (slot == null) sites.put(name, slot = new Slot());
        return slot;
    }

    static final class Slot {
        private Object mapper, writerConfig, readerConfig;
        private boolean disabled;

        void remember(Object value, Method writer, Method reader) {
            if (disabled || mapper != null || value == null) return;
            try {
                writerConfig = writer.invoke(value);
                readerConfig = reader.invoke(value);
                if (writerConfig != null && readerConfig != null) mapper = value;
                else disable();
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                disable();
            }
        }

        Object reuse(Method writer, Method reader) {
            if (mapper == null) return null;
            try {
                if (writer.invoke(mapper) == writerConfig && reader.invoke(mapper) == readerConfig) return mapper;
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // Fall through to the original factory for the rest of this reader.
            }
            disable();
            return null;
        }

        private void disable() {
            disabled = true;
            mapper = writerConfig = readerConfig = null;
        }
    }

    // Only the UI thread owns the current session. Do not retain the decor,
    // any parsed objects, serialized arguments or the caller's return data.
    static void attach(View decor) {
        decor.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            private final EpubMapper session = new EpubMapper();
            @Override public void onViewAttachedToWindow(View view) {
                active = session;
            }
            @Override public void onViewDetachedFromWindow(View view) {
                if (active == session) active = null;
                session.sites.clear();
                view.removeOnAttachStateChangeListener(this);
            }
        });
    }

    private boolean requested;

    // These two methods run only on the UI thread. If a touch arrives first,
    // it creates its own mapper immediately and always wins the race.
    boolean requestTouch(Slot source) {
        if (requested || source == null || source != sites.get("Book") || sites.containsKey("ContentEvent")) {
            return false;
        }
        requested = true;
        return true;
    }

    void offerTouch(EpubMapper current, Slot ready) {
        if (current == this && requested && !sites.containsKey("ContentEvent")) sites.put("ContentEvent", ready);
    }

    // The first Book arrives when the viewer has metadata. Prepare the
    // default reader for the first touch without parsing a synthetic event.
    // Never publish the worker's mapper until Jackson finishes configuring it.
    private void prepareTouch(ClassLoader loader, Method factory, Method writer, Method reader) {
        Handler ui = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            try {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
                Class<?> event = loader.loadClass(MODEL + "ContentEvent$EventJsonWrapper");
                Class<?> mapper = factory.getReturnType();
                Method readerFor = mapper.getMethod("readerFor", Class.class);
                Object instance = factory.invoke(null);
                if (instance == null || instance.getClass() != mapper) return;
                Slot ready = new Slot();
                ready.remember(instance, writer, reader);
                readerFor.invoke(instance, event);
                if (ready.reuse(writer, reader) == instance) ui.post(() -> offerTouch(active, ready));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                // An optional preparation failure leaves the ordinary first call intact.
            }
        }, "EpubEvent").start();
    }

    static void install(ClassLoader loader) throws ReflectiveOperationException {
        if (Build.VERSION.SDK_INT != 19) return;
        Class<?> mapper = loader.loadClass("com.fasterxml.jackson.databind.ObjectMapper");
        Method factory = loader.loadClass(EXT).getDeclaredMethod(FACTORY);
        if (factory.getReturnType() != mapper || !Modifier.isStatic(factory.getModifiers())) return;
        Method writer = mapper.getMethod("getSerializationConfig");
        Method reader = mapper.getMethod("getDeserializationConfig");
        DexposedBridge.hookMethod(factory, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                if (Looper.myLooper() != Looper.getMainLooper() || active == null) return;
                String name = site(Thread.currentThread().getStackTrace());
                if (name == null) return;
                Slot slot = active.slot(name);
                Object instance = slot.reuse(writer, reader);
                if (instance != null) param.setResult(instance);
                else param.setObjectExtra(EXTRA, slot);
            }

            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (Looper.myLooper() != Looper.getMainLooper() || active == null || param.hasThrowable()) return;
                Slot slot = (Slot) param.getObjectExtra(EXTRA);
                Object result = param.getResult();
                if (slot != null && result != null && result.getClass() == mapper) {
                    slot.remember(result, writer, reader);
                    if (active.requestTouch(slot)) active.prepareTouch(loader, factory, writer, reader);
                }
            }
        });
    }
}
