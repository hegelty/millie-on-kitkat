package okio;

import java.util.concurrent.TimeUnit;

// Compile only. Never include a second copy of Okio in the wrapper.
public class AsyncTimeout extends Timeout {
    @Override public Timeout timeout(long interval, TimeUnit unit) { throw new AssertionError(); }
    public final void enter() { throw new AssertionError(); }
    public final boolean exit() { throw new AssertionError(); }
}
