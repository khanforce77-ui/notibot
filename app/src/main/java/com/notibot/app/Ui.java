package com.notibot.app;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** The few building blocks every screen is made of. */
class Ui {
    static final int BLUE = 0xFF1583C4, INK = 0xFF12222D, GREY = 0xFF566874, WHITE = 0xFFFFFFFF;
    static final int GREEN = 0xFF1B8A4B, AMBER = 0xFF9A5B00, PALE = 0xFFE3F1FA, LINE = 0xFFD9E4EB;

    final Activity a;
    final LinearLayout root;

    /** Starts a new page and shows it. */
    Ui(Activity a, Runnable back) {
        this.a = a;
        ScrollView scroll = new ScrollView(a);
        // Android 15+ draws apps edge to edge; keep content clear of the system bars.
        scroll.setFitsSystemWindows(true);
        scroll.setFillViewport(true);
        root = column();
        root.setPadding(dp(20), dp(back == null ? 24 : 8), dp(20), dp(24));
        scroll.addView(root);
        if (back != null) {
            ImageView b = icon(R.drawable.ic_back, INK);
            b.setPadding(dp(12), dp(12), dp(12), dp(12));
            b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22000000), null, null));
            b.setContentDescription("Back");
            b.setOnClickListener(v -> back.run());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(48), dp(48));
            lp.leftMargin = -dp(12);
            root.addView(b, lp);
        }
        a.setContentView(scroll);
    }

    LinearLayout column() {
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    TextView text(LinearLayout to, String s, int size, int color, int top) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setLineSpacing(0, 1.15f);
        to.addView(t, row(top));
        return t;
    }

    TextView title(String s) {
        TextView t = text(root, s, 26, INK, 8);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        if (android.os.Build.VERSION.SDK_INT >= 28) t.setAccessibilityHeading(true);
        return t;
    }

    TextView bold(LinearLayout to, String s, int size, int color, int top) {
        TextView t = text(to, s, size, color, top);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    LinearLayout card(int top) {
        LinearLayout c = column();
        c.setPadding(dp(18), dp(16), dp(18), dp(16));
        c.setBackground(shape(WHITE, 16, LINE));
        root.addView(c, row(top));
        return c;
    }

    /** A card that works as one big button. */
    View choice(int iconRes, String title, String detail, Runnable click) {
        LinearLayout c = card(14);
        c.setOrientation(LinearLayout.HORIZONTAL);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setPadding(dp(18), dp(22), dp(18), dp(22));
        c.setBackground(ripple(shape(WHITE, 16, LINE)));
        c.setOnClickListener(v -> click.run());
        c.addView(badge(iconRes, BLUE, 52));
        LinearLayout words = column();
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.leftMargin = dp(16);
        c.addView(words, lp);
        bold(words, title, 18, INK, 0);
        text(words, detail, 15, GREY, 4);
        return c;
    }

    /** A white icon in a coloured circle. */
    View badge(int iconRes, int color, int size) {
        FrameLayout f = new FrameLayout(a);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        f.setBackground(g);
        f.addView(icon(iconRes, WHITE),
                new FrameLayout.LayoutParams(dp(size / 2), dp(size / 2), Gravity.CENTER));
        f.setLayoutParams(new LinearLayout.LayoutParams(dp(size), dp(size)));
        return f;
    }

    ImageView icon(int res, int color) {
        ImageView i = new ImageView(a);
        i.setImageResource(res);
        i.setImageTintList(ColorStateList.valueOf(color));
        return i;
    }

    Button primary(LinearLayout to, String s, int top, Runnable click) {
        return button(to, s, top, click, WHITE, ripple(shape(BLUE, 14, 0)));
    }

    Button secondary(LinearLayout to, String s, int top, Runnable click) {
        return button(to, s, top, click, BLUE, ripple(shape(PALE, 14, 0)));
    }

    Button link(LinearLayout to, String s, int top, Runnable click) {
        return button(to, s, top, click, GREY, ripple(shape(0, 14, 0)));
    }

    private Button button(LinearLayout to, String s, int top, Runnable click, int color, Drawable bg) {
        Button b = new Button(a);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setTextColor(color);
        b.setBackground(bg);
        b.setStateListAnimator(null);
        b.setMinHeight(dp(52));
        b.setOnClickListener(v -> click.run());
        to.addView(b, row(top));
        return b;
    }

    void enable(Button b, boolean on) {
        b.setEnabled(on);
        b.setAlpha(on ? 1f : 0.45f);
    }

    /** Pushes whatever comes next to the bottom of the screen. */
    void fill() {
        root.addView(new View(a), new LinearLayout.LayoutParams(-1, 0, 1));
    }

    LinearLayout.LayoutParams row(int top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(top);
        return lp;
    }

    GradientDrawable shape(int color, int radius, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radius));
        if (stroke != 0) g.setStroke(dp(1), stroke);
        return g;
    }

    private Drawable ripple(GradientDrawable g) {
        return new RippleDrawable(ColorStateList.valueOf(0x22000000), g, shape(WHITE, 14, 0));
    }

    int dp(int v) {
        return Math.round(v * a.getResources().getDisplayMetrics().density);
    }
}
