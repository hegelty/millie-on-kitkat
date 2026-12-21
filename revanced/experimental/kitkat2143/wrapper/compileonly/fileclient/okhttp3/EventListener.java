package okhttp3;

import java.io.IOException;

// Only these callbacks are referenced by the file listener.
public abstract class EventListener {
    public static final EventListener NONE = null;
    public interface Factory { EventListener create(Call call); }
    public void responseBodyStart(Call call) {}
    public void responseBodyEnd(Call call, long bytes) {}
    public void responseFailed(Call call, IOException error) {}
    public void callEnd(Call call) {}
    public void callFailed(Call call, IOException error) {}
    public void canceled(Call call) {}
}
