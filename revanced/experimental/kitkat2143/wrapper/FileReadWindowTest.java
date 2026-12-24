package me.hegelty.kitkatwrapper;

import java.io.IOException;
import java.lang.reflect.Field;
import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import okhttp3.Call;
import okhttp3.EventListener;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okio.AsyncTimeout;

/** Offline test. Compile against real OkHttp and Okio, never the signature stubs. */
public final class FileReadWindowTest {
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }

    private static OkHttpClient adjust(OkHttpClient original) throws Exception {
        return (OkHttpClient) KitKatTransport.fileClient(original, Protocol.HTTP_1_1, Protocol.HTTP_2);
    }

    private static Call call(OkHttpClient client) {
        // No calls are executed.
        return client.newCall(new Request.Builder().url("https://example.invalid/fixture").build());
    }

    private static AsyncTimeout timer(EventListener listener) throws Exception {
        Field field = FileReadWindow.class.getDeclaredField("window");
        field.setAccessible(true);
        return (AsyncTimeout) field.get(listener);
    }

    private static long independentTimeout(int millis) throws Exception {
        CountDownLatch fired = new CountDownLatch(1);
        AsyncTimeout shortTimer = new AsyncTimeout() {
            @Override protected void timedOut() { fired.countDown(); }
        };
        shortTimer.timeout(millis, TimeUnit.MILLISECONDS);
        long start = System.nanoTime();
        shortTimer.enter();
        boolean delivered = fired.await(2, TimeUnit.SECONDS);
        long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        check(shortTimer.exit() && delivered && elapsed >= millis && elapsed < 2000);
        return elapsed;
    }

    public static void main(String[] args) throws Exception {
        OkHttpClient original = new OkHttpClient.Builder()
                .readTimeout(5, TimeUnit.MINUTES).connectTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS).build();
        OkHttpClient client = adjust(original);
        check(client.protocols().equals(Collections.singletonList(Protocol.HTTP_1_1)));
        check(adjust(client) == client && original.protocols().size() == 2);
        check(client.readTimeoutMillis() == 300000 && client.callTimeoutMillis() == 0
                && client.connectTimeoutMillis() == 30000 && client.writeTimeoutMillis() == 30000);
        check(client.interceptors().equals(original.interceptors())
                && client.networkInterceptors().equals(original.networkInterceptors())
                && client.connectionPool() == original.connectionPool()
                && client.socketFactory() == original.socketFactory()
                && client.sslSocketFactory() == original.sslSocketFactory()
                && client.hostnameVerifier() == original.hostnameVerifier()
                && client.certificatePinner().equals(original.certificatePinner())
                && client.proxy() == original.proxy() && client.proxySelector() == original.proxySelector()
                && client.authenticator() == original.authenticator()
                && client.proxyAuthenticator() == original.proxyAuthenticator()
                && client.cookieJar() == original.cookieJar() && client.dns() == original.dns()
                && client.dispatcher() == original.dispatcher()
                && client.cache() == original.cache()
                && client.connectionSpecs().equals(original.connectionSpecs())
                && client.retryOnConnectionFailure() == original.retryOnConnectionFailure()
                && client.followRedirects() == original.followRedirects()
                && client.followSslRedirects() == original.followSslRedirects());
        check(original.eventListenerFactory().create(call(original)) == EventListener.NONE);
        EventListener custom = new EventListener() {};
        OkHttpClient observed = adjust(original.newBuilder().eventListener(custom).build());
        check(observed.eventListenerFactory().create(call(observed)) == custom);
        OkHttpClient different = adjust(new OkHttpClient());
        check(different.eventListenerFactory().create(call(different)) == EventListener.NONE);
        OkHttpClient withInterceptor = adjust(original.newBuilder()
                .addInterceptor(chain -> { throw new AssertionError(); }).build());
        check(withInterceptor.eventListenerFactory().create(call(withInterceptor)) == EventListener.NONE);

        Call a = call(client), b = call(client);
        EventListener first = client.eventListenerFactory().create(a);
        EventListener second = client.eventListenerFactory().create(b);
        check(first instanceof FileReadWindow && first != second);
        first.responseBodyStart(a);
        AsyncTimeout active = timer(first);
        check(active != null && active.timeoutNanos() == TimeUnit.MINUTES.toNanos(5));
        first.responseBodyStart(a);
        check(active == timer(first));
        second.responseBodyStart(b);
        check(timer(second) != active);
        long earlier = independentTimeout(50);
        first.responseBodyEnd(a, 8192);
        first.callEnd(a);
        check(timer(first) == null && timer(second) != null);
        second.responseFailed(b, new IOException());
        check(timer(second) == null);
        second.responseBodyStart(b);
        second.callFailed(b, new IOException());
        check(timer(second) == null);
        first.responseBodyStart(a);
        first.callEnd(a);
        check(timer(first) == null);
        Call canceled = client.newBuilder().eventListener(second).build()
                .newCall(new Request.Builder().url("https://example.invalid/cancel").build());
        second.responseBodyStart(canceled);
        check(timer(second) != null);
        canceled.cancel();
        check(canceled.isCanceled() && timer(second) == null);
        second.responseBodyStart(canceled);
        check(timer(second) == null);

        // Use a short private entry to check its own expiry and later deadlines.
        EventListener shortWindow = new FileReadWindow.Factory(original.eventListenerFactory(), 40).create(a);
        shortWindow.responseBodyStart(a);
        check(timer(shortWindow) != null);
        long later = independentTimeout(110);
        shortWindow.responseBodyEnd(a, 1);
        check(timer(shortWindow) == null && !a.isCanceled() && !b.isCanceled());
        System.out.println("PASS " + earlier + " " + later);
    }
}
