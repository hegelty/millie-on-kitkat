package me.hegelty.kitkatwrapper;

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
        EpubMapper session = new EpubMapper();
        EpubMapper.Slot book = session.slot("Book");
        check(!session.requestTouch(session.slot("PreloadData")));
        check(session.requestTouch(book));
        check(!session.requestTouch(book));
        EpubMapper.Slot ready = new EpubMapper.Slot();
        session.offerTouch(session, ready);
        check(session.slot("ContentEvent") == ready);

        EpubMapper touched = new EpubMapper();
        check(touched.requestTouch(touched.slot("Book")));
        EpubMapper.Slot first = touched.slot("ContentEvent");
        touched.offerTouch(touched, ready);
        check(touched.slot("ContentEvent") == first);
        EpubMapper closed = new EpubMapper();
        check(closed.requestTouch(closed.slot("Book")));
        closed.stop();
        closed.offerTouch(closed, ready);
        check(closed.slot("ContentEvent") != ready);
        EpubMapper next = new EpubMapper();
        closed.offerTouch(next, ready);
        check(closed.slot("ContentEvent") != ready);
        check(next.slot("ContentEvent") != ready);
        check(!next.requestTouch(next.slot("Book")));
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

    public static void main(String[] args) throws Exception {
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
