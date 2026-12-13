package me.hegelty.kitkatwrapper;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import com.taobao.android.dexposed.DexposedBridge;
import com.taobao.android.dexposed.XC_MethodHook;
import java.lang.ref.WeakReference;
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
    private static final Shelf SHELF = new Shelf();
    private volatile boolean stopped;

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
            if ("getToJson".equals(method) && ("PreloadData".equals(model) || "PageLocation".equals(model))) {
                return model + ".getToJson";
            }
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
        private boolean releasePreparedWriter;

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

        // Keep the shelf's page-location writer alive up to the opening
        // write. Leave this slot in the session so late preparation cannot
        // replace it. A second write can cache a normal factory result.
        Object forCall(Method writer, Method reader) {
            Object instance = reuse(writer, reader);
            if (releasePreparedWriter) {
                releasePreparedWriter = false;
                mapper = writerConfig = readerConfig = null;
            }
            return instance;
        }

        private void disable() {
            disabled = true;
            mapper = writerConfig = readerConfig = null;
        }
    }

    // A returning shelf can be started before the previous reader's
    // window detaches. Keep its work separate from that reader. Lifecycle
    // changes run on the UI thread. The worker only reads pending.
    static final class Shelf {
        private WeakReference<Object> owner;
        private volatile EpubMapper pending;

        EpubMapper begin(Object activity) {
            if (owner != null && owner.get() == activity) return null;
            if (pending != null) pending.stop();
            owner = new WeakReference<>(activity);
            pending = new EpubMapper();
            return pending;
        }

        void end(Object activity) {
            if (owner == null || owner.get() != activity) return;
            pending.stop();
            pending = null;
            owner = null;
        }

        EpubMapper take() {
            EpubMapper session = pending;
            pending = null;
            owner = null;
            return session != null ? session : new EpubMapper();
        }

        boolean preparing(EpubMapper session) {
            return pending == session;
        }
    }

    // Only the UI thread owns the current session. Do not retain the decor,
    // any parsed objects, serialized arguments or the caller's return data.
    static void attach(View decor) {
        View.OnAttachStateChangeListener listener = new View.OnAttachStateChangeListener() {
            private EpubMapper session;
            @Override public void onViewAttachedToWindow(View view) {
                if (session != null) return;
                session = SHELF.take();
                active = session;
            }
            @Override public void onViewDetachedFromWindow(View view) {
                if (active == session) active = null;
                if (session != null) session.stop();
                view.removeOnAttachStateChangeListener(this);
            }
        };
        decor.addOnAttachStateChangeListener(listener);
        if (Build.VERSION.SDK_INT == 19 && decor.isAttachedToWindow()) listener.onViewAttachedToWindow(decor);
    }

    private boolean requested;

    // These two methods run only on the UI thread. If a touch arrives first,
    // it creates its own mapper immediately and always wins the race.
    boolean requestTouch(Slot source) {
        if (stopped || requested || source == null || source != sites.get("Book") || sites.containsKey("ContentEvent")) {
            return false;
        }
        requested = true;
        return true;
    }

    void offerTouch(EpubMapper current, Slot ready) {
        if (requested) offer(current, "ContentEvent", ready);
    }

    void stop() {
        stopped = true;
        sites.clear();
    }

    // A real call always wins. A late job belongs only to the shelf session
    // that requested it or to the reader that adopted that same session.
    void offer(EpubMapper current, String site, Slot ready) {
        if (!stopped && current == this && !sites.containsKey(site)) {
            ready.releasePreparedWriter = "PageLocation.getToJson".equals(site);
            sites.put(site, ready);
        }
    }

    // Each call site gets a fresh default mapper. The worker builds only
    // Jackson type metadata, with no arguments, book contents or model data.
    private static final class Preparation {
        final ClassLoader loader;
        final Method factory, writer, reader;
        final Handler ui = new Handler(Looper.getMainLooper());

        Preparation(ClassLoader loader, Method factory, Method writer, Method reader) {
            this.loader = loader;
            this.factory = factory;
            this.writer = writer;
            this.reader = reader;
        }

        void prepare(EpubMapper owner, String site, String method, String type) {
            // Never start another shelf job after the reader takes over.
            boolean touch = "ContentEvent".equals(site);
            if (owner.stopped || (!touch && !SHELF.preparing(owner))) return;
            try {
                Class<?> model = loader.loadClass(MODEL + type);
                Class<?> mapper = factory.getReturnType();
                Method configure = mapper.getMethod(method, Class.class);
                Object instance = factory.invoke(null);
                if (instance == null || instance.getClass() != mapper) return;
                Slot slot = new Slot();
                slot.remember(instance, writer, reader);
                configure.invoke(instance, model);
                if (owner.stopped || slot.reuse(writer, reader) != instance) return;
                ui.post(() -> {
                    if (touch) owner.offerTouch(active, slot);
                    else owner.offer(SHELF.preparing(owner) ? owner : active, site, slot);
                });
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                // Leave this call site to the normal factory.
            }
        }

        void touch(EpubMapper owner) {
            new Thread(() -> {
                setPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
                prepare(owner, "ContentEvent", "readerFor", "ContentEvent$EventJsonWrapper");
            }, "EpubEvent").start();
        }

        void shelf(EpubMapper owner) {
            new Thread(() -> {
                setPriority(android.os.Process.THREAD_PRIORITY_DEFAULT + 1);
                prepare(owner, "PreloadData", "readerFor", "PreloadData$PreloadDataJsonWrapper");
                prepare(owner, "PageLocation", "readerFor", "PageLocation$LocationJsonWrapper");
                prepare(owner, "PageLocation.getToJson", "writerFor", "PageLocation$LocationJsonWrapper");
                prepare(owner, "PreloadData.getToJson", "writerFor", "PreloadData$PreloadDataJsonWrapper");
                prepare(owner, "BookMetadata", "readerFor", "BookMetadata$BookMetadataJsonWrapper");
                // The caller supplies the list type. Only prepare its element.
                prepare(owner, "BookToc", "readerFor", "BookTocItem");
            }, "EpubTypes").start();
        }

        private static void setPriority(int priority) {
            try {
                android.os.Process.setThreadPriority(priority);
            } catch (SecurityException ignored) {
                // A device may refuse a change to this thread's priority.
            }
        }
    }

    private static void listen(Application app, Preparation preparation) {
        app.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            private boolean shelf(Activity activity) {
                return "kr.co.millie.eink.bookshelf.BookshelfActivity".equals(activity.getClass().getName());
            }
            @Override public void onActivityResumed(Activity activity) {
                if (!shelf(activity)) return;
                EpubMapper session = SHELF.begin(activity);
                if (session != null) preparation.shelf(session);
            }
            @Override public void onActivityCreated(Activity activity, Bundle state) {}
            @Override public void onActivityStarted(Activity activity) {}
            @Override public void onActivityStopped(Activity activity) { SHELF.end(activity); }
            @Override public void onActivityPaused(Activity activity) {}
            @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) {}
            @Override public void onActivityDestroyed(Activity activity) { SHELF.end(activity); }
        });
    }

    static void install(ClassLoader loader, Context context) throws ReflectiveOperationException {
        if (Build.VERSION.SDK_INT != 19) return;
        Class<?> mapper = loader.loadClass("com.fasterxml.jackson.databind.ObjectMapper");
        Method factory = loader.loadClass(EXT).getDeclaredMethod(FACTORY);
        if (factory.getReturnType() != mapper || !Modifier.isStatic(factory.getModifiers())) return;
        Method writer = mapper.getMethod("getSerializationConfig");
        Method reader = mapper.getMethod("getDeserializationConfig");
        Preparation preparation = new Preparation(loader, factory, writer, reader);
        DexposedBridge.hookMethod(factory, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                if (Looper.myLooper() != Looper.getMainLooper() || active == null) return;
                String name = site(Thread.currentThread().getStackTrace());
                if (name == null) return;
                Slot slot = active.slot(name);
                Object instance = slot.forCall(writer, reader);
                if (instance != null) param.setResult(instance);
                else param.setObjectExtra(EXTRA, slot);
            }

            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (Looper.myLooper() != Looper.getMainLooper() || active == null || param.hasThrowable()) return;
                Slot slot = (Slot) param.getObjectExtra(EXTRA);
                Object result = param.getResult();
                if (slot != null && result != null && result.getClass() == mapper) {
                    slot.remember(result, writer, reader);
                    if (active.requestTouch(slot)) preparation.touch(active);
                }
            }
        });
        Context app = context.getApplicationContext();
        if (app instanceof Application) listen((Application) app, preparation);
    }
}
