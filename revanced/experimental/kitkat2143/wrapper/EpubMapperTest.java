package me.hegelty.kitkatwrapper;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Host check. Only android.jar and the experiment's bridge.jar are needed. */
public final class EpubMapperTest {
    private static final String MODEL = "kr.co.millie.core.epubbase.model.";
    private static final StackTraceElement DISPATCH = frame(
            "com.taobao.android.dexposed.DexposedBridge", "handleHookedMethod");
    private static final StackTraceElement FACTORY = frame(
            "com.fasterxml.jackson.module.kotlin.ExtensionsKt", "jacksonObjectMapper");

    private static StackTraceElement frame(String name, String method) {
        return new StackTraceElement(name, method, null, -1);
    }

    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }

    private static String site(StackTraceElement... stack) {
        return EpubMapper.site(stack);
    }

    public static final class Mapper {
        Object writer = new Object(), reader = new Object();
        boolean fail;
        public Object getWriter() { return writer; }
        public Object getReader() {
            if (fail) throw new IllegalStateException();
            return reader;
        }
    }

    private static void preparation() {
        // A missing or early progress title must not make the actual
        // event wait for preparation or allow it to replace a real slot.
        for (boolean earlyTitle : new boolean[]{false, true}) {
            EpubMapper owner = new EpubMapper();
            if (earlyTitle) owner.loaded(owner);
            owner.deferEvent(owner.slot("Book"), () -> { throw new AssertionError(); });
            EpubMapper.Slot real = owner.slot("ContentEvent");
            owner.loaded(owner);
            owner.offerTouch(owner, new EpubMapper.Slot());
            check(owner.slot("ContentEvent") == real);
            owner.stop();
        }

        // A real touch before load or while the job runs wins the slot.
        for (String mode : new String[]{"normal", "early", "during", "stopped",
                "replaced", "closed", "late", "noBook", "already"}) {
            EpubMapper.Shelf window = new EpubMapper.Shelf();
            EpubMapper owner = window.begin(new Object());
            EpubMapper next = new EpubMapper();
            EpubMapper.Slot prepared = new EpubMapper.Slot();
            EpubMapper.Slot real = null;
            int[] starts = {0};
            check(window.take() == owner);
            if (mode.equals("already")) real = owner.slot("ContentEvent");
            owner.deferEvent(owner.slot("PreloadData"), () -> { throw new AssertionError(); });
            if (!mode.equals("noBook")) {
                EpubMapper.Slot book = owner.slot("Book");
                owner.deferEvent(book, () -> starts[0]++);
                owner.deferEvent(book, () -> { throw new AssertionError(); });
            }
            check(starts[0] == 0);
            if (mode.equals("early")) real = owner.slot("ContentEvent");
            if (mode.equals("stopped")) owner.stop();
            owner.loaded(mode.equals("replaced") ? next : owner);
            owner.loaded(owner);
            boolean ran = mode.equals("normal") || mode.equals("during")
                    || mode.equals("closed") || mode.equals("late");
            check(starts[0] == (ran ? 1 : 0));
            if (mode.equals("during")) real = owner.slot("ContentEvent");
            if (mode.equals("closed")) owner.stop();
            owner.offerTouch(mode.equals("late") ? next : owner, prepared);
            check((owner.slot("ContentEvent") == prepared) == mode.equals("normal"));
            if (real != null) check(owner.slot("ContentEvent") == real);
            check(next.slot("ContentEvent") != prepared);
        }
    }

    private static void shelfPreparation() {
        EpubMapper shelf = new EpubMapper();
        EpubMapper.Slot prepared = new EpubMapper.Slot();
        shelf.offer(shelf, "PreloadData", prepared);
        check(shelf.slot("PreloadData") == prepared);
        EpubMapper.Slot firstWrite = shelf.slot("PreloadData.getToJson");
        check(firstWrite != prepared);
        shelf.offer(shelf, "PreloadData.getToJson", new EpubMapper.Slot());
        check(shelf.slot("PreloadData.getToJson") == firstWrite);
        EpubMapper next = new EpubMapper();
        shelf.offer(next, "PageLocation", prepared);
        check(shelf.slot("PageLocation") != prepared);
        check(next.slot("PageLocation") != prepared);
        shelf.offer(null, "BookMetadata", prepared);
        check(shelf.slot("BookMetadata") != prepared);
        shelf.stop();
        shelf.offer(shelf, "BookToc", prepared);
        check(shelf.slot("BookToc") != prepared);
        check(shelf.slot("PreloadData") != prepared);
    }

    private static void loadingFrameLifecycle() {
        EpubMapper.Shelf shelf = new EpubMapper.Shelf();
        Object activity = new Object();
        check(shelf.binding(null) == null && !shelf.preparingFrame(null));
        EpubMapper first = shelf.begin(activity);
        check(shelf.preparingFrame(first) && shelf.binding(null) == first);
        shelf.pause(activity);
        check(!shelf.preparingFrame(first) && shelf.binding(null) == first);
        check(shelf.take() == first && shelf.binding(first) == first);
        EpubMapper second = shelf.begin(activity);
        check(shelf.preparingFrame(second) && shelf.binding(first) == second);
        check(!shelf.preparingFrame(first));
        first.stop();
        check(shelf.binding(first) == second);
        shelf.end(activity);
        check(!shelf.preparingFrame(second) && shelf.binding(first) == null);
    }

    private static void firstShelfIcons() {
        for (String path : new String[]{"attach", "pause", "stop", "replace"}) {
            EpubMapper.Shelf shelf = new EpubMapper.Shelf();
            Object activity = new Object();
            EpubMapper session = shelf.begin(activity);
            check(!shelf.startIcons(new EpubMapper()));
            check(shelf.startIcons(session));
            Object[] first = shelf.loadingIcons(session);
            check(first != null && first.length == 29);
            shelf.pause(new Object());
            check(!shelf.startIcons(session) && shelf.loadingIcons(session) == first);
            check(shelf.loadingIcons(new EpubMapper()) == null);
            if ("attach".equals(path)) check(shelf.take() == session);
            if ("pause".equals(path)) {
                shelf.pause(activity);
                check(shelf.preparing(session));
            }
            if ("stop".equals(path)) shelf.end(activity);
            Object replacement = new Object();
            EpubMapper next = "replace".equals(path) ? shelf.begin(replacement) : null;
            check(shelf.loadingIcons(session) == null);
            if (next == null) next = shelf.begin(replacement);
            check(!shelf.startIcons(next) && shelf.loadingIcons(next) == null);
        }
    }

    private static void shelfLifecycle() {
        EpubMapper.Shelf shelf = new EpubMapper.Shelf();
        Object first = new Object(), second = new Object();
        EpubMapper reader = shelf.begin(first);
        check(reader != null && shelf.preparing(reader));
        check(shelf.begin(first) == null && shelf.begin(first) == null);
        EpubMapper.Slot ready = new EpubMapper.Slot();
        reader.offer(reader, "PreloadData", ready);
        check(shelf.take() == reader && !shelf.preparing(reader));
        shelf.end(first);
        check(reader.slot("PreloadData") == ready);

        // Returning through Resume while the old reader still owns
        // its decor must not adopt its slots or lose the new preparation.
        EpubMapper returning = shelf.begin(first);
        check(returning != null && returning != reader);
        reader.stop();
        check(shelf.begin(first) == null && shelf.preparing(returning));
        returning.offer(returning, "BookMetadata", ready);
        check(shelf.take() == returning);
        check(returning.slot("PreloadData") != ready && returning.slot("BookMetadata") == ready);
        check(shelf.take() != returning);

        // A stale Stop or Destroy cannot cancel a newer activity's worker.
        EpubMapper old = shelf.begin(first);
        EpubMapper next = shelf.begin(second);
        old.offer(old, "BookToc", ready);
        check(old.slot("BookToc") != ready);
        shelf.end(first);
        check(shelf.preparing(next));
        shelf.end(second);
        shelf.end(second);
        next.offer(next, "BookToc", ready);
        check(!shelf.preparing(next) && next.slot("BookToc") != ready);
        check(shelf.take() != next);

        EpubMapper interrupted = shelf.begin(first);
        shelf.end(first);
        EpubMapper restarted = shelf.begin(first);
        check(restarted != interrupted && shelf.take() == restarted);
        interrupted.offer(restarted, "PageLocation", ready);
        EpubMapper.Slot actual = restarted.slot("PageLocation");
        check(actual != ready);
        // A worker may finish just after the reader takes the session.
        restarted.offer(restarted, "PageLocation", ready);
        restarted.offer(restarted, "BookToc", ready);
        check(restarted.slot("PageLocation") == actual);
        check(restarted.slot("BookToc") == ready);
    }

    private static void preparedPageWriter(Method writer, Method reader) throws ReflectiveOperationException {
        String site = "PageLocation.getToJson";
        EpubMapper session = new EpubMapper();
        EpubMapper.Slot prepared = new EpubMapper.Slot();
        Mapper initial = new Mapper();
        prepared.remember(initial, writer, reader);
        session.offer(session, site, prepared);
        check(session.slot(site) == prepared);
        // Validation by the preparation code does not consume the first call.
        check(prepared.reuse(writer, reader) == initial);
        check(prepared.forCall(writer, reader) == initial);
        // Check retention directly, without relying on GC or finalization.
        for (String name : new String[]{"mapper", "writerConfig", "readerConfig"}) {
            Field field = EpubMapper.Slot.class.getDeclaredField(name);
            field.setAccessible(true);
            check(field.get(prepared) == null);
        }
        session.offer(session, site, new EpubMapper.Slot());
        check(session.slot(site) == prepared);
        check(prepared.forCall(writer, reader) == null);
        Mapper ordinary = new Mapper();
        prepared.remember(ordinary, writer, reader);
        check(prepared.forCall(writer, reader) == ordinary);
        check(prepared.forCall(writer, reader) == ordinary);

        // The factory won the race. Neither the normal slot nor the rejected
        // candidate should acquire the release-on-first-use behavior.
        EpubMapper late = new EpubMapper();
        EpubMapper.Slot normal = late.slot(site);
        normal.remember(ordinary, writer, reader);
        EpubMapper.Slot rejected = new EpubMapper.Slot();
        rejected.remember(initial, writer, reader);
        late.offer(late, site, rejected);
        check(late.slot(site) == normal);
        for (int i = 0; i < 2; i++) {
            check(normal.forCall(writer, reader) == ordinary);
            check(rejected.forCall(writer, reader) == initial);
        }

        for (String other : new String[]{"PageLocation", "PreloadData.getToJson", "ContentEvent",
                "Book", "BookMetadata", "BookToc", "PreloadData"}) {
            EpubMapper.Slot slot = new EpubMapper.Slot();
            slot.remember(initial, writer, reader);
            session.offer(session, other, slot);
            check(session.slot(other).forCall(writer, reader) == initial);
            check(slot.forCall(writer, reader) == initial);
        }

        for (boolean changeWriter : new boolean[]{true, false}) {
            EpubMapper changed = new EpubMapper();
            EpubMapper.Slot stale = new EpubMapper.Slot();
            Mapper instance = new Mapper();
            stale.remember(instance, writer, reader);
            changed.offer(changed, site, stale);
            if (changeWriter) instance.writer = new Object();
            else instance.reader = new Object();
            check(stale.forCall(writer, reader) == null);
            stale.remember(ordinary, writer, reader);
            check(stale.forCall(writer, reader) == null);
        }
    }

    public static void main(String[] args) throws Exception {
        shelfLifecycle();
        loadingFrameLifecycle();
        firstShelfIcons();
        preparation();
        shelfPreparation();
        for (String type : new String[]{"Book", "BookMetadata", "BookToc", "PageLocation",
                "ContentEvent", "PreloadData"}) {
            StackTraceElement model = frame(MODEL + type, "<init>");
            check(type.equals(site(DISPATCH, FACTORY, model)));
            check(type.equals(site(DISPATCH, model)));
            check(site(FACTORY, model) == null);
            check(site(DISPATCH, frame("other.Caller", "factory"), model) == null);
            check(site(DISPATCH, frame(MODEL + type, "other")) == null);
            check(site(DISPATCH, frame(MODEL + type + "Extra", "<init>")) == null);
        }
        check("PreloadData.getToJson".equals(site(DISPATCH, frame(MODEL + "PreloadData", "getToJson"))));
        check("PageLocation.getToJson".equals(site(DISPATCH, FACTORY, frame(MODEL + "PageLocation", "getToJson"))));
        check(site(DISPATCH, frame(MODEL + "PageLocationExtra", "getToJson")) == null);
        check(site(DISPATCH, frame(MODEL + "Book", "getToJson")) == null);
        check(site(DISPATCH, frame("other.Book", "<init>")) == null);
        check(site(DISPATCH, FACTORY) == null);
        Method writer = Mapper.class.getMethod("getWriter");
        Method reader = Mapper.class.getMethod("getReader");
        preparedPageWriter(writer, reader);
        for (int mode = 0; mode < 6; mode++) {
            EpubMapper session = new EpubMapper();
            EpubMapper.Slot slot = session.slot("PreloadData");
            Mapper instance = new Mapper();
            slot.remember(null, writer, reader);
            check(slot.reuse(writer, reader) == null);
            instance.fail = mode == 3;
            if (mode == 4) instance.writer = null;
            if (mode == 5) instance.reader = null;
            slot.remember(instance, writer, reader);
            if (mode < 3) {
                check(session.slot("PreloadData").reuse(writer, reader) == instance);
                check(session.slot("PreloadData.getToJson").reuse(writer, reader) == null);
                check(new EpubMapper().slot("PreloadData").reuse(writer, reader) == null);
            }
            if (mode == 0) instance.writer = new Object();
            if (mode == 1) instance.reader = new Object();
            if (mode == 2) instance.fail = true;
            check(slot.reuse(writer, reader) == null);
            slot.remember(new Mapper(), writer, reader);
            check(slot.reuse(writer, reader) == null);
        }
    }
}
