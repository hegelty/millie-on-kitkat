"""Exercise adapter DEX lifetime and retry behavior without loading an Android app."""
from pathlib import Path
from subprocess import run
from tempfile import TemporaryDirectory
from textwrap import dedent
import unittest


class KitKatAdaptersTest(unittest.TestCase):
    def test_registration_scope(self):
        sources = {
            "Context": """
                package android.content;
                import java.io.*;
                public class Context {
                    public static final int MODE_PRIVATE = 0;
                    public int copies;
                    public File getDir(String name, int mode) { return new File("."); }
                    public Context getAssets() { return this; }
                    public InputStream open(String name) {
                        assert "kitkat-androidx.dex".equals(name);
                        copies++;
                        return new ByteArrayInputStream(new byte[]{1,2,3});
                    }
                }
            """,
            "Log": """
                package android.util;
                public class Log {
                    public static void w(String tag, String msg, Throwable e) {}
                }
            """,
            "DexFile": """
                package dalvik.system;
                import java.io.*;
                public class DexFile {
                    public static boolean fail;
                    public static int live;
                    public static DexFile loadDex(String input, String optimized, int flags) throws IOException {
                        assert live == 0 && new File(input).length() == 3;
                        assert new File(optimized).createNewFile();
                        if (fail) throw new IOException("failed optimization");
                        live++;
                        return new DexFile();
                    }
                    public Class<?> loadClass(String name, ClassLoader loader) {
                        assert live == 1;
                        try { return loader.loadClass(name); }
                        catch (ClassNotFoundException failed) { return null; }
                    }
                    public void close() throws IOException { live--; }
                }
            """,
            "Check": """
                package me.hegelty.kitkatwrapper;
                import android.content.Context;
                import dalvik.system.DexFile;
                import java.io.*;
                public class Check {
                    static void clean() {
                        assert DexFile.live == 0;
                        assert new File(".").list((d,n) -> n.endsWith(".dex") || n.endsWith(".odex")).length == 0;
                    }
                    public static void main(String[] args) throws Exception {
                        KitKatAdapters adapters = new KitKatAdapters();
                        Context a = new Context(), b = new Context();
                        ClassLoader one = Check.class.getClassLoader(), two = new ClassLoader(one) {};
                        String name = "java.lang.String";
                        DexFile.fail = true;
                        try { adapters.load(a, one, name); throw new AssertionError(); }
                        catch (ReflectiveOperationException e) { assert e.getCause() instanceof IOException; }
                        clean();
                        DexFile.fail = false;
                        try {
                            assert adapters.load(a, one, "java.lang.Integer", name) == String.class;
                            try { adapters.load(a, one, "missing"); throw new AssertionError(); }
                            catch (ClassNotFoundException expected) {}
                            for (int i = 0; i < 4; i++) adapters.load(a, one, name);
                            assert a.copies == 2;
                            adapters.load(a, two, name);
                            adapters.load(b, two, name);
                            assert a.copies == 3 && b.copies == 1;
                        } finally {
                            adapters.close();
                        }
                        adapters.close();
                        clean();
                        adapters.load(b, two, name);
                        assert b.copies == 2;
                        adapters.close();
                        clean();
                    }
                }
            """,
        }
        implementation = Path(__file__).resolve().parent / "membership/KitKatAdapters.java"
        with TemporaryDirectory() as temp:
            for name, source in sources.items():
                Path(temp, name + ".java").write_text(dedent(source), encoding="utf-8")
            run(["javac", "--release", "8", "-d", ".", implementation,
                 *(name + ".java" for name in sources)], cwd=temp, check=True)
            run(["java", "-ea", "-cp", ".", "me.hegelty.kitkatwrapper.Check"], cwd=temp, check=True)


if __name__ == "__main__":
    unittest.main()
