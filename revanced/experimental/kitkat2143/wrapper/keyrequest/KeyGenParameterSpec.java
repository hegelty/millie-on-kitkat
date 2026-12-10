package android.security.keystore;

import java.security.spec.AlgorithmParameterSpec;

/**
 * API 19 diagnostic carrier for the request made by 2.14.3.
 * The stock AndroidKeyStore provider decides whether to accept this type.
 */
public final class KeyGenParameterSpec implements AlgorithmParameterSpec {
    private final String alias;
    private final int purposes;
    private final AlgorithmParameterSpec parameters;
    private final String[] digests;
    private final String[] paddings;

    private KeyGenParameterSpec(Builder builder) {
        alias = builder.alias;
        purposes = builder.purposes;
        parameters = builder.parameters;
        digests = builder.digests.clone();
        paddings = builder.paddings.clone();
    }

    public String getKeystoreAlias() { return alias; }
    public int getPurposes() { return purposes; }
    public AlgorithmParameterSpec getAlgorithmParameterSpec() { return parameters; }
    public String[] getDigests() { return digests.clone(); }
    public String[] getEncryptionPaddings() { return paddings.clone(); }

    public static final class Builder {
        private final String alias;
        private final int purposes;
        private AlgorithmParameterSpec parameters;
        private String[] digests = {};
        private String[] paddings = {};

        public Builder(String alias, int purposes) {
            if (alias == null || alias.isEmpty()) throw new IllegalArgumentException("Missing alias");
            this.alias = alias;
            this.purposes = purposes;
        }

        public Builder setAlgorithmParameterSpec(AlgorithmParameterSpec spec) {
            if (spec == null) throw new NullPointerException("spec");
            parameters = spec;
            return this;
        }

        public Builder setDigests(String... values) {
            digests = values.clone();
            return this;
        }

        public Builder setEncryptionPaddings(String... values) {
            paddings = values.clone();
            return this;
        }

        public KeyGenParameterSpec build() { return new KeyGenParameterSpec(this); }
    }
}
