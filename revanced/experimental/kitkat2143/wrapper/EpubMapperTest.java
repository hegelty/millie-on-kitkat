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

    public static void main(String[] args) throws Exception {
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
        check(site(DISPATCH, frame(MODEL + "Book", "getToJson")) == null);
        check(site(DISPATCH, frame("other.Book", "<init>")) == null);
        check(site(DISPATCH, FACTORY) == null);
        Method writer = Mapper.class.getMethod("getWriter");
        Method reader = Mapper.class.getMethod("getReader");
        for (int mode = 0; mode < 4; mode++) {
            EpubMapper session = new EpubMapper();
            EpubMapper.Slot slot = session.slot("PreloadData");
            Mapper instance = new Mapper();
            slot.remember(null, writer, reader);
            check(slot.reuse(writer, reader) == null);
            instance.fail = mode == 3;
            slot.remember(instance, writer, reader);
            if (mode != 3) {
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
