package me.hegelty.layouttest;
import android.app.*;
import android.content.*;
import android.os.*;
import android.util.Log;
import android.view.*;
import android.widget.*;
import java.lang.reflect.*;
import java.util.*;
/**
 * Standalone API 19 instrumentation. Uses synthetic data in the application's
 * normal AppCompat context and never sends login or library requests.
 */
public final class Probe extends Instrumentation {
    int failures;
    static final String app = "kr.co.millie.eink", shelf = app + ".bookshelf.", tag = "ShelfTest";
    Activity screen;

    @Override
    public void onCreate(Bundle b) {
        super.onCreate(b);
        start();
    }
    int id(String n) {
        return screen.getResources().getIdentifier(n, "id", app);
    }
    int layout(String n) {
        return screen.getResources().getIdentifier(n, "layout", app);
    }
    View find(String name) {
        return screen.findViewById(id(name));
    }
    Class<?> cls(String n) throws Exception {
        return screen.getClassLoader().loadClass(n);
    }

    void report(String s, Throwable t) {
        failures++;
        while (t.getCause() != null) t = t.getCause();
        Log.e(tag, s + " failed", t);
    }

    void check(String what, boolean b) {
        if (!b)
            throw new AssertionError(what);
    }

    void exerciseWidgets() {
        try {
            EdgeEffect effect = new EdgeEffect(screen);
            cls("androidx.core.widget.EdgeEffectCompat")
                    .getMethod("onPull", EdgeEffect.class, float.class, float.class)
                    .invoke(null, effect, .1f, .5f);
            effect.finish();
            cls("androidx.core.os.MessageCompat")
                    .getMethod("isAsynchronous", Message.class)
                    .invoke(null, Message.obtain());
            Log.i(tag, "scroll ok");
        } catch (Throwable t) {
            report("scroll", t);
        }
        try {
            PopupWindow pop = new PopupWindow(screen);
            Class<?> popClass = cls("androidx.core.widget.PopupWindowCompat");
            popClass.getMethod("setOverlapAnchor", PopupWindow.class, boolean.class).invoke(null, pop, true);
            popClass.getMethod("setWindowLayoutType", PopupWindow.class, int.class).invoke(null, pop, 1002);
            Log.i(tag, "popup ok");
        } catch (Throwable t) {
            report("popup", t);
        }
        try {
            cls("androidx.core.widget.CheckedTextViewCompat")
                    .getMethod("setCheckMarkTintList", CheckedTextView.class,
                            android.content.res.ColorStateList.class)
                    .invoke(null, new CheckedTextView(screen), null);
            Log.i(tag, "checkMark ok");
        } catch (Throwable t) {
            report("checkMark", t);
        }
        try {
            cls("androidx.core.view.ViewGroupCompat")
                    .getMethod("isTransitionGroup", ViewGroup.class)
                    .invoke(null, new FrameLayout(screen));
            Log.i(tag, "transition ok");
        } catch (Throwable t) {
            report("transition", t);
        }
        try {
            cls("androidx.core.graphics.PaintCompat")
                    .getMethod("hasGlyph", android.graphics.Paint.class, String.class)
                    .invoke(null, new android.graphics.Paint(), "한");
            Log.i(tag, "glyph ok");
        } catch (Throwable t) {
            report("glyph", t);
        }
        try {
            cls("androidx.core.view.animation.PathInterpolatorCompat")
                    .getMethod("create", float.class, float.class)
                    .invoke(null, .2f, .7f);
            Log.i(tag, "interpolator ok");
        } catch (Throwable t) {
            report("interpolator", t);
        }
        try {
            int color = screen.getResources().getIdentifier("black", "color", app);
            cls("androidx.core.content.ContextCompat")
                    .getMethod("getColor", Context.class, int.class)
                    .invoke(null, screen, color);
            Log.i(tag, "color ok");
        } catch (Throwable t) {
            report("color", t);
        }
        try {
            Class<?> c = cls("androidx.core.view.accessibility.AccessibilityNodeInfoCompat");
            Object obj = c.getMethod("obtain").invoke(null);
            c.getMethod("getActionList").invoke(obj);
            c.getMethod("setError", CharSequence.class).invoke(obj, "test");
            c.getMethod("addAction", int.class).invoke(obj, 16);
            check("native accessibility actions",
                    (((Integer) c.getMethod("getActions").invoke(obj)) & 16) != 0);
            Log.i(tag, "accessibility ok");
        } catch (Throwable t) {
            report("accessibility", t);
        }
    }

