package com.local.recorder;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.function.IntConsumer;

/** The look shared by the local apps: black pages, rounded cards, pill buttons and a bottom tab bar. */
abstract class Base extends Activity {
    static final int BG = Color.BLACK, CARD = 0xFF161616, CARD2 = 0xFF222222, LINE = 0xFF262626,
            FG = Color.WHITE, TEXT = 0xFFDEDEDE, DIM = 0xFF9A9A9A, HINT = 0xFF8E8E93, BAD = 0xFFFF6B6B,
            GOOD = 0xFF7FD8A8;

    float dp;
    int accent;
    final Handler main = new Handler(Looper.getMainLooper());
    FrameLayout root;
    ScrollView scroll;
    LinearLayout page, column, tabBar;
    int tab;
    Runnable back;   // set while a sub-screen is open

    abstract String[] tabs();

    abstract void show(int t);

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        dp = getResources().getDisplayMetrics().density;
        accent = getColor(android.R.color.system_accent1_200);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(0xFF0D0D0D);
        root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setFitsSystemWindows(true);
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(0, 0, 0, px(24));
        scroll.addView(page);
        column.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(column, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
        A11y.watch(this);
    }

    /** Call once the content above the tab bar is in place. */
    void buildTabs() {
        tabBar = new LinearLayout(this);
        tabBar.setBackgroundColor(0xFF0D0D0D);
        String[] names = tabs();
        for (int i = 0; i < names.length; i++) {
            final int at = i;
            LinearLayout t = new LinearLayout(this);
            t.setOrientation(LinearLayout.VERTICAL);
            t.setGravity(Gravity.CENTER);
            TextView l = text(names[i], 13, DIM);
            l.setGravity(Gravity.CENTER);
            t.addView(l);
            View u = new View(this);
            u.setBackground(round(accent, px(2)));
            LinearLayout.LayoutParams ul = new LinearLayout.LayoutParams(px(24), px(3));
            ul.topMargin = px(5);
            t.addView(u, ul);
            t.setOnClickListener(v -> {
                back = null;
                openTab(at);
            });
            t.setContentDescription(names[i]);
            t.setMinimumHeight(px(60));   // grows with large text instead of cutting the label
            t.setPadding(0, px(2), 0, px(4));
            tabBar.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        }
        column.addView(tabBar);
    }

    /** Marks the tab, clears the page and draws it. */
    void openTab(int t) {
        tab = t;
        for (int i = 0; i < tabBar.getChildCount(); i++) {
            LinearLayout c = (LinearLayout) tabBar.getChildAt(i);
            TextView l = (TextView) c.getChildAt(0);
            l.setTextColor(i == t ? FG : DIM);
            l.setTypeface(i == t ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            c.getChildAt(1).setVisibility(i == t ? View.VISIBLE : View.INVISIBLE);
            c.setSelected(i == t);
        }
        page.removeAllViews();
        scroll.scrollTo(0, 0);
        show(t);
    }

    @Override
    public void onBackPressed() {
        if (back != null) {
            Runnable r = back;
            back = null;
            r.run();
        } else super.onBackPressed();
    }

    // ---- building blocks ------------------------------------------------------------------------

    /** Right-to-left UI (Arabic, Urdu): arrows point the other way. */
    boolean rtl() {
        return getResources().getConfiguration().getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
    }

    int px(float v) {
        return Math.round(v * dp);
    }

    TextView text(String s, float size, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        return t;
    }

    GradientDrawable round(int color, float r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(r);
        return g;
    }

    GradientDrawable oval(int c) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(c);
        return g;
    }

