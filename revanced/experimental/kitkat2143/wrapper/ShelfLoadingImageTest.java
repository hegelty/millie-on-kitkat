package me.hegelty.kitkatwrapper;

import android.graphics.drawable.Animatable;

/** JVM checks for deferred Glide loads, repeat bindings and shelf resumes. */
public final class ShelfLoadingImageTest {
    private static final class Animation implements Animatable {
        boolean running;
        int starts, stops;

        @Override public void start() {
            if (running) throw new AssertionError("duplicate start");
            running = true;
            starts++;
        }
        @Override public void stop() {
            if (!running) throw new AssertionError("duplicate stop");
            running = false;
            stops++;
        }
        @Override public boolean isRunning() { return running; }
    }

    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }

    public static void main(String[] args) {
        Animation first = new Animation();
        Animatable paused = ShelfLoadingImage.update(first, null, true, false);
        check(paused == null);
        check(ShelfLoadingImage.update(first, paused, false, true) == null && first.starts == 0);

        // The resource arrives after its overlay disappeared.
        first.start();
        paused = ShelfLoadingImage.update(first, paused, true, false);
        check(paused == first && first.stops == 1);
        check(ShelfLoadingImage.update(first, paused, true, false) == first);
        check(ShelfLoadingImage.update(first, paused, false, false) == first && !first.running);
        paused = ShelfLoadingImage.update(first, paused, false, true);
        check(paused == null && first.running && first.starts == 2);
        check(ShelfLoadingImage.update(first, paused, false, true) == null && first.stops == 1);

        // Glide can start it independently on resume, hidden or visible.
        paused = ShelfLoadingImage.update(first, paused, true, false);
        first.start();
        paused = ShelfLoadingImage.update(first, paused, true, false);
        check(paused == first && first.stops == 3);
        first.start();
        paused = ShelfLoadingImage.update(first, paused, false, true);
        check(paused == null && first.starts == 4);

        Animation replacement = new Animation();
        paused = ShelfLoadingImage.update(first, paused, true, false);
        check(ShelfLoadingImage.update(null, paused, false, true) == null);
        check(ShelfLoadingImage.update(replacement, paused, false, true) == null);
        check(!first.running && !replacement.running);
        replacement.start();
        check(ShelfLoadingImage.update(replacement, paused, true, false) == replacement);
        check(replacement.stops == 1 && first.stops == 4);
    }
}