    void applyShelf() throws Exception {
        Method m = cls("me.hegelty.kitkatwrapper.ReaderLayout").getDeclaredMethod("shelf", Activity.class);
        m.setAccessible(true);
        m.invoke(null, screen);
    }

    void runExtras() {
        exerciseWidgets();
        try {
            Class<?> ct = cls(app + ".core.model.viewer.CertificateTimeFailureKt");
            Method check = ct.getDeclaredMethod("isCertificateTimeFailure", Throwable.class);
            check.setAccessible(true);
            check("issuer classification",
                    Boolean.FALSE.equals(check.invoke(
                            null, new java.security.cert.CertPathValidatorException("unknown issuer"))));
            check("expired classification",
                    Boolean.TRUE.equals(
                            check.invoke(null, new java.security.cert.CertificateExpiredException())));
        } catch (Throwable t) {
            report("cert", t);
        }
        try {
            Class<?> helper = cls("androidx.core.widget.CompoundButtonCompat");
            RadioButton rb = new RadioButton(screen);
            android.graphics.drawable.Drawable dr = new android.graphics.drawable.ColorDrawable(0xff334455);
            rb.setButtonDrawable(dr);
            check("radio",
                    dr == helper.getMethod("getButtonDrawable", CompoundButton.class).invoke(null, rb));
            cls("androidx.core.view.ViewCompat")
                    .getMethod("setBackgroundTintList", View.class, android.content.res.ColorStateList.class)
                    .invoke(null, rb, null);
            Log.i(tag, "widget ok");
        } catch (Throwable t) {
            report("widget", t);
        }
        try {
            Class<?> tab = cls(shelf + "BookshelfTabOrder"), page = cls(shelf + "BookshelfPaging");
            binding = cls("androidx.databinding.DataBindingUtil")
                              .getMethod("setContentView", Activity.class, int.class)
                              .invoke(null, screen, layout("activity_bookshelf"));
            applyShelf();
            for (Object st : tab.getEnumConstants()) {
                Object pp = page.newInstance();
                page.getMethod("setTab", tab).invoke(pp, st);
                binding.getClass().getMethod("setPaging", page).invoke(binding, pp);
                for (boolean edit : new boolean[] {false, true, false}) {
                    binding.getClass().getMethod("setIsEditMode", boolean.class).invoke(binding, edit);
                    binding.getClass().getMethod("executePendingBindings").invoke(binding);
                }
                Log.i(tag, "tab " + st + " ok");
            }
        } catch (Throwable t) {
            report("tabs", t);
        }
    }

