package me.hegelty.kitkatwrapper;

import android.app.ActionBar;
import android.app.Activity;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;

/** Use the available window width on KitKat, without changing display density or book typography. */
final class ReaderLayout {
    private static int dp(View view, int size) {
        return Math.round(view.getResources().getDisplayMetrics().density * size);
    }

    private static View find(Activity activity, String name) {
        int id = activity.getResources().getIdentifier(name, "id", activity.getPackageName());
        return id == 0 ? null : activity.findViewById(id);
    }

    private static void width(View view, int width, int start, int end) {
        ViewGroup.LayoutParams params = view.getLayoutParams();
        params.width = width;
        if (params instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams margins = (ViewGroup.MarginLayoutParams) params;
            margins.leftMargin = margins.rightMargin = 0;
            margins.setMarginStart(dp(view, start));
            margins.setMarginEnd(dp(view, end));
        }
        view.setLayoutParams(params);
    }

    private static void fill(View view) {
        width(view, MATCH_PARENT, 0, 0);
        view.setPadding(0, view.getPaddingTop(), 0, view.getPaddingBottom());
    }

    private static void share(View view) {
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) view.getLayoutParams();
        params.weight = 1;
        view.setMinimumWidth(0);
        view.setPadding(0, 0, 0, 0);
        width(view, 0, 0, 0);
    }

    // KitKat can put the app's content inside several more containers.
    // Remove paired horizontal insets only. Keep status and navigation bars,
    // including a navigation bar on just one side of a landscape window.
    private static boolean trimFrame(View child, View decor) {
        boolean changed = false;
        for (View frame = child; frame != null; ) {
            int left = frame.getPaddingLeft(), right = frame.getPaddingRight();
            int gap = Math.min(left, right);
            if (gap > 0) {
                frame.setPadding(left - gap, frame.getPaddingTop(), right - gap, frame.getPaddingBottom());
                changed = true;
            }
            if (frame == decor || !(frame.getParent() instanceof View)) break;
            ViewGroup.LayoutParams params = frame.getLayoutParams();
            boolean resize = params.width != MATCH_PARENT;
            if (params instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams margins = (ViewGroup.MarginLayoutParams) params;
                int start = margins.getMarginStart(), end = margins.getMarginEnd();
                int margin = Math.min(start, end);
                if (margin > 0) {
                    margins.setMarginStart(start - margin);
                    margins.setMarginEnd(end - margin);
                    margins.leftMargin = Math.max(0, margins.leftMargin - margin);
                    margins.rightMargin = Math.max(0, margins.rightMargin - margin);
                    resize = true;
                }
            }
            if (resize) {
                params.width = MATCH_PARENT;
                frame.setLayoutParams(params);
                changed = true;
            }
            frame = (View) frame.getParent();
        }
        return changed;
    }

    private static void expandToWindow(Activity screen, View root) {
        Window window = screen.getWindow();
        View decor = window.getDecorView();
        if (window.getAttributes().width != MATCH_PARENT) {
            window.setLayout(MATCH_PARENT, window.getAttributes().height);
        }
        fill(root);
        trimFrame(root, decor);
        // fitSystemWindows may run after onResume. Recheck once before the
        // first draw, without installing a per-frame listener in the reader.
        root.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                root.getViewTreeObserver().removeOnPreDrawListener(this);
                return !trimFrame(root, decor);
            }
        });
    }

    private static void expandShelf(Activity screen, ViewGroup root) {
        expandToWindow(screen, root);
        // Both layouts declare the tabs, grid, footer and dividers full width.
        // Keep the constraints of the empty, loading and search overlays.
        for (int i = 0; i < root.getChildCount(); i++) {
            View row = root.getChildAt(i);
            if (row.getLayoutParams().width == MATCH_PARENT) fill(row);
        }
    }

    // Each page holds three columns and two rows. Use the space measured
    // between the controls and pager, including on readers with custom bars.
    private static final View.OnLayoutChangeListener SHELF_SIZE =
            (view, l, t, r, b, oldL, oldT, oldR, oldB) -> {
                ViewGroup grid = (ViewGroup) view;
                int row = (b - t - grid.getPaddingTop() - grid.getPaddingBottom()) / 2;
                if (row < dp(grid, 132)) return;
                for (int i = 0; i < grid.getChildCount(); i++) sizeBook(grid.getChildAt(i), row);
            };

    private static final View.OnLayoutChangeListener SHELF_ROWS =
            (view, l, t, r, b, oldL, oldT, oldR, oldB) -> {
                ViewGroup list = (ViewGroup) view;
                int rows = list.getChildCount();
                if (rows == 0) return;
                int titleId = id(list, "tv_title");
                int countId = id(list, "tv_count");
                if (titleId == 0 || countId == 0) return;
                for (int i = 0; i < rows; i++) {
                    View row = list.getChildAt(i);
                    View title = row.findViewById(titleId);
                    View count = row.findViewById(countId);
                    if (title instanceof TextView && count instanceof TextView) {
                        passiveLabel((TextView) title);
                        passiveLabel((TextView) count);
                    }
                }
            };

    private static void observe(Activity screen, String name, View.OnLayoutChangeListener listener) {
        View list = find(screen, name);
        if (!(list instanceof ViewGroup)) return;
        list.removeOnLayoutChangeListener(listener);
        list.addOnLayoutChangeListener(listener);
    }

    private static void sizeBook(View child, int row) {
        if (!(child instanceof ViewGroup) || ((ViewGroup) child).getChildCount() != 1) return;
        View card = ((ViewGroup) child).getChildAt(0);
        int coverHeight = Math.min(row - dp(child, 72), (child.getWidth() - dp(child, 16)) * 10 / 7);
        int coverWidth = coverHeight * 7 / 10;
        int cardHeight = coverHeight + dp(child, 48);
        if (coverWidth <= 0 || (child.getLayoutParams().height == row
                && card.getLayoutParams().height == cardHeight
                && card.getLayoutParams().width == coverWidth)) return;

        View cover = find(card, "bookshelf_cell_cover");
        View image = find(card, "iv_thumbnail");
        View title = find(card, "tv_book_title");
        View progress = find(card, "progress_book_reading");
        View percent = find(card, "bookshelf_cell_reading");
        if (cover == null || !(image instanceof ImageView) || !(title instanceof TextView)
                || progress == null || !(percent instanceof TextView)) return;

        // Center the image and the existing download/edit controls in the
        // same box. The original bottom-aligned wrap_content shifts one only.
        child.getLayoutParams().height = row;
        child.requestLayout();
        card.getLayoutParams().height = cardHeight;
        card.getLayoutParams().width = coverWidth;
        cover.getLayoutParams().height = coverHeight;
        cover.getLayoutParams().width = coverWidth;
        image.getLayoutParams().height = MATCH_PARENT;
        width(image, MATCH_PARENT, 0, 0);
        ((ImageView) image).setScaleType(ImageView.ScaleType.FIT_CENTER);
        if (progress.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
            ((ViewGroup.MarginLayoutParams) progress.getLayoutParams()).topMargin = dp(progress, 4);
        }
        if (title.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
            ((ViewGroup.MarginLayoutParams) title.getLayoutParams()).topMargin = dp(title, 6);
        }
        width(progress, MATCH_PARENT, 0, 0);
        caption((TextView) title, 13);
        caption((TextView) percent, 11);
        View badge = find(card, "v_badge_not_service");
        if (badge instanceof TextView) {
            badge.setPadding(0, 0, 0, 0);
            ((TextView) badge).setSingleLine(true);
            ((TextView) badge).setGravity(Gravity.CENTER);
            width(badge, dp(child, 40), 0, 0);
        }
    }

    private static int id(View parent, String name) {
        return parent.getResources().getIdentifier(name, "id", parent.getContext().getPackageName());
    }

    private static View find(View parent, String name) {
        int id = id(parent, name);
        return id == 0 ? null : parent.findViewById(id);
    }

    // On KitKat even a label without a listener can be clickable and take
    // the tap away from its parent. Leave real buttons and input fields alone.
    private static void passiveLabel(TextView label) {
        if (label.hasOnClickListeners() || label instanceof android.widget.EditText) return;
        if (label.isClickable()) label.setClickable(false);
        if (label.isLongClickable()) label.setLongClickable(false);
        if (label.isFocusable()) label.setFocusable(false);
    }

    private static void caption(TextView label, int size) {
        passiveLabel(label);
        label.setPadding(0, 0, 0, 0);
        label.setSingleLine(true);
        label.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
        label.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        label.getLayoutParams().height = dp(label, 17);
        width(label, MATCH_PARENT, 0, 0);
    }

    static void apply(Activity screen) {
        String type = screen.getClass().getName();
        if ("kr.co.millie.eink.bookshelf.BookshelfActivity".equals(type)) {
            shelf(screen);
        } else if ("kr.co.millie.eink.bookshelf.BookShelfDetailActivity".equals(type)) {
            if (screen.getActionBar() != null) screen.getActionBar().hide();
            observe(screen, "bookshelf_list", SHELF_SIZE);
        } else if ("kr.co.millie.eink.epub.EPubViewActivity".equals(type)) {
            View root = find(screen, "epub_base_view");
            if (root == null) return;
            expandToWindow(screen, root);
            View header = find(screen, "epub_navibar");
            if (header != null) fill(header);
            View bottom = find(screen, "epub_bottombar");
            if (bottom != null) width(bottom, MATCH_PARENT, 8, 8);
            View menu = find(screen, "epub_buttons_content");
            if (menu instanceof LinearLayout) viewerMenu((LinearLayout) menu);
        }
    }

    static void shelf(Activity screen) {
        View bar = find(screen, "bookshelf_navibar");
        if (!(bar instanceof ViewGroup) || !(bar.getParent() instanceof ViewGroup)) return;
        ActionBar title = screen.getActionBar();
        if (title != null) title.hide();
        expandShelf(screen, (ViewGroup) bar.getParent());
        observe(screen, "bookshelf_list", SHELF_SIZE);
        observe(screen, "rv_book_shelf", SHELF_ROWS);
        View tabs = find(screen, "linearLayout");
        if (tabs instanceof LinearLayout && tabs.getParent() == bar) shelfTabs((LinearLayout) tabs);
        View footer = find(screen, "bookshelf_bottombar");
        if (footer instanceof ViewGroup) pageButtons((ViewGroup) footer);
    }

    static void shelfTabs(LinearLayout tabs) {
        // Leave a separate hit target at the end for settings.
        width(tabs, MATCH_PARENT, 0, 52);
        tabs.setPadding(0, 0, 0, 0);
        for (int i = 0; i < tabs.getChildCount(); i++) {
            View tab = tabs.getChildAt(i);
            if (!(tab instanceof LinearLayout)) continue;
            share(tab);
            LinearLayout box = (LinearLayout) tab;
            for (int j = 0; j < box.getChildCount(); j++) {
                View item = box.getChildAt(j);
                fill(item);
                if (item instanceof TextView) {
                    TextView text = (TextView) item;
                    passiveLabel(text);
                    text.setSingleLine(true);
                    text.setGravity(Gravity.CENTER);
                    text.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
                }
            }
        }
    }

    static void pageButtons(ViewGroup footer) {
        if (footer.getChildCount() != 2 || !(footer.getChildAt(1) instanceof LinearLayout)) return;
        View first = footer.getChildAt(0);
        width(first, dp(first, 48), 4, 0);
        first.setPadding(0, 0, 0, 0);
        LinearLayout pages = (LinearLayout) footer.getChildAt(1);
        width(pages, MATCH_PARENT, 56, 4);
        pages.setPadding(0, 0, 0, 0);
        for (int i = 0; i < pages.getChildCount(); i++) {
            View button = pages.getChildAt(i);
            share(button);
            if (button instanceof TextView) {
                TextView text = (TextView) button;
                text.setSingleLine(true);
                text.setGravity(Gravity.CENTER);
                text.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
            }
        }
    }

    static void viewerMenu(LinearLayout menu) {
        int gap = dp(menu, 6);
        menu.setPadding(gap, gap, gap, gap);
        for (int i = 0; i < menu.getChildCount(); i++) {
            View column = menu.getChildAt(i);
            if (!(column instanceof LinearLayout)) continue;
            share(column);
            LinearLayout group = (LinearLayout) column;
            for (int j = 0; j < group.getChildCount(); j++) {
                View action = group.getChildAt(j);
                if (!(action instanceof LinearLayout)) continue;
                LinearLayout row = (LinearLayout) action;
                fill(row);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(gap, 0, gap, 0);
                row.setMinimumHeight(dp(row, 48));
                for (int k = 0; k < row.getChildCount(); k++) {
                    View child = row.getChildAt(k);
                    if (child instanceof ImageView) {
                        width(child, dp(row, 24), 0, 0);
                        child.getLayoutParams().height = dp(row, 24);
                        ((ImageView) child).setScaleType(ImageView.ScaleType.FIT_CENTER);
                    } else if (child instanceof TextView) {
                        TextView label = (TextView) child;
                        passiveLabel(label);
                        share(label);
                        label.setPadding(gap, 0, 0, 0);
                        label.setGravity(Gravity.CENTER_VERTICAL);
                        label.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
                        label.setMaxLines(2);
                    }
                }
            }
        }
    }
}
