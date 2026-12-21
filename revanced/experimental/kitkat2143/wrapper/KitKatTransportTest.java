package me.hegelty.kitkatwrapper;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class KitKatTransportTest {
    private static final Object H2 = new Object(), H1 = new Object();
    private static final List<?> DEFAULT = Arrays.asList(H2, H1);

    public static final class Client {
        final Object policy;
        final List<?> protocols;
        int copies;
        boolean ignore;
        boolean fail;

        Client(Object policy, List<?> protocols) {
            this.policy = policy;
            this.protocols = protocols;
        }

        public List<?> protocols() { return protocols; }
        public Builder newBuilder() {
            copies++;
            return new Builder(this);
        }
    }

    public static final class Builder {
        final Client original;
        List<?> protocols;
        Builder(Client original) { this.original = original; }
        public Builder protocols(List<?> value) { protocols = value; return this; }
        public Client build() {
            if (original.fail) throw new IllegalStateException();
            return new Client(original.policy, original.ignore ? original.protocols : protocols);
        }
    }

    private static void check(boolean value) {
        if (!value) throw new AssertionError();
    }

    public static void main(String[] args) throws Exception {
        Client original = new Client(new Object(), DEFAULT);
        Client updated = (Client) KitKatTransport.fileClient(original, H1, H2);
        check(updated != original && updated.policy == original.policy);
        check(original.copies == 1 && original.protocols == DEFAULT);
        check(updated.protocols.equals(Collections.singletonList(H1)));
        check(KitKatTransport.fileClient(updated, H1, H2) == updated && updated.copies == 0);

        for (List<?> custom : Arrays.asList(Collections.singletonList(H2),
                Arrays.asList(H1, H2), Arrays.asList(H2, H1, new Object()))) {
            Client client = new Client(new Object(), custom);
            check(KitKatTransport.fileClient(client, H1, H2) == client && client.copies == 0);
        }
        original.ignore = true;
        check(KitKatTransport.fileClient(original, H1, H2) == original);
        original.fail = true;
        try {
            KitKatTransport.fileClient(original, H1, H2);
            throw new AssertionError();
        } catch (java.lang.reflect.InvocationTargetException expected) {
            check(expected.getCause() instanceof IllegalStateException);
            check(original.protocols == DEFAULT);
        }
    }
}