    void screenTests() {
        for (String n : ("activity_book_shelf_detail activity_book_shelf_list activity_book_shelf_series "
                     + "activity_bookshelf activity_epub_view activity_footnote_popup activity_login "
                     + "activity_main activity_millie_viewer_font_file_explorer "
                       + "activity_my_library_book_list "
                     + "activity_opensource activity_pdfview activity_search activity_settings "
                     + "activity_story_download activity_viewer_guide btn_chapter cell_font_file "
                     + "cell_story_download circular_progress_bar_layout custom_dialog dialog_add_book_shelf "
                     + "dialog_align dialog_bookshlef_detail_menu dialog_bookshlef_edit dialog_bottom_add_on "
                     + "dialog_common_v2 dialog_env dialog_font dialog_page_dircetion dialog_search_download "
                     + "fragment_opensource listheader_opensource listitem_opensource listloader_opensource "
                     + "view_bookshelf_cell view_epub_bookmark_list view_epub_bookmark_list_cell "
                     + "view_epub_font_list_button view_epub_font_list_cell view_epub_font_list_title "
                     + "view_epub_function_settings view_epub_highlight_list view_epub_highlight_list_cell "
                     + "view_epub_memo_modify view_epub_search_list view_epub_search_list_cell "
                     + "view_epub_toc_list view_epub_toc_list_cell view_epub_viewer_settings view_interval "
                     + "view_my_book_shelf_cell view_pdf_bookmark_list_cell view_pdf_toc_list_cell "
                     + "view_search_cell viewer_front_book_seekbar")
                                .split(" ")) {
            runOnMainSync(() -> {
                try {
                    View v = screen.getLayoutInflater().inflate(layout(n), new FrameLayout(screen), false);
                    v.measure(View.MeasureSpec.makeMeasureSpec(1072, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(1280, View.MeasureSpec.EXACTLY));
                    v.layout(0, 0, 1072, 1280);
                    if (n.equals("view_my_book_shelf_cell")) {
                        RadioButton rb = (RadioButton) v.findViewById(id("rv_select"));
                        rb.setChecked(true);
                        check("select", rb.isChecked());
                        rb.setChecked(false);
                        check("reset", !rb.isChecked());
                    }
                    if (n.equals("listitem_opensource") || n.equals("listheader_opensource")) {
                        cls("com.mikepenz.aboutlibraries.ui.item."
                                + (n.equals("listitem_opensource") ? "Library" : "Header")
                                + "Item$ViewHolder")
                                .getConstructor(View.class)
                                .newInstance(v);
                    }
                    Log.i(tag, "inflated " + n);
                } catch (Throwable e) {
                    report(n, e);
                }
            });
        }
    }
    Object fun() throws Exception {
        return Proxy.newProxyInstance(screen.getClassLoader(),
                new Class[] {cls("kotlin.jvm.functions.Function1")}, (p, m, a) -> null);
    }

    void switchTab(boolean grid) throws Exception {
        Class<?> tab = cls(shelf + "BookshelfTabOrder"), page = cls(shelf + "BookshelfPaging");
        Object pp = page.newInstance();
        page.getMethod("setTab", tab)
                .invoke(pp, tab.getField(grid ? "MY_LIBRARY" : "MY_BOOKSHELF").get(null));
        page.getMethod("setTotalCount", long.class).invoke(pp, 145L);
        page.getMethod("setPage", long.class).invoke(pp, 1L);
        page.getMethod("setShelfTotalCount", long.class).invoke(pp, 6L);
        page.getMethod("setShelfPageSize", long.class).invoke(pp, 6L);
        page.getMethod("setSortOrderText", String.class).invoke(pp, "담은순");
        binding.getClass().getMethod("setPaging", page).invoke(binding, pp);
        binding.getClass().getMethod("executePendingBindings").invoke(binding);
        for (String n : new String[] {"search_web_view", "layout_empty", "bookshelf_loading"})
            find(n).setVisibility(View.GONE);
    }
    Object binding;
    Object adapter(boolean grid) throws Exception {
        Class<?> fn = cls("kotlin.jvm.functions.Function1"),
                 type = cls(shelf + "view." + (grid ? "BookshelfGridAdapter" : "MyBookShelfAdapter"));
        Object a = grid ? type.getConstructor(Context.class, boolean.class, fn, fn)
                                  .newInstance(screen, false, fun(), fun())
                        : type.getConstructor(fn, fn).newInstance(fun(), fun());
        ArrayList<Object> items = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            Object it = cls(grid ? app + ".core.database.entity.BookItem" : shelf + "model.BookShelfItem")
                                .newInstance();
            if (!grid) {
                it.getClass()
                        .getMethod("setBookshelfName", String.class)
                        .invoke(it, "테스트 책장 " + (i + 1));
                it.getClass().getMethod("setBookshelfBookCount", int.class).invoke(it, 10 + i);
            }
            if (grid) {
                Field f = it.getClass().getDeclaredField("isServiced");
                f.setAccessible(true);
                f.set(it, i != 5);
                f = it.getClass().getDeclaredField("contentName");
                f.setAccessible(true);
                f.set(it, "테스트 도서 " + (i + 1));
            }
            items.add(it);
        }
        if (grid) {
            Class<?> tab = cls(shelf + "BookshelfTabOrder");
            type.getMethod("setItem", List.class, tab).invoke(a, items, tab.getField("MY_LIBRARY").get(null));
        } else
            type.getMethod("setItem", List.class, boolean.class, boolean.class)
                    .invoke(a, items, false, false);
        return a;
    }

