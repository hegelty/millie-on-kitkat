package me.hegelty.kitkatwrapper;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;

/** Check the alpha channel without transferring screen pixels to Java. */
final class FrameOpacity {
    private static final int ROWS = 128;
    private final Bitmap white, mask;
    private final Canvas canvas;
    private final Paint paint;

    static long bytes(int width) {
        return 8L * width * ROWS;
    }

    FrameOpacity(int width) {
        white = strip(width);
        white.eraseColor(Color.WHITE);
        mask = strip(width);
        canvas = new Canvas(mask);
        paint = new Paint();
        paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
    }

    private static Bitmap strip(int width) {
        Bitmap bitmap = Bitmap.createBitmap(width, ROWS, Bitmap.Config.ARGB_8888);
        bitmap.setDensity(Bitmap.DENSITY_NONE);
        return bitmap;
    }

    boolean opaque(Bitmap frame) {
        if (frame.getWidth() != mask.getWidth() || frame.getDensity() != Bitmap.DENSITY_NONE) return false;
        // Fold every strip into a white mask. DST_IN ignores the page
        // colours and can only decrease the mask's opacity. Any loss
        // survives subsequent strips, including a partial last strip.
        mask.eraseColor(Color.WHITE);
        int height = frame.getHeight();
        for (int top = 0; top < height; top += ROWS) {
            canvas.drawBitmap(frame, 0, -top, paint);
        }
        return mask.sameAs(white);
    }
}
