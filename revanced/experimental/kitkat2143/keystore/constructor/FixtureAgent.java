package me.hegelty.fixtures.keystore;

import android.content.Context;
import java.io.IOException;
import java.security.GeneralSecurityException;

/** Source-owned final class with a Context constructor and process-wide companion. */
final class FixtureAgent {
    static final Companion Companion = new Companion();

    FixtureAgent(Context context) throws GeneralSecurityException, IOException {
        Companion.onConstruction(context);
    }

    byte[] encrypt(byte[] sample) throws GeneralSecurityException, IOException {
        return Companion.operation().encrypt(sample);
    }

    byte[] decrypt(byte[] sample) throws GeneralSecurityException, IOException {
        return Companion.operation().decrypt(sample);
    }

    static final class Companion {
        static final String ALIAS = "constructor-control";
        private final LazyKeyAgent operations = new LazyKeyAgent(ALIAS);
        boolean eagerControl = true;
        Context application;

        private Companion() {}

        private synchronized void onConstruction(Context context) throws GeneralSecurityException, IOException {
            Context app = context.getApplicationContext();
            if (app == null) throw new IllegalArgumentException("Expected application context");
            if (eagerControl) operations.prepare();
            application = app;
        }

        private synchronized LazyKeyAgent operation() {
            if (application == null) throw new IllegalStateException("Missing application context");
            // The backend verifies the platform policy and entry on each use.
            return operations;
        }
    }
}