    void tryAdapter(boolean grid, boolean attach) {
        String test = grid ? "grid" : "list";
        try {
            ViewGroup parent = (ViewGroup) find(grid ? "bookshelf_list" : "rv_book_shelf");
            Object a = adapter(grid);
            Class<?> rv = cls("androidx.recyclerview.widget.RecyclerView");
            if (attach) {
                switchTab(grid);
                find(grid ? "rv_book_shelf" : "bookshelf_list").setVisibility(View.GONE);
                parent.setVisibility(View.VISIBLE);
                if (grid)
                    rv.getMethod("addItemDecoration", cls(rv.getName() + "$ItemDecoration"))
                            .invoke(parent,
                                    cls(shelf + "view.GridSpacingDecoration")
                                            .getConstructor(int.class, int.class)
                                            .newInstance(3, 20));
                rv.getMethod("setAdapter", cls(rv.getName() + "$Adapter")).invoke(parent, a);
            } else {
                Object vh = a.getClass()
                                    .getMethod("onCreateViewHolder", ViewGroup.class, int.class)
                                    .invoke(a, parent, 0);
                a.getClass()
                        .getMethod("onBindViewHolder", cls(rv.getName() + "$ViewHolder"), int.class)
                        .invoke(a, vh, 0);
            }
            Log.i(tag, test + " " + attach + " ok");
        } catch (Throwable t) {
            report(test, t);
        }
    }

