package me.hegelty.kitkatwrapper;

import java.io.IOException;
import java.util.concurrent.TimeUnit;
import okhttp3.Call;
import okhttp3.EventListener;
import okio.AsyncTimeout;

/**
 * Okio signals its watchdog when a newly scheduled timeout becomes the first
 * in the queue. A passive entry for the lifetime of a file response keeps
 * successive five-minute socket reads from repeatedly waking that thread.
 * Earlier deadlines still take precedence. All socket timers run as usual.
 */
final class FileReadWindow extends EventListener {
    static final class Factory implements EventListener.Factory {
        private final EventListener.Factory delegate;
        private final int intervalMillis;

        Factory(EventListener.Factory delegate, int intervalMillis) {
            this.delegate = delegate;
            this.intervalMillis = intervalMillis;
        }

        @Override public EventListener create(Call call) {
            EventListener original = delegate.create(call);
            if (original != NONE) return original;
            try {
                return new FileReadWindow(intervalMillis);
            } catch (LinkageError unavailable) {
                return original;
            }
        }
    }

    private final int intervalMillis;
    private AsyncTimeout window;

    private FileReadWindow(int intervalMillis) {
        this.intervalMillis = intervalMillis;
    }

    @Override public synchronized void responseBodyStart(Call call) {
        if (window != null) return;
        try {
            if (call.isCanceled()) return;
            // This plain AsyncTimeout has an empty timedOut() callback. It
            // retains no call or socket, expires independently and is not renewed.
            AsyncTimeout timer = new AsyncTimeout();
            timer.timeout(intervalMillis, TimeUnit.MILLISECONDS);
            timer.enter();
            window = timer;
        } catch (LinkageError | RuntimeException unavailable) {
            // Leave the application's own timeouts in control.
        }
    }

    private synchronized void finish() {
        AsyncTimeout timer = window;
        window = null;
        if (timer != null) {
            try {
                timer.exit();
            } catch (LinkageError | RuntimeException unavailable) {
                // The passive entry also expires on its own.
            }
        }
    }

    @Override public void responseBodyEnd(Call call, long bytes) { finish(); }
    @Override public void responseFailed(Call call, IOException error) { finish(); }
    @Override public void callEnd(Call call) { finish(); }
    @Override public void callFailed(Call call, IOException error) { finish(); }
    @Override public void canceled(Call call) { finish(); }
}
