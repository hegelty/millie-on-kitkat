import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/** Check the Android system network path without sending an HTTP request. */
public final class NetworkProbe {
    private static final String HOST = "apis.millie.co.kr";
    private static final int PORT = 443;
    private static final int TIMEOUT_MS = 5000;

    public static void main(String[] args) {
        InetAddress[] addresses;
        try {
            addresses = InetAddress.getAllByName(HOST);
        } catch (IOException e) {
            System.out.println("dns=fail tcp=untested tls=untested");
            return;
        }
        boolean connected = false;
        for (InetAddress address : addresses) {
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress(address, PORT), TIMEOUT_MS);
                connected = true;
                socket.setSoTimeout(TIMEOUT_MS);
                SSLSocketFactory factory = HttpsURLConnection.getDefaultSSLSocketFactory();
                try (SSLSocket tls = (SSLSocket) factory.createSocket(socket, HOST, PORT, true)) {
                    tls.setSoTimeout(TIMEOUT_MS);
                    tls.startHandshake();
                    if (HttpsURLConnection.getDefaultHostnameVerifier().verify(HOST, tls.getSession())) {
                        System.out.println("dns=pass tcp=pass tls=pass");
                        return;
                    }
                }
            } catch (IOException e) {
                // One address family can be unreachable even when another works.
            }
        }
        System.out.println(connected ? "dns=pass tcp=pass tls=fail" : "dns=pass tcp=fail tls=untested");
    }
}