    void capture(String name) {
        try {
            View root = screen.getWindow().getDecorView();
            android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(
                    root.getWidth(), root.getHeight(), android.graphics.Bitmap.Config.ARGB_8888);
            runOnMainSync(() -> root.draw(new android.graphics.Canvas(b)));
            try (java.io.OutputStream os = getTargetContext().openFileOutput(name + ".png", 0)) {
                b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, os);
            }
            b.recycle();
        } catch (Throwable t) {
            report("screenshot", t);
        }
    }

    void sample() {
        ViewGroup grid = (ViewGroup) find("bookshelf_list");
        for (int i = 0; i < grid.getChildCount(); i++) {
            View cell = grid.getChildAt(i);
            android.graphics.Bitmap b =
                    android.graphics.Bitmap.createBitmap(122, 180, android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas c = new android.graphics.Canvas(b);
            c.drawColor(0xffdddddd);
            android.graphics.Paint paint = new android.graphics.Paint();
            paint.setTypeface(android.graphics.Typeface.createFromAsset(
                    screen.getAssets(), "fonts/notokr-regular.ttf"));
            paint.setColor(0xff666666);
            paint.setTextSize(16);
            c.drawText("표지 " + (i + 1), 34, 43, paint);
            c.drawRect(15, 135, 108, 137, paint);
            ((ImageView) cell.findViewById(id("iv_thumbnail"))).setImageBitmap(b);
            // Synthetic covers only. Include a disabled card and a downloaded one.
            for (String n : new String[] {"v_badge_not_service", "container_not_service"})
                cell.findViewById(id(n)).setVisibility(i == 5 ? View.VISIBLE : View.GONE);
            cell.findViewById(id("download_start"))
                    .setVisibility(i == 0 || i == 5 ? View.GONE : View.VISIBLE);
            ((TextView) cell.findViewById(id("tv_book_title"))).setText("테스트 도서 " + (i + 1));
            ((TextView) cell.findViewById(id("bookshelf_cell_reading"))).setText(i == 0 ? "27%" : "0%");
        }
    }

    void inspect() {
        ViewGroup grid = (ViewGroup) find("bookshelf_list");
        Log.i(tag, "grid " + grid + " size=" + grid.getChildCount());
        check("six covers", grid.getChildCount() == 6);
        for (int i = 0; i < grid.getChildCount(); i++) {
            View child = grid.getChildAt(i);
            check("row fits", child.getBottom() <= grid.getHeight());
            View cover = child.findViewById(id("bookshelf_cell_cover")),
                 img = child.findViewById(id("iv_thumbnail")),
                 button = child.findViewById(id("download_start"));
            View title = child.findViewById(id("tv_book_title")),
                 pct = child.findViewById(id("bookshelf_cell_reading")),
                 bar = child.findViewById(id("progress_book_reading"));
            check("bounds " + i + " " + cover + " " + img + " " + bar + " " + title + " " + pct,
                    cover.getHeight() == img.getHeight() && cover.getWidth() == img.getWidth()
                            && bar.getBottom() <= title.getTop() && title.getBottom() <= pct.getTop());
            if (button.getVisibility() == View.VISIBLE)
                check("download centered",
                        Math.abs(button.getTop() + button.getBottom() - cover.getBottom() - cover.getTop())
                                        <= 1
                                && Math.abs(button.getLeft() + button.getRight() - cover.getLeft()
                                           - cover.getRight())
                                        <= 1);
        }
        ViewGroup cell = (ViewGroup) grid.getChildAt(0);
        Log.i(tag, "cell " + cell + " inner=" + cell.getChildAt(0));
        for (String name :
                "bookshelf_cell_cover iv_thumbnail tv_book_title bookshelf_cell_reading download_start"
                        .split(" "))
            Log.i(tag, name + " " + cell.findViewById(id(name)));
    }

    @Override
    public void onStart() {
        try {
            ActivityMonitor m = addMonitor(app + ".user.LoginActivity", null, false);
            getTargetContext().startActivity(
                    new Intent()
                            .setClassName(app, app + ".SplashActivity")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
            screen = waitForMonitorWithTimeout(m, 120000);
            if (screen == null)
                throw new Exception("No activity");
            SystemClock.sleep(1900);
            runOnMainSync(() -> {
                try {
                    runExtras();
                    switchTab(true);
                    applyShelf();
                    find("layout_empty").setVisibility(View.GONE);
                    tryAdapter(false, false);
                    tryAdapter(true, false);

                } catch (Throwable e) {
                    report("shelf", e);
                }
            });
            screenTests();
            runOnMainSync(() -> tryAdapter(false, true));
            SystemClock.sleep(3000);
            runOnMainSync(() -> {
                try {
                    ViewGroup rows = (ViewGroup) find("rv_book_shelf");
                    int count = rows.getChildCount();
                    Log.i(tag, "list count " + count);
                    check("attached shelf", count == 6);
                    rows.getChildAt(0).findViewById(id("rv_select")).performClick();
                } catch (Throwable e) {
                    report("shelf selection", e);
                }
            });
            capture("layout_list");
            runOnMainSync(() -> tryAdapter(true, true));
            SystemClock.sleep(2500);
            runOnMainSync(() -> {
                try {
                    sample();
                } catch (Throwable e) {
                    report("cover fixture", e);
                }
            });
            SystemClock.sleep(1900);
            capture("layout_grid");
            runOnMainSync(() -> {
                try {
                    inspect();
                } catch (Throwable t) {
                    report("measure", t);
                }
            });
            SystemClock.sleep(1000);
            Log.i(tag, "done");
        } catch (Throwable e) {
            report("test", e);
        }
        Bundle result = new Bundle();
        result.putInt("failures", failures);
        finish(failures == 0 ? Activity.RESULT_OK : Activity.RESULT_CANCELED, result);
    }
}
