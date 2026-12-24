package me.hegelty.kitkatwrapper;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.SystemClock;

/** Run on API 19 with app_process. All images are synthetic. */
public final class FrameCheck {
    public static void main(String[] args) throws ReflectiveOperationException {
        if (args.length > 0) {
            if (args.length != 1 || !("native".equals(args[0]) || "mask".equals(args[0]))) {
                throw new IllegalArgumentException("Expected native or mask");
            }
            java.lang.reflect.Field fallback = FrameOpacity.class.getDeclaredField("fallback");
            fallback.setAccessible(true);
            if ((fallback.get(new FrameOpacity(1)) == null) != "native".equals(args[0])) {
                throw new AssertionError("Unexpected opacity backend");
            }
            System.out.println("BACKEND " + args[0]);
        }
        int count = 0;
        for (int height : new int[] {1, 127, 128, 129, 257, 1448}) {
            int width = height == 1448 ? 1072 : 13;
            FrameOpacity mask = new FrameOpacity(width);
            Bitmap frame = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            frame.setDensity(Bitmap.DENSITY_NONE);
            frame.eraseColor(0xff001100);
            long start = SystemClock.uptimeMillis();
            if (!mask.opaque(frame)) throw new AssertionError("solid " + height);
            System.out.println("TIMING " + height + " " + (SystemClock.uptimeMillis() - start));

            int[] values = height == 1448 ? new int[] {0, 254} : new int[] {0, 1, 128, 252, 253, 254};
            int last = height - 1;
            for (int alpha : values) {
                for (int y : new int[] {0, Math.min(127, last), Math.min(128, last), last}) {
                    int x = y == 0 ? 0 : width - 1;
                    frame.setPixel(x, y, Color.argb(alpha, 12, 54, 131));
                    if (mask.opaque(frame)) {
                        throw new AssertionError("transparent " + height + " " + y + " " + alpha);
                    }
                    frame.setPixel(x, y, Color.WHITE);
                    if (!mask.opaque(frame)) throw new AssertionError("reset " + height);
                    count++;
                }
            }
            if (height == 257) {
                for (int alpha = 0; alpha < 255; alpha++) {
                    frame.setPixel(5, 135, Color.argb(alpha, 255, 255, 255));
                    if (mask.opaque(frame)) throw new AssertionError("alpha " + alpha);
                    count++;
                }
            }
            frame.recycle();
        }
        // Exercise every column including the residual pixels of unrolled rows.
        for (int width : new int[] {1, 2, 3, 4, 7, 8, 9, 13, 31, 34, 255, 257, 1071, 1072}) {
            FrameOpacity checker = new FrameOpacity(width);
            Bitmap frame = Bitmap.createBitmap(width, 3, Bitmap.Config.ARGB_8888);
            frame.eraseColor(0xff00cc33);
            frame.setDensity(320);
            if (checker.opaque(frame)) throw new AssertionError("scaled");
            frame.setDensity(Bitmap.DENSITY_NONE);
            if (new FrameOpacity(width + 1).opaque(frame)) throw new AssertionError("width");
            for (int x = 0; x < width; x++) {
                frame.setPixel(x, 2, 0xfe00cc33);
                if (checker.opaque(frame)) throw new AssertionError("column " + x);
                frame.setPixel(x, 2, Color.BLACK);
                count++;
            }
            if (!checker.opaque(frame)) throw new AssertionError("reset");
            frame.recycle();
        }
        System.out.println("PASS " + count);
    }
}
