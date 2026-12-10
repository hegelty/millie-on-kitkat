package me.hegelty.kitkatwrapper;

import android.content.Context;
import android.util.Base64;
import android.util.Log;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.security.GeneralSecurityException;
import java.security.InvalidKeyException;
import java.security.Key;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.util.Arrays;
import javax.crypto.BadPaddingException;
import javax.crypto.Cipher;
import me.hegelty.fixtures.keystore.KeyStoreCompat;
import me.hegelty.kitkatwrapper.UserIdStorageProbe.FixtureDao;

/** API 19 laboratory fixture. No external ID, database path, key alias, or ciphertext inputs. */
final class KitKatIdCandidate {
    private static final String TAG = "MillieIdCandidate";
    private static final String ID = "synthetic-only-account-489d1b1";
    private static final String PREFIX = "kitkat.id.candidate.fixture.";
    private static final String[] JOURNALS = {"WRITE_AHEAD_LOGGING", "TRUNCATE"};

    static void start(Context context, Object agent, String phase) {
        Context app = context.getApplicationContext();
        new Thread(() -> {
            try {
                for (String mode : JOURNALS) run(app, agent, phase, mode);
                Log.i(TAG, phase + " passed");
            } catch (AssertionError e) {
                Log.e(TAG, "phase failed: fixture assertion");
            } catch (Exception | LinkageError e) {
                Throwable cause = e;
                while (cause instanceof InvocationTargetException && cause.getCause() != null) cause = cause.getCause();
                Log.e(TAG, "phase failed: " + cause.getClass().getSimpleName());
            }
        }, "synthetic-id-candidate").start();
    }

    private static void run(Context context, Object agent, String phase, String mode) throws Exception {
        String alias = PREFIX + mode;
        String filename = alias + ".db";
        ClassLoader owner = agent.getClass().getClassLoader();
        boolean wal = mode.equals("WRITE_AHEAD_LOGGING");
        File dbFile = context.getDatabasePath(filename);
        try (FixtureDao dao = new FixtureDao(context, owner, filename, mode)) {
            if ("create".equals(phase)) {
                require(dao.readId() == null && !store().containsAlias(alias), "expected fresh fixture");
                // The real agent can return its unencrypted input. Only the fixed sample is accepted here.
                Object result = agent.getClass().getMethod("encrypt", String.class).invoke(agent, ID);
                require(ID.equals(result), "expected the previously observed missing-key result");
                byte[] sample = ((String) result).getBytes("UTF-8");
                try {
                    persist(dao, sample, () -> KeyPairGenerator.getInstance("RSA", "AndroidKeyStore").generateKeyPair());
                    throw new AssertionError("uninitialized generator unexpectedly succeeded");
                } catch (IllegalStateException expected) {
                    require(dao.readId() == null && !store().containsAlias(alias), "generation failure changed state");
                    Log.i(TAG, mode + " generation refused before insert");
                }
                dao.db.getClass().getMethod("beginTransaction").invoke(dao.db);
                try {
                    persist(dao, sample, () -> KeyStoreCompat.openOrCreate(context, alias));
                    boolean journalBytes = inspect(dbFile, "in-transaction", mode);
                    if (!wal) require(journalBytes, "expected nonempty rollback journal");
                    dao.db.getClass().getMethod("setTransactionSuccessful").invoke(dao.db);
                } finally {
                    dao.db.getClass().getMethod("endTransaction").invoke(dao.db);
                }
                boolean walBytes = inspect(dbFile, "committed-open", mode);
                if (wal) require(walBytes, "expected nonempty WAL");
            } else if (!"reopen".equals(phase) && !"failures".equals(phase)) {
                throw new IllegalArgumentException("Unknown fixture phase");
            }
            String saved = dao.readId();
            require(saved != null && !saved.equals(ID), "expected persisted ciphertext");
            // An unchanged ciphertext from the missing-key agent is not a successful decryption.
            Object original = agent.getClass().getMethod("decrypt", String.class).invoke(agent, saved);
            require(saved.equals(original), "unexpected original decrypt result");
            require(ID.equals(decrypt(alias, saved)), "candidate round trip failed");
            if ("failures".equals(phase)) {
                String corrupt = Base64.encodeToString(new byte[256], Base64.NO_WRAP);
                try (FixtureDao bad = new FixtureDao(context, owner, alias + ".bad.db", mode)) {
                    require(bad.readId() == null, "expected fresh corruption fixture");
                    bad.insertId(corrupt);
                    try {
                        decrypt(alias, bad.readId());
                        throw new AssertionError("invalid block accepted");
                    } catch (BadPaddingException expected) {
                        require(corrupt.equals(bad.readId()), "corrupt row changed");
                        Log.i(TAG, mode + " bad ciphertext refused; corrupt row retained");
                    }
                }
                store().deleteEntry(alias);
                try {
                    decrypt(alias, dao.readId());
                    throw new AssertionError("missing key accepted");
                } catch (InvalidKeyException expected) {
                    require(!store().containsAlias(alias) && saved.equals(dao.readId()), "lost key was replaced or row changed");
                    Log.i(TAG, mode + " lost key refused; ciphertext retained");
                }
            }
        }
        inspect(dbFile, "closed", mode);
    }

    private interface KeySource {
        KeyPair load() throws GeneralSecurityException, IOException;
    }

    private static void persist(FixtureDao dao, byte[] sample, KeySource keys) throws Exception {
        KeyPair pair = keys.load();
        byte[] ciphertext = crypt(Cipher.ENCRYPT_MODE, pair.getPublic(), sample);
        require(ciphertext.length == 256 && Arrays.equals(sample, crypt(Cipher.DECRYPT_MODE, pair.getPrivate(), ciphertext)),
                "invalid RSA round trip");
        dao.insertId(Base64.encodeToString(ciphertext, Base64.NO_WRAP));
    }

    private static String decrypt(String alias, String value) throws Exception {
        Key key = KeyStoreCompat.openExisting(alias).getPrivate();
        return new String(crypt(Cipher.DECRYPT_MODE, key, Base64.decode(value, Base64.NO_WRAP)), "UTF-8");
    }

    private static byte[] crypt(int operation, Key key, byte[] input) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        cipher.init(operation, key);
        return cipher.doFinal(input);
    }

    private static KeyStore store() throws GeneralSecurityException, IOException {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        return store;
    }

    /** File contents stay in the fixture process. Report size and marker presence only. */
    private static boolean inspect(File db, String moment, String mode) throws IOException {
        boolean activeSidecar = false;
        for (String suffix : new String[]{"", "-wal", "-journal"}) {
            File file = new File(db.getPath() + suffix);
            long bytes = file.exists() ? file.length() : -1;
            if (suffix.isEmpty()) require(bytes > 0, "missing database file");
            if (bytes > 0) {
                for (String charset : new String[]{"UTF-8", "UTF-16LE", "UTF-16BE"}) {
                    require(!UserIdStorageProbe.containsMarker(file, ID.getBytes(charset)), "plaintext marker on disk");
                }
                if (suffix.equals(mode.equals("TRUNCATE") ? "-journal" : "-wal")) activeSidecar = true;
            }
            Log.i(TAG, mode + " " + moment + " " + (suffix.isEmpty() ? "db" : suffix) + " bytes=" + bytes);
        }
        return activeSidecar;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