    void clip(View v, float r) {
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline o) {
                o.setRoundRect(0, 0, view.getWidth(), view.getHeight(), r);
            }
        });
        v.setClipToOutline(true);
    }

    ImageView icon(int res, int color, int size) {
        ImageView i = new ImageView(this);
        i.setImageResource(res);
        i.setImageTintList(ColorStateList.valueOf(color));
        i.setLayoutParams(new LinearLayout.LayoutParams(px(size), px(size)));
        return i;
    }

    void title(String t, String sub) {
        TextView h = text(t, 30, FG);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        h.setPadding(px(20), px(20), px(20), 0);
        page.addView(h);
        if (sub != null) {
            TextView s = text(sub, 13, DIM);
            s.setPadding(px(20), px(2), px(20), 0);
            page.addView(s);
        }
    }

    /** A "‹ Back" link and a big title, for a screen opened from a list. */
    void subTitle(String backLabel, String t) {
        TextView b = text((rtl() ? "›  " : "‹  ") + backLabel, 16, accent);
        b.setPaddingRelative(px(16), px(16), px(16), 0);
        b.setOnClickListener(v -> onBackPressed());
        b.setMinHeight(px(48));
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setContentDescription(getString(R.string.back_to, backLabel));
        page.addView(b);
        TextView h = text(t, 28, FG);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        h.setAccessibilityHeading(true);
        h.setPadding(px(20), px(10), px(20), 0);
        page.addView(h);
    }

    void header(String s) {
        TextView h = text(s, 19, FG);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        h.setPadding(px(20), px(22), px(20), px(10));
        page.addView(h);
    }

    TextView note(String s) {
        TextView t = text(s, 13, HINT);
        t.setPadding(px(20), px(16), px(20), px(8));
        t.setLineSpacing(0, 1.25f);
        page.addView(t);
        return t;
    }

    TextView pill(String label, boolean filled, View.OnClickListener l) {
        TextView t = text(label, 15, filled ? Color.BLACK : FG);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(px(44));
        t.setPadding(px(20), 0, px(20), 0);
        t.setBackground(round(filled ? accent : CARD2, px(22)));
        t.setOnClickListener(l);
        return t;
    }

    LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(CARD, px(18)));
        c.setPadding(px(16), px(6), px(16), px(6));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(px(16), 0, px(16), 0);
        page.addView(c, lp);
        return c;
    }

    void divider(LinearLayout l) {
        View d = new View(this);
        d.setBackgroundColor(LINE);
        l.addView(d, new LinearLayout.LayoutParams(-1, 1));
    }

    /** A row with a title, a description and an arrow. */
    View row(String name, String desc, int iconRes, Runnable go) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(px(60));
        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.setPaddingRelative(0, px(10), px(10), px(10));
        tx.addView(text(name, 15, FG));
        if (desc != null && !desc.isEmpty()) {
            TextView d = text(desc, 12, DIM);
            d.setLineSpacing(0, 1.15f);
            tx.addView(d);
        }
        r.addView(tx, new LinearLayout.LayoutParams(0, -2, 1));
        if (iconRes != 0) r.addView(icon(iconRes, DIM, 20));
        else r.addView(text(rtl() ? "‹" : "›", 20, DIM));
        r.setContentDescription(name + (desc == null ? "" : ". " + desc));
        r.setOnClickListener(v -> go.run());
        return r;
    }

    /** Pill-shaped segmented control, like the one in Gallery. */
    View segmented(String[] labels, int sel, IntConsumer on) {
        // iOS-style segmented control: full width, equal segments, a raised grey "thumb" on the
        // selected one. Fixed height, so long labels can shrink a little (never below 11 sp).
        LinearLayout r = new LinearLayout(this);
        r.setPadding(px(16), px(12), px(16), px(4));
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setBackground(round(0xFF1C1C1E, px(10)));
        outer.setPadding(0, 0, 0, 0);
        // At large text sizes four segments don't fit one row without breaking words: use two rows.
        int perRow = labels.length > 3 && getResources().getConfiguration().fontScale > 1.3f ? 2 : labels.length;
        LinearLayout box = null;
        for (int i = 0; i < labels.length; i++) {
            final int at = i;
            if (i % perRow == 0) {
                box = new LinearLayout(this);
                outer.addView(box, new LinearLayout.LayoutParams(-1, -2));
            }
            boolean on1 = i == sel;
            TextView t = text(labels[i], 14, on1 ? FG : TEXT);
            t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            t.setGravity(Gravity.CENTER);
            t.setPadding(px(4), 0, px(4), 0);
            t.setMaxLines(2);   // at large text sizes a label wraps instead of being cut off
            t.setHyphenationFrequency(android.text.Layout.HYPHENATION_FREQUENCY_NONE);
            t.setAutoSizeTextTypeUniformWithConfiguration(11, 14, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
            if (on1) {
                // the thumb sits 2 dp inside the segment on every side, so the gap is even all round
                t.setBackground(new android.graphics.drawable.InsetDrawable(round(0xFF5A5A5E, px(8)), px(2)));
                t.setElevation(px(1));
            }
            t.setContentDescription(on1 ? getString(R.string.segment_selected, labels[i]) : labels[i]);
            t.setOnClickListener(v -> {
                if (at != sel) {
                    v.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
                    on.accept(at);
                }
            });
            t.setMinHeight(px(48));
            t.setSelected(on1);
            box.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
            if (i < labels.length - 1 && (i + 1) % perRow != 0) {
                // thin divider between two unselected segments, as on iOS
                View d = new View(this);
                d.setBackgroundColor(i == sel || i + 1 == sel ? 0x00000000 : 0xFF3A3A3C);
                LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(px(1), px(16));
                dl.gravity = Gravity.CENTER_VERTICAL;
                box.addView(d, dl);
            }
        }
        r.addView(outer, new LinearLayout.LayoutParams(-1, -2));
        page.addView(r);
        return r;
    }

    /** A card asking for a permission, with the reason. */
    void askAccess(String why, String perm, int req) {
        LinearLayout c = card();
        c.setPadding(px(18), px(18), px(18), px(18));
        TextView t = text(why, 15, TEXT);
        t.setLineSpacing(0, 1.2f);
        c.addView(t);
        TextView b = pill(getString(R.string.allow_access), true, v -> requestPermissions(new String[]{perm}, req));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = px(14);
        c.addView(b, lp);
    }

    LinearLayout hrow(int top) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(px(16), px(top), px(16), 0);
        page.addView(r);
        return r;
    }

    View gap(int w) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(px(w), 1));
        return v;
    }
}
