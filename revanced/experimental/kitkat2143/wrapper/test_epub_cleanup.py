"""Exercise the API 19 finalizer hook without Android or nondeterministic GC."""
from pathlib import Path
from subprocess import run
from tempfile import TemporaryDirectory
from textwrap import dedent
import unittest


class EpubCleanupTest(unittest.TestCase):
    def test_finalizer_handoff(self):
        sources = {
            "Build": """
                package android.os;
                public class Build { public static class VERSION { public static int SDK_INT; } }
            """,
            "Looper": """
                package android.os;
                public class Looper {
                    private static final Looper MAIN = new Looper();
                    public final Thread thread = Thread.currentThread();
                    public static Looper getMainLooper() { return MAIN; }
                    public static void checkMain() { assert Thread.currentThread() == MAIN.thread; }
                }
            """,
            "Handler": """
                package android.os;
                import java.util.ArrayDeque;
                public class Handler {
                    static final ArrayDeque<Runnable> queue = new ArrayDeque<>();
                    public static boolean quitting;
                    public Handler(Looper looper) { assert looper == Looper.getMainLooper(); }
                    public boolean post(Runnable task) {
                        assert Thread.currentThread() != Looper.getMainLooper().thread;
                        return !quitting && queue.add(task);
                    }
                    public static void drain(int count) {
                        Looper.checkMain();
                        assert queue.size() == count;
                        while (!queue.isEmpty()) queue.remove().run();
                    }
                }
            """,
            "Log": """
                package android.util;
                public class Log { public static int w(String tag, String msg) { throw new AssertionError(msg); } }
            """,
            "View": "package android.view; public class View {}",
            "ViewGroup": """
                package android.view;
                public class ViewGroup extends View {
                    public View child;
                    public int indexOfChild(View view) {
                        android.os.Looper.checkMain();
                        assert view != null;
                        return view == child ? 0 : -1;
                    }
                }
            """,
            "WebView": """
                package android.webkit;
                public class WebView extends android.view.ViewGroup {
                    public int destroys;
                    public void destroy() {
                        android.os.Looper.checkMain();
                        destroys++;
                        assert destroys == 1;
                    }
                }
            """,
            "XC_MethodHook": """
                package com.taobao.android.dexposed;
                public abstract class XC_MethodHook {
                    public static class MethodHookParam {
                        public Object thisObject;
                        boolean skipped;
                        public void setResult(Object value) { assert value == null; skipped = true; }
                    }
                    protected abstract void beforeHookedMethod(MethodHookParam param);
                }
            """,
            "DexposedBridge": """
                package com.taobao.android.dexposed;
                import java.lang.reflect.Method;
                public class DexposedBridge {
                    public static XC_MethodHook hook;
                    public static void hookMethod(Method method, XC_MethodHook callback) {
                        assert hook == null;
                        assert method.getDeclaringClass() == kr.co.millie.core.epubbase.EPubView.class;
                        assert method.getName().equals("finalize") && method.getParameterCount() == 0;
                        hook = callback;
                    }
                    public static void collect(Object view) {
                        XC_MethodHook.MethodHookParam param = new XC_MethodHook.MethodHookParam();
                        param.thisObject = view;
                        hook.beforeHookedMethod(param);
                        assert param.skipped : "original finalize would run on the worker";
                    }
                }
            """,
            "EPubView": """
                package kr.co.millie.core.epubbase;
                import android.webkit.WebView;
                public class EPubView extends android.view.ViewGroup {
                    public final WebView page = new WebView();
                    private WebView mChapterWebView = page;
                    private Object delegate = this;
                    public int closes, callbacks;
                    public EPubView() { child = page; }
                    public void chapter(WebView view) { mChapterWebView = view; }
                    public boolean bound() { return delegate == this; }
                    public void closeEPub() {
                        android.os.Looper.checkMain();
                        closes++;
                        if (delegate != null) callbacks++;
                        child = null;
                        mChapterWebView.destroy();
                    }
                    // Only the simulated worker dispatches the hook, never the JVM's GC.
                    protected void finalize() {}
                }
            """,
            "Check": """
                package me.hegelty.kitkatwrapper;
                import android.os.*;
                import android.webkit.WebView;
                import com.taobao.android.dexposed.DexposedBridge;
                import kr.co.millie.core.epubbase.EPubView;
                import java.util.concurrent.FutureTask;
                public class Check {
                    static void collect(EPubView view) throws Exception {
                        FutureTask<Void> task = new FutureTask<>(() -> DexposedBridge.collect(view), null);
                        new Thread(task, "FinalizerDaemon").start();
                        task.get();
                    }
                    static void untouched(EPubView view) {
                        assert view.bound() && view.closes == 0 && view.page.destroys == 0;
                    }
                    public static void main(String[] args) throws Exception {
                        ClassLoader loader = Check.class.getClassLoader();
                        Looper.checkMain();
                        for (int sdk : new int[]{18, 20, 21}) {
                            Build.VERSION.SDK_INT = sdk;
                            EpubCleanup.install(loader);
                            assert DexposedBridge.hook == null;
                        }
                        Build.VERSION.SDK_INT = 19;
                        for (String name : args) {
                            Class<?> shape = Class.forName(name);
                            EpubCleanup.install(new ClassLoader(loader) {
                                public Class<?> loadClass(String target) throws ClassNotFoundException {
                                    return target.equals(EPubView.class.getName()) ? shape : super.loadClass(target);
                                }
                            });
                            assert DexposedBridge.hook == null : name;
                        }
                        EpubCleanup.install(loader);
                        assert DexposedBridge.hook != null;

                        EPubView live = new EPubView();
                        live.chapter(null);
                        collect(live);
                        live.chapter(live.page); // The chapter must be looked up on the UI thread.
                        untouched(live);
                        Handler.drain(1);
                        assert !live.bound() && live.callbacks == 0 && live.closes == 1;
                        assert live.page.destroys == 1 && live.child == null;

                        for (boolean queued : new boolean[]{false, true}) {
                            EPubView normal = new EPubView();
                            if (queued) collect(normal);
                            normal.closeEPub();
                            if (!queued) collect(normal);
                            Handler.drain(1);
                            assert normal.bound() && normal.callbacks == 1;
                            assert normal.closes == 1 && normal.page.destroys == 1;
                        }
                        EPubView missing = new EPubView(), other = new EPubView();
                        missing.chapter(null);
                        other.child = new WebView();
                        collect(missing);
                        collect(other);
                        Handler.drain(2);
                        untouched(missing);
                        untouched(other);

                        EPubView repeated = new EPubView();
                        collect(repeated);
                        collect(repeated);
                        Handler.drain(2);
                        assert repeated.closes == 1 && repeated.page.destroys == 1;
                        assert repeated.callbacks == 0 && !repeated.bound();

                        Handler.quitting = true;
                        EPubView late = new EPubView();
                        collect(late);
                        Handler.drain(0);
                        untouched(late);
                    }
                }
            """,
        }
        # Change one reflected member at a time, keeping the real hook under test.
        shape = """extends android.view.ViewGroup {
            android.webkit.WebView mChapterWebView; Object delegate;
            public void closeEPub() {} protected void finalize() {}
        }"""
        invalid = {
            "WrongParent": ("extends android.view.ViewGroup", ""),
            "WrongChapter": ("android.webkit.WebView", "android.view.View"),
            "PrimitiveDelegate": ("Object delegate", "int delegate"),
            "PrivateClose": ("public void", "private void"),
            "WrongReturn": ("void closeEPub() {}", "int closeEPub() { return 0; }"),
            "InheritedFinalize": ("protected void finalize() {}", ""),
        }
        for name, (old, new) in invalid.items():
            sources[name] = f"public class {name} " + shape.replace(old, new)
        implementation = Path(__file__).resolve().parent / "membership/EpubCleanup.java"
        with TemporaryDirectory() as temp:
            for name, source in sources.items():
                Path(temp, name + ".java").write_text(dedent(source), encoding="utf-8")
            run(["javac", "--release", "8", "-d", ".", implementation,
                 *(name + ".java" for name in sources)], cwd=temp, check=True)
            run(["java", "-ea", "-cp", ".", "me.hegelty.kitkatwrapper.Check", *invalid],
                cwd=temp, check=True)


if __name__ == "__main__":
    unittest.main()
