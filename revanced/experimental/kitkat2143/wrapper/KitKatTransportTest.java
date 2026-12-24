package me.hegelty.kitkatwrapper;

import java.net.InetAddress;
import java.net.Socket;
import java.net.SocketException;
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

    private static final class Peer extends Socket {
        final InetAddress address;
        int calls;
        boolean closed;
        Peer(String ip) throws Exception { address = ip == null ? null : InetAddress.getByName(ip); }
        @Override public InetAddress getInetAddress() { return address; }
        @Override public void setTcpNoDelay(boolean enabled) throws SocketException {
            check(enabled);
            if (closed) throw new SocketException("closed");
            calls++;
        }
    }

    private static void checkLoopback() throws Exception {
        KitKatTransport.sendImmediately(null);
        check(KitKatTransport.localIdentity("0:0:0:0:0:0:0:1", "gzip"));
        for (String ip : new String[] {"127.0.0.1", "::1", "192.0.2.1", null}) {
            boolean local = "127.0.0.1".equals(ip) || "::1".equals(ip);
            Peer peer = new Peer(ip);
            KitKatTransport.sendImmediately(peer);
            peer.closed = true;
            KitKatTransport.sendImmediately(peer);
            check(peer.calls == (local ? 1 : 0));
            for (String value : new String[] {"gzip", "gzip, deflate", "gzip,deflate"}) {
                check(KitKatTransport.localIdentity(ip, value) == local);
            }
            for (String value : new String[] {null, "", "gzip, identity;q=0", "gzip, *;q=0",
                    "gzip;q=0.6", "gzip, br", "*"}) {
                check(!KitKatTransport.localIdentity(ip, value));
            }
            peer.close();
        }
    }

    public static void main(String[] args) throws Exception {
        checkLoopback();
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
