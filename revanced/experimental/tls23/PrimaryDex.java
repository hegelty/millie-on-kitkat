package me.crema.patches.tls23;

import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.writer.io.MemoryDataStore;
import com.android.tools.smali.dexlib2.writer.pool.DexPool;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

public final class PrimaryDex {
    private static final Opcodes API = Opcodes.forApi(19);

    private static Set<? extends ClassDef> classes(byte[] dex) throws IOException {
        return DexBackedDexFile.fromInputStream(API, new ByteArrayInputStream(dex)).getClasses();
    }

    private static byte[] serialize(DexPool pool) throws IOException {
        MemoryDataStore out = new MemoryDataStore();
        pool.writeTo(out);
        return out.getData();
    }

    public static byte[] merge(byte[] original, byte[] additions) throws IOException {
        DexPool originalOnly = new DexPool(API);
        DexPool combined = new DexPool(API);
        Set<String> oldNames = new HashSet<>();
        for (ClassDef cls : classes(original)) {
            oldNames.add(cls.getType());
            originalOnly.internClass(cls);
            combined.internClass(cls);
        }
        for (ClassDef cls : classes(additions)) {
            String name = cls.getType();
            if (oldNames.contains(name)) throw new IllegalArgumentException("Conflicting class in TLS addition");
            combined.internClass(cls);
        }

        byte[] result = serialize(combined);
        DexPool roundTrip = new DexPool(API);
        for (ClassDef cls : classes(result)) {
            if (oldNames.contains(cls.getType())) roundTrip.internClass(cls);
        }
        if (!Arrays.equals(serialize(originalOnly), serialize(roundTrip))) {
            throw new IllegalStateException("Existing class definitions changed during single-DEX packaging");
        }
        return result;
    }
}
