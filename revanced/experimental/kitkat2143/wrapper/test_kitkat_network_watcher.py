"""Exercise the API 19 broadcast and connection renewal contract on the host."""
from pathlib import Path
from subprocess import run
from tempfile import TemporaryDirectory
from textwrap import dedent
import unittest


class KitKatNetworkWatcherTest(unittest.TestCase):
    def test_ordered_background_renewal(self):
        stubs = {
            "BroadcastReceiver": """
                package android.content;
                import java.util.concurrent.*;
                public abstract class BroadcastReceiver {
                    public static final class PendingResult {
                        public final CountDownLatch done = new CountDownLatch(1);
                        public volatile int finishes;
                        public void finish() { finishes++; done.countDown(); }
                    }
                    public int dispatched;
                    public PendingResult result;
                    public final PendingResult goAsync() {
                        dispatched++;
                        return result = new PendingResult();
                    }
                    public abstract void onReceive(Context c, Intent i);
                }
            """,
            "Context": """
                package android.content;
                import android.net.ConnectivityManager;
                public class Context {
                    public static final String CONNECTIVITY_SERVICE = "connectivity";
                    public final ConnectivityManager manager = new ConnectivityManager();
                    public int registrations;
                    public Context getApplicationContext() { return this; }
                    public Object getSystemService(String name) { return manager; }
                    public Intent registerReceiver(BroadcastReceiver r, IntentFilter f) {
                        assert f.action.equals(ConnectivityManager.CONNECTIVITY_ACTION);
                        registrations++;
                        return null;
                    }
                }
            """,
            "Intent": """
                package android.content;
                public class Intent {
                    private final String action;
                    public Intent(String a) { action = a; }
                    public String getAction() { return action; }
                }
            """,
            "IntentFilter": """
                package android.content;
                public class IntentFilter {
                    public final String action;
                    public IntentFilter(String a) { action = a; }
                }
            """,
            "ConnectivityManager": """
                package android.net;
                public class ConnectivityManager {
                    public static final String CONNECTIVITY_ACTION = "changed";
                    public NetworkInfo info;
                    public NetworkInfo getActiveNetworkInfo() { return info; }
                }
            """,
            "NetworkInfo": """
                package android.net;
                public class NetworkInfo {
                    public int type;
                    public String extra;
                    public boolean up = true;
                    public int getType() { return type; }
                    public String getExtraInfo() { return extra; }
                    public boolean isConnected() { return up; }
                }
            """,
            "Log": """
                package android.util;
                public class Log {
                    public static int warnings;
                    public static int i(String tag, String text) { return 0; }
                    public static int w(String tag, String text) {
                        assert !text.contains("private");
                        warnings++;
                        return 0;
                    }
                }
            """,
            "DexposedBridge": """
                package com.taobao.android.dexposed;
                public class DexposedBridge {
                    public static void hookMethod(java.lang.reflect.Method m, XC_MethodReplacement f) {}
                }
            """,
            "XC_MethodReplacement": """
                package com.taobao.android.dexposed;
                public abstract class XC_MethodReplacement {
                    public static class MethodHookParam { public Object[] args; }
                    protected abstract Object replaceHookedMethod(MethodHookParam p);
                }
            """,
            "Check": """
                package me.hegelty.kitkatwrapper;
                import android.content.*;
                import android.content.BroadcastReceiver.PendingResult;
                import android.net.*;
                import android.util.Log;
                import java.lang.reflect.*;
                import java.util.concurrent.*;

                public class Check {
                    static final Thread MAIN = Thread.currentThread();
                    static final CountDownLatch START = new CountDownLatch(1);
                    static final CountDownLatch UNBLOCK = new CountDownLatch(1);
                    static final StringBuffer calls = new StringBuffer();
                    final char name;
                    Check(char name) { this.name = name; }

                    public void renewAll() throws Exception {
                        assert Thread.currentThread() != MAIN;
                        calls.append(name);
                        if (calls.length() == 1) {
                            START.countDown();
                            assert UNBLOCK.await(5, TimeUnit.SECONDS);
                        }
                        if (name == 'B') throw new IllegalStateException("private message");
                    }

                    static void done(PendingResult p) throws Exception {
                        assert p.done.await(5, TimeUnit.SECONDS);
                        assert p.finishes == 1;
                    }

                    public static void main(String[] args) throws Exception {
                        Class<KitKatNetworkWatcher> type = KitKatNetworkWatcher.class;
                        Constructor<KitKatNetworkWatcher> ctor = type.getDeclaredConstructor(Method.class);
                        ctor.setAccessible(true);
                        KitKatNetworkWatcher receiver = ctor.newInstance(Check.class.getMethod("renewAll"));
                        Method watch = type.getDeclaredMethod("watch", Context.class, Object.class);
                        watch.setAccessible(true);
                        Context ctx = new Context();
                        NetworkInfo info = ctx.manager.info = new NetworkInfo();
                        Intent event = new Intent(ConnectivityManager.CONNECTIVITY_ACTION);
                        Check a = new Check('A');
                        watch.invoke(receiver, ctx, a);
                        watch.invoke(receiver, ctx, a);
                        watch.invoke(receiver, ctx, new Check('B'));
                        receiver.onReceive(ctx, event);
                        info.up = false;
                        receiver.onReceive(ctx, new Intent("other"));
                        assert receiver.dispatched == 0;

                        receiver.onReceive(ctx, event);
                        PendingResult first = receiver.result;
                        assert START.await(5, TimeUnit.SECONDS);
                        assert first.finishes == 0;
                        ctx.manager.info = null;
                        receiver.onReceive(ctx, event);
                        assert receiver.dispatched == 1;

                        // Keep the first renewal blocked while two more transitions arrive.
                        watch.invoke(receiver, ctx, new Check('C'));
                        ctx.manager.info = info;
                        info.up = true;
                        receiver.onReceive(ctx, event);
                        PendingResult second = receiver.result;
                        info.extra = "private APN";
                        receiver.onReceive(ctx, event);
                        PendingResult third = receiver.result;
                        receiver.onReceive(ctx, event);
                        assert receiver.dispatched == 3 && ctx.registrations == 1;
                        assert calls.toString().equals("A") && second.finishes + third.finishes == 0;
                        UNBLOCK.countDown();
                        done(first);
                        done(second);
                        done(third);
                        assert calls.toString().equals("ABABCABC") && Log.warnings == 3;

                        info.type++;
                        receiver.onReceive(ctx, event);
                        done(receiver.result);
                        assert calls.toString().equals("ABABCABCABC");
                        assert Log.warnings == 4 && first.finishes + second.finishes + third.finishes == 3;

                        // A rejected dispatch must release its broadcast and allow a retry.
                        Field queue = Class.forName(type.getName() + "$Renewals").getDeclaredField("QUEUE");
                        queue.setAccessible(true);
                        ((ExecutorService) queue.get(null)).shutdown();
                        info.up = false;
                        receiver.onReceive(ctx, event);
                        done(receiver.result);
                        receiver.onReceive(ctx, event);
                        done(receiver.result);
                        assert receiver.dispatched == 6 && Log.warnings == 6;
                    }
                }
            """,
        }
        with TemporaryDirectory() as folder:
            sources = [Path(__file__).parent / "membership/KitKatNetworkWatcher.java"]
            for name, source in stubs.items():
                path = Path(folder) / (name + ".java")
                path.write_text(dedent(source), encoding="utf-8")
                sources.append(path)
            run(["javac", "--release", "8", "-d", folder, *sources], check=True)
            run(["java", "-ea", "-cp", folder, "me.hegelty.kitkatwrapper.Check"],
                check=True, timeout=20)


if __name__ == "__main__":
    unittest.main()
