package me.hegelty.kitkatwrapper;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import dalvik.system.BaseDexClassLoader;
import dalvik.system.DexFile;
import java.lang.reflect.Field;
import java.util.Enumeration;
import java.io.File;
import java.io.IOException;
import java.util.zip.ZipFile;
import java.util.zip.ZipEntry;

public class LaunchActivity extends Activity {
    private static final String TAG = "MillieDexMember";
    private static final String OUTER = "androidx.appcompat.app.AppCompatDelegateImpl";
    private static final String INNER = OUTER + "$Api21Impl";

    private static Object frameworkField(Class<?> owner, Object target, String name)
            throws ReflectiveOperationException {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }

    private static void reportSourcePath(String at, String path) {
        if (path == null || path.isEmpty()) {
            Log.i(TAG, at + " sourceFile=unknown");
            return;
        }
        File file = new File(path);
        if (!file.isFile()) {
            Log.i(TAG, at + " sourceFile=missingOrNotRegular");
            return;
        }
        Log.i(TAG, at + " sourceFileBytes=" + file.length());
        try (ZipFile archive = new ZipFile(file)) {
            Log.i(TAG, at + " zipDirectoryCount=" + archive.size());
            Enumeration<? extends ZipEntry> entries = archive.entries();
            int index = 0;
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                Log.i(TAG, at + " zipEntry=" + index++ + " classesDexName=" + "classes.dex".equals(entry.getName())
                    + " emptyName=" + "".equals(entry.getName()) + " compressed=" + entry.getCompressedSize()
                    + " uncompressed=" + entry.getSize() + " method=" + entry.getMethod());
            }
        } catch (IOException e) {
            Log.i(TAG, at + " zipDirectoryError=" + e.getClass().getName());
        }
    }

    private void reportInstalledPackage() {
        try (ZipFile installed = new ZipFile(getApplicationInfo().sourceDir)) {
            ZipEntry zip = installed.getEntry("classes.zip");
            ZipEntry jet = installed.getEntry("assets/classes.jet");
            Log.i(TAG, "installedAPK rootClassesZip=" + (zip != null) +
                " assetBasename=classes.jet assetPresent=" + (jet != null) +
                (jet == null ? "" : " assetBytes=" + jet.getSize() + " assetCompressed=" + jet.getCompressedSize()));
        } catch (IOException e) {
            Log.i(TAG, "installedAPK zipDirectoryError=" + e.getClass().getName());
        }
    }

    private static void inspect(ClassLoader loader, String label, boolean control) {
        if (!(loader instanceof BaseDexClassLoader)) {
            Log.i(TAG, label + " status=notBaseDexClassLoader");
            return;
        }
        int complete = 0;
        try {
            Object list = frameworkField(BaseDexClassLoader.class, loader, "pathList");
            if (list == null) {
                Log.i(TAG, label + " status=nullPathList");
                return;
            }
            Class<?> listClass = Class.forName("dalvik.system.DexPathList",false,BaseDexClassLoader.class.getClassLoader());
            Object[] elements = (Object[]) frameworkField(listClass, list, "dexElements");
            if (elements == null) {
                Log.i(TAG, label + " status=nullElements");
                return;
            }
            Class<?> elementClass = Class.forName("dalvik.system.DexPathList$Element",false,BaseDexClassLoader.class.getClassLoader());
            Log.i(TAG, label + " elements=" + elements.length);
            for (int i = 0; i < elements.length; i++) {
                String at = label + " index=" + i;
                try {
                    if (elements[i] == null) {
                        Log.i(TAG, at + " status=nullElement");
                        continue;
                    }
                    DexFile dex = (DexFile)frameworkField(elementClass, elements[i], "dexFile");
                    if (dex == null) {
                        Log.i(TAG, at + " status=noDexFile");
                        continue;
                    }
                    at += " path=" + dex.getName();
                    boolean outer = false, inner = false, launcher = false;
                    Enumeration<String> names = dex.entries();
                    if (names == null) {
                        Log.i(TAG, at + " status=nullEntries");
                        continue;
                    }
                    while (names.hasMoreElements()) {
                        String name = names.nextElement();
                        if (control) launcher |= LaunchActivity.class.getName().equals(name);
                        else {
                            outer |= OUTER.equals(name);
                            inner |= INNER.equals(name);
                        }
                    }
                    Log.i(TAG, at + " status=complete " + (control ? "launcher=" + launcher : "outer=" + outer + " inner=" + inner));
                    if (!control && (outer || inner)) reportSourcePath(at, dex.getName());
                    complete++;
                } catch (Exception e) {
                    Log.i(TAG, at + " error=" + e.getClass().getName());
                } catch (LinkageError e) {
                    Log.i(TAG, at + " linkageError=" + e.getClass().getName());
                }
            }
            Log.i(TAG,label + " scanned=" + complete + "/" + elements.length);
        } catch (Exception e) {
            Log.i(TAG, label + " error=" + e.getClass().getName());
        } catch (LinkageError e) {
            Log.i(TAG, label + " linkageError=" + e.getClass().getName());
        }
    }

    protected void beforeSplash(Class<?> target) throws ReflectiveOperationException {
        // The membership-only build just reports the loader.
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        Log.i(TAG, "sdk=" + android.os.Build.VERSION.SDK_INT);
        reportInstalledPackage();
        inspect(LaunchActivity.class.getClassLoader(), "control", true);
        try {
            ClassLoader outer=Class.forName(OUTER,false,getClassLoader()).getClassLoader();
            Class<?> target = Class.forName(INNER, false, getClassLoader());
            ClassLoader inner = target.getClassLoader();
            Log.i(TAG, "sameDefinitionLoader=" + (outer==inner) + " outerIsContextParent=" + (getClassLoader().getParent()==outer));
            inspect(outer,"outerLoader",false);
            if (inner!=outer) inspect(inner,"innerLoader",false);
            beforeSplash(target);
        } catch (Exception e) {
            Log.i(TAG, "resolutionError=" + e.getClass().getName());
        } catch (LinkageError e) {
            Log.i(TAG, "resolutionLinkageError=" + e.getClass().getName());
        }
        Log.i(TAG, "starting original SplashActivity");
        startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setClassName(this,"kr.co.millie.eink.SplashActivity"));
        finish();
    }
}
