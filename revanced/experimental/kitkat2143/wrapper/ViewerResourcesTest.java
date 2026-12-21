package me.hegelty.kitkatwrapper;

import java.io.File;
import java.io.InputStream;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.net.JarURLConnection;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.jar.JarFile;
import me.hegelty.kitkatwrapper.ViewerCompatProvider.ViewerResources;

public final class ViewerResourcesTest {
    private static final String SERVICE = "META-INF/services/fixture.Service";
    private static final String BUILTINS = "kotlin/kotlin.kotlin_builtins";
    private static final String ESCAPED = "values/한 글 # ? % +.txt";
    private static final String UNICODE = "values/한글.txt";

    private static void check(boolean value, String stage) {
        if (!value) throw new AssertionError(stage);
    }

    private static int read(InputStream input) throws Exception {
        check(input != null, "non-null stream");
        try { return input.read(); } finally { input.close(); }
    }

    private static JarFile jar(URL url) throws Exception {
        JarURLConnection connection = (JarURLConnection) url.openConnection();
        check(connection.getUseCaches(), "jar caching enabled");
        return connection.getJarFile();
    }

    private static File archive(File dir, String name, int start, String... entries) throws Exception {
        File file = new File(dir, name);
        file.deleteOnExit();
        try (JarOutputStream out = new JarOutputStream(new FileOutputStream(file))) {
            for (String entry : entries) {
                out.putNextEntry(new JarEntry(entry));
                out.write(start++);
                out.closeEntry();
            }
        }
        return file;
    }

    public static void main(String[] args) throws Exception {
        File dir = Files.createTempDirectory("viewer-resources").toFile();
        dir.deleteOnExit();
        File apk = archive(dir, "viewer.jar", 2, SERVICE, BUILTINS, ESCAPED,
                "kotlin/collections/collections.kotlin_builtins", "fixture/NoClass.class", UNICODE);
        File parentJar = archive(dir, "parent.jar", 1, SERVICE);
        URL root = new URL("jar:" + apk.toURI().toASCIIString() + "!/");
        URLClassLoader parent = new URLClassLoader(
                new URL[] {parentJar.toURI().toURL()},
                ClassLoader.getSystemClassLoader().getParent());
        final ViewerResources viewer = new ViewerResources(apk, parent);
        check(viewer.loadClass("java.lang.String", true) == String.class, "parent class");
        boolean missing = false;
        try {
            viewer.loadClass("fixture.NoClass");
        } catch (ClassNotFoundException expected) {
            missing = true;
        }
        check(missing, "no APK class fallback");
        check(read(viewer.getResourceAsStream("fixture/NoClass.class")) == 6, "class as resource");
        check(viewer.getResource("absent") == null, "absent resource");
        check(!viewer.getResources("absent").hasMoreElements(), "absent enumeration");
        check(viewer.getResourceAsStream("absent") == null, "absent stream");
        check(read(viewer.getResourceAsStream(BUILTINS)) == 3, "builtins");
        check(read(viewer.getResourceAsStream(BUILTINS)) == 3, "re-open");
        check(read(viewer.getResourceAsStream(SERVICE)) == 1, "parent first");
        List<URL> services = Collections.list(viewer.getResources(SERVICE));
        check(services.size() == 2, "resource count");
        check(read(services.get(0).openStream()) == 1 && read(services.get(1).openStream()) == 2,
                "service order");
        check(read(viewer.getResource(ESCAPED).openStream()) == 4, "escaped path");
        URL unicode = viewer.getResource(UNICODE);
        check(unicode.toExternalForm().endsWith(UNICODE), "literal Unicode for Dalvik");
        check(read(unicode.openStream()) == 7, "Unicode stream");
        check(viewer.getResource("missing/" + BUILTINS) == null, "full path");
        check(read(viewer.getResourceAsStream("kotlin/collections/collections.kotlin_builtins")) == 5,
                "second builtins");
        System.out.println("PASS parent delegation, stream lookup, enumeration, escaped URL and missing resources");
        final JarFile index = jar(root);
        check(jar(viewer.getResource(BUILTINS)) == index, "shared archive for resource");
        check(jar(services.get(1)) == index, "shared archive for service");
        System.out.println("PASS identical cached JarFile for APK root, builtins and service URLs");
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            Callable<Boolean> task = new Callable<Boolean>() {
                public Boolean call() throws Exception {
                    URL resource = viewer.getResource(BUILTINS);
                    return jar(resource) == index && read(resource.openStream()) == 3;
                }
            };
            for (Future<Boolean> result : pool.invokeAll(Collections.nCopies(32, task))) {
                check(result.get(), "parallel lookup");
            }
        } finally {
            pool.shutdownNow();
        }
        System.out.println("PASS 32 stream reopens on four threads with one archive");
    }
}
