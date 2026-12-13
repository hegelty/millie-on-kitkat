package me.hegelty.kitkatwrapper;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Host check for exact cache reads without Android or Dexposed. */
public final class KitKatFileCacheTest {
    private static void check(boolean value) {
        if (!value) throw new AssertionError();
    }

    public static void main(String[] args) throws Exception {
        Path directory = Files.createTempDirectory("kitkat-file-cache-");
        try {
            Path file = directory.resolve("entry");
            byte[] expected = "synthetic cache entry".getBytes(StandardCharsets.UTF_8);
            Files.write(file, expected);
            byte[] actual = KitKatFileCache.read(file.toFile());
            check(actual != null);
            check(java.util.Arrays.equals(expected, actual));

            Files.write(file, new byte[0]);
            actual = KitKatFileCache.read(file.toFile());
            check(actual != null && actual.length == 0);

            check(KitKatFileCache.read(directory.resolve("missing").toFile()) == null);
        } finally {
            Files.deleteIfExists(directory.resolve("entry"));
            Files.deleteIfExists(directory);
        }
        System.out.println("KitKatFileCache passed");
    }
}
