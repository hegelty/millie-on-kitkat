package me.hegelty.kitkatwrapper;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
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
    // changes run on the UI thread. The worker can see a pause or handoff.
    static final class Shelf {
        private WeakReference<Object> owner;
        private volatile EpubMapper pending;
        private boolean first = true;
        private volatile BitmapDrawable[] icons;
        private volatile boolean paused;

        EpubMapper begin(Object activity) {
            if (owner != null && owner.get() == activity) return null;
            if (pending != null) pending.stop();
            icons = null;
            paused = false;
            owner = new WeakReference<>(activity);
            pending = new EpubMapper();
            return pending;
        }

        boolean startIcons(EpubMapper session) {
            if (!first || session == null || pending != session || paused) return false;
            first = false;
            icons = new BitmapDrawable[ICONS.length];
            return true;
        }

        boolean preparingFrame(EpubMapper session) {
            return session != null && session == pending && !paused;
        }

        EpubMapper binding(EpubMapper attached) {
            // Binding can happen just before or just after window attachment.
            EpubMapper reader = pending == null ? attached : pending;
            return reader != null && !reader.stopped ? reader : null;
        }

        void pause(Object activity) {
            if (owner != null && owner.get() == activity) paused = true;
        }

        BitmapDrawable[] loadingIcons(EpubMapper session) {
            return !paused && session == pending ? icons : null;
        }

        void end(Object activity) {
            if (owner == null || owner.get() != activity) return;
            pending.stop();
            pending = null;
            icons = null;
            owner = null;
        }

        EpubMapper take() {
            EpubMapper session = pending;
            pending = null;
            icons = null;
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

    private Runnable pendingEvent;
    private boolean requested;
    private Bitmap loadingFrame;
    private int loadingId;

    // Like the binding itself, publication and consumption run on the UI thread.
    static Bitmap takeLoadingFrame(int id) {
        EpubMapper reader = SHELF.binding(active);
        if (reader == null || id == 0 || reader.loadingId != id) return null;
        Bitmap result = reader.loadingFrame;
        reader.loadingFrame = null;
        return result != null && !result.isRecycled() ? result : null;
    }

    // The progress view is attached to one reader. A late title from an
    // older window must never start work for its replacement.
    static Runnable afterLayout() {
        EpubMapper owner = active;
        return () -> {
            if (owner != null) owner.loaded(active);
        };
    }

    // Schedule the event mapper only after a real Book has been created.
    // Keep its allocations off the opening path. An early touch still
    // takes the normal factory path and always wins the slot.
    void deferEvent(Slot source, Runnable prepare) {
        if (source == null || source != sites.get("Book") || stopped || requested
                || pendingEvent != null || sites.containsKey("ContentEvent")) return;
        pendingEvent = prepare;
    }

    void loaded(EpubMapper current) {
        Runnable job = pendingEvent;
        pendingEvent = null;
        if (this != current || job == null || stopped || sites.containsKey("ContentEvent")) return;
        requested = true;
        job.run();
    }

    void offerTouch(EpubMapper current, Slot ready) {
        if (requested) offer(current, "ContentEvent", ready);
    }

    void stop() {
        stopped = true;
        pendingEvent = null;
        loadingFrame = null;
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

    // These are shared UI bitmaps from the bundled 2.14.3 reader layouts.
    // Android keeps weak drawable state per Resources. Use the shelf's
    // Resources, which the reader shares, and let normal inflation do the
    // lookup. Drop the strong references at window attachment or shelf exit.
    private static final String[] ICONS = {
        "ic_epub_bookmark_done", "ic_epub_arrow_left", "ic_epub_bookmark",
        "viewer_epub_seekbar_history_undo", "ic_epub_history_back", "ic_epub_toc",
        "ic_epub_toc_right", "ic_epub_search", "ic_epub_bookmark_list", "ic_epub_viewer_setting",
        "ic_epub_highlight", "ic_epub_font_setting", "ic_epub_add_font", "ic_epub_close",
        "ic_epub_setting_font", "ic_epub_setting_left", "ic_epub_setting_right",
        "ic_epub_setting_font_size", "ic_epub_setting_minus", "ic_epub_setting_plus",
        "ic_epub_setting_align", "ic_epub_setting_line_gap", "ic_paragraph_space",
        "ic_epub_setting_vertical_padding", "ic_epub_setting_horizontal_padding",
        "ic_page_direction", "ic_bottom_add_on", "ic_epub_setting_checked", "ic_epub_setting_unchecked"
    };

    private static void warmIcons(EpubMapper session, Resources res, String pkg) {
        int remaining = 512 * 1024;
        for (int i = 0; i < ICONS.length; ++i) {
            BitmapDrawable[] keep = SHELF.loadingIcons(session);
            if (keep == null) return;
            try {
                int id = res.getIdentifier(ICONS[i], "mipmap", pkg);
                if (id == 0) continue;
                Drawable icon = res.getDrawable(id);
                if (!(icon instanceof BitmapDrawable)) continue;
                Bitmap bitmap = ((BitmapDrawable) icon).getBitmap();
                if (bitmap == null || bitmap.isRecycled()) continue;
                int bytes = bitmap.getAllocationByteCount();
                if (bytes <= 0 || bytes > remaining) return;
                remaining -= bytes;
                keep[i] = (BitmapDrawable) icon;
            } catch (RuntimeException ignored) {
                // Inflation will handle any missing or reconfigured resource.
            }
        }
    }

    // Each call site gets a fresh default mapper. Only prepare Jackson type
    // metadata, with no arguments, book contents or model data.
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
                    EpubMapper current = SHELF.preparing(owner) ? owner : active;
                    if (touch) owner.offerTouch(current, slot);
                    else owner.offer(current, site, slot);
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

        // The API 19 reader holds this illustration still. Prepare one
        // frame on the existing worker without retaining any activity.
        private void warmFrame(EpubMapper owner, Resources resources, String pkg) {
            if (Build.VERSION.SDK_INT != 19 || !SHELF.preparingFrame(owner)) return;
            try {
                int id = resources.getIdentifier("progress_loading", "raw", pkg);
                if (id == 0) return;
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inScaled = false;
                Bitmap frame = BitmapFactory.decodeResource(resources, id, options);
                if (frame == null || frame.getWidth() != 272 || frame.getHeight() != 173 ||
                        frame.getAllocationByteCount() > 192 * 1024) return;
                ui.post(() -> {
                    if (SHELF.preparingFrame(owner)) {
                        owner.loadingId = id;
                        owner.loadingFrame = frame;
                    }
                });
            } catch (RuntimeException ignored) {
                // A miss uses the regular image binding.
            }
        }

        void shelf(EpubMapper owner, Resources resources, String pkg) {
            boolean cold = SHELF.startIcons(owner);
            new Thread(() -> {
                setPriority(android.os.Process.THREAD_PRIORITY_DEFAULT + 1);
                if (cold) warmIcons(owner, resources, pkg);
                warmFrame(owner, resources, pkg);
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
            private void prepareShelf(Activity activity) {
                if (!shelf(activity)) return;
                EpubMapper session = SHELF.begin(activity);
                if (session != null) preparation.shelf(session, activity.getResources(), activity.getPackageName());
            }
            // Begin type discovery during the first shelf's creation.
            // begin() ignores its matching resume and handles later returns.
            @Override public void onActivityCreated(Activity activity, Bundle state) { prepareShelf(activity); }
            @Override public void onActivityResumed(Activity activity) { prepareShelf(activity); }
            @Override public void onActivityStarted(Activity activity) {}
            @Override public void onActivityStopped(Activity activity) { SHELF.end(activity); }
            @Override public void onActivityPaused(Activity activity) { SHELF.pause(activity); }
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
                    EpubMapper owner = active;
                    owner.deferEvent(slot, () -> preparation.touch(owner));
                }
            }
        });
        Context app = context.getApplicationContext();
        if (app instanceof Application) listen((Application) app, preparation);
    }
}
