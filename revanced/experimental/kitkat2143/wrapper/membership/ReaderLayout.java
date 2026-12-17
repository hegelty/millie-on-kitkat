package me.hegelty.kitkatwrapper;

import android.app.ActionBar;
import android.app.Activity;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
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

    // The two activities use full-width content, not floating dialogs. Do not
    // change the decor's system bar insets or touch the WebView's page margins.
    private static void expandToContent(View child) {
        while (child != null && child.getId() != android.R.id.content && child.getParent() instanceof View) {
            fill(child);
            child = (View) child.getParent();
        }
        if (child != null && child.getId() == android.R.id.content) {
            child.setPadding(0, child.getPaddingTop(), 0, child.getPaddingBottom());
        }
    }

    static void apply(Activity screen) {
        String type = screen.getClass().getName();
        if ("kr.co.millie.eink.bookshelf.BookshelfActivity".equals(type)) {
            View bar = find(screen, "bookshelf_navibar");
            if (!(bar instanceof ViewGroup)) return;
            ActionBar title = screen.getActionBar();
            if (title != null) title.hide();
            expandToContent(bar);
            View tabs = find(screen, "linearLayout");
            if (tabs instanceof LinearLayout && tabs.getParent() == bar) shelfTabs((LinearLayout) tabs);
            View footer = find(screen, "bookshelf_bottombar");
            if (footer instanceof ViewGroup) pageButtons((ViewGroup) footer);
        } else if ("kr.co.millie.eink.epub.EPubViewActivity".equals(type)) {
            View root = find(screen, "epub_base_view");
            if (root == null) return;
            expandToContent(root);
            View bottom = find(screen, "epub_bottombar");
            if (bottom != null) width(bottom, MATCH_PARENT, 8, 8);
            View menu = find(screen, "epub_buttons_content");
            if (menu instanceof LinearLayout) viewerMenu((LinearLayout) menu);
        }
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
