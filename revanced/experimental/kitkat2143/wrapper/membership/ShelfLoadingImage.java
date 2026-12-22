package me.hegelty.kitkatwrapper;

import android.graphics.drawable.Animatable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.widget.ImageView;

/** On API 19 Glide can resume the shelf spinner while its overlay is GONE. */
final class ShelfLoadingImage implements View.OnAttachStateChangeListener, ViewTreeObserver.OnPreDrawListener {
    private final ImageView image;
    private final int overlayId;
    private Animatable paused;

    private ShelfLoadingImage(ImageView image, ViewGroup overlay) {
        this.image = image;
        this.overlayId = overlay.getId();
    }

    static void watch(ImageView image, ViewGroup overlay, int resource) {
        // Data binding can request the same GIF again before Glide delivers it.
        // Leave the ordinary binding tag and any existing keyed tag alone.
        if (image.getTag(resource) != null) return;
        ShelfLoadingImage listener = new ShelfLoadingImage(image, overlay);
        image.setTag(resource, listener);
        image.addOnAttachStateChangeListener(listener);
        if (image.isAttachedToWindow()) listener.onViewAttachedToWindow(image);
    }

    @Override public void onViewAttachedToWindow(View view) {
        view.getViewTreeObserver().addOnPreDrawListener(this);
    }

    @Override public void onViewDetachedFromWindow(View view) {
        view.getViewTreeObserver().removeOnPreDrawListener(this);
    }

    @Override public boolean onPreDraw() {
        // A reattached image may belong to a newly inflated loading layout.
        ViewParent parent = image.getParent();
        if (!(parent instanceof ViewGroup)) return true;
        ViewGroup overlay = (ViewGroup) parent;
        if (overlay.getId() != overlayId || overlay.getChildAt(0) != image) return true;
        Drawable drawable = image.getDrawable();
        Animatable current = drawable instanceof Animatable ? (Animatable) drawable : null;
        boolean gone = overlay.getVisibility() == View.GONE;
        paused = update(current, paused, gone, !gone && paused != null &&
                image.getWindowVisibility() == View.VISIBLE && image.isShown());
        return true;
    }

    // Resume only the same animation we actually stopped. The binding owns
    // replacement drawables, loading text and the overlay's visibility.
    static Animatable update(Animatable current, Animatable paused, boolean gone, boolean shown) {
        if (current == null) return null;
        if (current != paused) paused = null;
        if (gone && current.isRunning()) {
            current.stop();
            return current;
        }
        if (shown && current == paused) {
            if (!current.isRunning()) current.start();
            return null;
        }
        return paused;
    }
}
