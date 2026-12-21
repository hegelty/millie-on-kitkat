package me.hegelty.kitkatwrapper;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.webkit.WebView;
import android.widget.FrameLayout;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A passive sibling of the reader. No changes to WebView dimensions or input. */
final class EpubLoadingView extends View implements Runnable {
    private static final Pattern COUNT = Pattern.compile("kitkat-epub-layout-([0-9]{1,6})-([1-9][0-9]{0,5})");
    private final Activity activity;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path book = new Path();
    private final float dp;
    private final long opened = SystemClock.uptimeMillis();
    private String label = "도서를 준비하는 중";
    private String count;
    private int percent = -1;
    private boolean compact, ready;
    private String previous;
    private EpubPagePreview buffers;

    static void attach(Activity activity) {
        View root = activity.getWindow().getDecorView();
        if (!(root instanceof FrameLayout)) return;
        EpubLoadingView view = new EpubLoadingView(activity);
        // The app may show a temporary message in the middle of the panel.
        // Leave that area clear without changing the reader's viewport.
        DisplayMetrics display = activity.getResources().getDisplayMetrics();
        FrameLayout.LayoutParams card = new FrameLayout.LayoutParams(
                Math.min(display.widthPixels, view.px(254)), view.px(148),
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        card.topMargin = Math.max(0, display.heightPixels / 2 - view.px(208));
        ((FrameLayout) root).addView(view, card);
        view.post(view);
    }

    private EpubLoadingView(Activity activity) {
        super(activity);
        this.activity = activity;
        dp = getResources().getDisplayMetrics().density;
        book.moveTo(0, -10);
        book.quadTo(-9, -16, -22, -13);
        book.lineTo(-22, 12);
        book.quadTo(-9, 9, 0, 15);
        book.quadTo(9, 9, 22, 12);
        book.lineTo(22, -13);
        book.quadTo(9, -16, 0, -10);
        book.lineTo(0, 15);
        setBackgroundColor(Color.WHITE);
        setContentDescription(label);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        try {
            paint.setTypeface(KitKatHangul.regular(activity));
        } catch (RuntimeException missing) {
            Log.w("MillieUiCompat", "Using system font for EPUB progress");
        }
    }

    private int px(int size) { return Math.round(size * dp); }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(this);
        if (buffers != null) buffers.stop();
        buffers = null;
        super.onDetachedFromWindow();
    }

    private void dismiss() {
        if (getParent() instanceof FrameLayout) ((FrameLayout) getParent()).removeView(this);
    }

    private void reserveFrames(WebView web) {
        if (buffers == null) buffers = EpubPagePreview.reserve(activity, web);
    }

    @Override public void run() {
        if (getParent() == null || activity.isFinishing() || activity.isDestroyed()) return;
        long elapsed = SystemClock.uptimeMillis() - opened;
        if (ready || elapsed > 300000) {
            dismiss();
            return;
        }
        WebView web = KitKatDecorContent.findViewer(activity.getWindow().getDecorView());
        String state = web == null ? null : web.getTitle();
        if ("kitkat-epub-load-failed".equals(state)) {
            dismiss();
            Log.w("MillieUiCompat", "EPUB load incomplete");
            new AlertDialog.Builder(activity)
                    .setTitle("책을 열 수 없습니다")
                    .setMessage("본문을 불러오지 못했습니다. 서재에서 다시 시도해 주세요.")
                    .setPositiveButton("서재로 돌아가기", (dialog, which) -> activity.finish())
                    .setOnCancelListener(dialog -> activity.finish())
                    .show();
            return;
        }
        if (state != null && state.startsWith("kitkat-epub-") && !state.equals(previous)) {
            previous = state;
            if ("kitkat-epub-load-ready".equals(state)) {
                ready = true;
                reserveFrames(web);
                if (buffers != null) buffers.ready(activity, web);
                buffers = null;
                showStatus("페이지 배치 완료", true, null, -1);
            } else if ("kitkat-epub-finishing".equals(state)) {
                reserveFrames(web);
                showStatus("페이지 배치 마무리 중", true, null, -1);
            } else if ("kitkat-epub-layout".equals(state)) {
                showStatus("페이지 배치 중", true, null, -1);
            } else if ("kitkat-epub-opening".equals(state)) {
                showStatus("뷰어를 여는 중", false, null, -1);
            } else if ("kitkat-epub-resuming".equals(state)) {
                showStatus("읽던 위치를 찾는 중", false, null, -1);
            } else if ("kitkat-epub-rendering".equals(state)) {
                showStatus("본문을 불러오는 중", false, null, -1);
            } else {
                Matcher match = COUNT.matcher(state);
                if (match.matches()) {
                    int done = Integer.parseInt(match.group(1)), total = Integer.parseInt(match.group(2));
                    // Reserve blanks near the end of pagination, before the
                    // final layout can block publication of the next title.
                    if (done < total && done * 5 >= total * 4) reserveFrames(web);
                    if (done < total) showStatus("페이지 배치 중", true, done + "/" + total + "장", done * 100 / total);
                }
            }
        }
        // A missing or late title must never leave the centre of the book covered.
        if (!compact && elapsed > 35000) showStatus(label, true, null, -1);
        postDelayed(this, ready ? 2000 : 500);
    }

    private void showStatus(String text, boolean bottom, String chapters, int value) {
        if (bottom && !compact) {
            compact = true;
            setLayoutParams(new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                    px(34), Gravity.BOTTOM));
        }
        label = text;
        count = chapters;
        percent = value;
        setContentDescription(count == null ? label : label + " " + count + " " + percent + "%");
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight(), cx = w / 2, cy = h / 2;
        paint.setColor(Color.BLACK);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setFakeBoldText(false);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(px(1));
        if (!compact) {
            canvas.drawRect(dp, dp, w - dp, h - dp, paint);
            canvas.save();
            canvas.translate(cx, cy - px(20));
            canvas.scale(dp, dp);
            paint.setStrokeWidth(1.8f);
            paint.setStrokeJoin(Paint.Join.ROUND);
            canvas.drawPath(book, paint);
            canvas.restore();
            cy += px(23);
        } else {
            canvas.drawLine(0, dp / 2, w, dp / 2, paint);
            if (percent >= 0) {
                paint.setStyle(Paint.Style.FILL);
                canvas.drawRect(0, 0, w * percent / 100, px(4), paint);
                cy += dp;
            }
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setTextSize(Math.min((compact ? 14 : 18) * dp, w / (count == null ? 12 : 18)));
        float baseline = cy - (paint.ascent() + paint.descent()) / 2;
        if (count == null) {
            if (ready) {
                float x = cx - paint.measureText(label) / 2 - px(10);
                paint.setStrokeWidth(px(2));
                canvas.drawLine(x - px(6), cy, x - px(2), cy + px(4), paint);
                canvas.drawLine(x - px(2), cy + px(4), x + px(5), cy - px(5), paint);
            }
            canvas.drawText(label, cx, baseline, paint);
        } else {
            paint.setTextAlign(Paint.Align.LEFT);
            canvas.drawText(label, px(12), baseline, paint);
            paint.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(count, w - px(66), baseline, paint);
            paint.setFakeBoldText(true);
            canvas.drawText(percent + "%", w - px(12), baseline, paint);
        }
    }
}
