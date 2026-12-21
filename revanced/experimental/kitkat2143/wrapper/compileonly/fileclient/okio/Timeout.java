package okio;

import java.util.concurrent.TimeUnit;

public abstract class Timeout {
    public abstract Timeout timeout(long interval, TimeUnit unit);
}
