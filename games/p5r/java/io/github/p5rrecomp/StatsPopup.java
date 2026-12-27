package io.github.p5rrecomp;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Centered pop-up with Confidant and social stat progress, opened in game by its own button combo. */
public final class StatsPopup {
    private static final int TAB_LINKS = 0, TAB_STATS = 1;
    private static StatsPopup current;
    private static int lastTab = TAB_LINKS;

    private final Activity act;
    private final Dialog dialog;
    private final boolean spanish;
    private final int[] combo;
    private final Set<Integer> held = new HashSet<Integer>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<TextView> rows = new ArrayList<TextView>();
    private final TextView[] tabViews = new TextView[2];
    private Panel panel;
    private LinearLayout list, detail;
    private ScrollView scroll;
    private TextView sortButton;
    private int tab = lastTab, selected = 0;
    private boolean readyFirst = false;
    private String shown = "";

    /** Called from native code (and the Quick Menu): opens the pop-up, or closes it if it is open. */
    public static void toggle(final Activity act, final String dataRoot) {
        if (act == null || act.isFinishing()) return;
        act.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (current != null) {
                    current.dialog.dismiss();
                    return;
                }
                try {
                    current = new StatsPopup(act);
                    current.open();
                } catch (Throwable t) {
                    current = null;
                    Log.e("P5R-STATS", "show failed", t);
                }
            }
        });
    }

    private StatsPopup(Activity act) {
        this.act = act;
        P5Theme.initFonts(act);
        java.util.Map<String, String> config = Launcher.readConfig(new File(Launcher.dataDir(), "config.txt"));
        String lang = config.get("language");
        if (lang == null) lang = "";
        lang = lang.toLowerCase(java.util.Locale.ROOT);
        spanish = lang.startsWith("es") || (!lang.startsWith("en")
                && java.util.Locale.getDefault().getLanguage().startsWith("es"));
        combo = GamepadRemapper.parseShortcut(config.get(GamepadRemapper.KEY_SHORTCUT_STATS),
                GamepadRemapper.DEFAULT_STATS);
        dialog = new Dialog(act, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen) {
            @Override
            public boolean dispatchKeyEvent(KeyEvent e) {
                return key(e) || super.dispatchKeyEvent(e);
            }
        };
    }

    private String t(String es, String en) {
        return spanish ? es : en;
    }

    private int dp(float v) {
        return P5Theme.dpx(act, v);
    }

    private void open() {
        FrameLayout root = new FrameLayout(act);
        root.setBackgroundColor(Color.argb(150, 0, 0, 0));
        root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { dialog.dismiss(); }
        });

        panel = new Panel(act);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setClickable(true);
        panel.setPadding(dp(22), dp(10), dp(22), dp(10));

        LinearLayout header = new LinearLayout(act);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text(t("ESTADO PHANTOM", "PHANTOM STATS"), 28, P5Theme.INK_BLACK);
        title.setBackgroundColor(P5Theme.PAPER_WHITE);
        title.setPadding(dp(12), 0, dp(12), 0);
        title.setRotation(-3f);
        header.addView(title);
        header.addView(new View(act), new LinearLayout.LayoutParams(0, 1, 1f));
        tabViews[TAB_LINKS] = chip(t("CONFIDENTES", "CONFIDANTS"), new Runnable() {
            @Override
            public void run() { pickTab(TAB_LINKS); }
        });
        tabViews[TAB_STATS] = chip(t("PERFIL SOCIAL", "SOCIAL STATS"), new Runnable() {
            @Override
            public void run() { pickTab(TAB_STATS); }
        });
        header.addView(tabViews[TAB_LINKS]);
        header.addView(tabViews[TAB_STATS]);
        panel.addView(header);

        LinearLayout body = new LinearLayout(act);
        list = new LinearLayout(act);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll = new ScrollView(act);
        scroll.addView(list);
        LinearLayout.LayoutParams left = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.4f);
        left.topMargin = dp(10);
        left.rightMargin = dp(14);
        body.addView(scroll, left);
        detail = new LinearLayout(act);
        detail.setGravity(Gravity.CENTER);
        body.addView(detail, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.6f));
        panel.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout footer = new LinearLayout(act);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        footer.addView(text(t("▲▼ elegir · L1/R1 pestaña · B cerrar", "▲▼ pick · L1/R1 tab · B close"),
                13, P5Theme.MUTED_TEXT), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        sortButton = chip("", new Runnable() {
            @Override
            public void run() { flipSort(); }
        });
        footer.addView(sortButton);
        footer.addView(chip(t("CERRAR", "CLOSE"), new Runnable() {
            @Override
            public void run() { dialog.dismiss(); }
        }));
        panel.addView(footer);

        int w = act.getResources().getDisplayMetrics().widthPixels;
        int h = act.getResources().getDisplayMetrics().heightPixels;
        root.addView(panel, new FrameLayout.LayoutParams(
                Math.min(dp(720), w * 86 / 100), Math.min(dp(420), h * 92 / 100), Gravity.CENTER));
        dialog.setContentView(root);
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface d) {
                current = null;
                lastTab = tab;
                handler.removeCallbacksAndMessages(null);
                try {
                    QuickMenuOverlay.notifyClosed();
                } catch (Throwable ignored) {
                }
            }
        });
        // Not focusable while showing, so the system bars stay hidden.
        Window window = dialog.getWindow();
        if (window != null) window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        render();
        dialog.show();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            QuickMenuOverlay.applyImmersive(window);
            window.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        }
        panel.setScaleX(0.8f);
        panel.setScaleY(0.8f);
        panel.setRotation(-4f);
        panel.setAlpha(0f);
        panel.animate().scaleX(1f).scaleY(1f).rotation(0f).alpha(1f).setDuration(260)
                .setInterpolator(new OvershootInterpolator(1.4f)).start();
        handler.postDelayed(refresh, 1000);
    }

    // The game rewrites the files as the numbers change.
    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            if (!snapshot().equals(shown)) render();
            handler.postDelayed(this, 1000);
        }
    };

    private String snapshot() {
        StringBuilder sb = new StringBuilder();
        for (String name : new String[] {"confidants.txt", "social.txt"}) {
            try {
                sb.append(new String(Files.readAllBytes(new File(Launcher.dataDir(), name).toPath()),
                        StandardCharsets.UTF_8));
            } catch (Exception ignored) {
            }
        }
        return sb.toString();
    }

    private List<Confidants.Entry> links() {
        List<Confidants.Entry> out = Confidants.read(t("MÁX", "MAX"), t("Historia", "Story"),
                t("¡LISTO!", "READY!"), t("faltan", "to go"));
        if (readyFirst) {
            // Ready first, then the closest to ready; story and maxed ones last.
            Collections.sort(out, new Comparator<Confidants.Entry>() {
                private int weight(Confidants.Entry e) {
                    return e.rank >= 10 || e.need == 0 ? Integer.MAX_VALUE : Math.max(0, e.need - e.points);
                }

                @Override
                public int compare(Confidants.Entry a, Confidants.Entry b) {
                    int x = weight(a), y = weight(b);
                    return x < y ? -1 : x > y ? 1 : 0;
                }
            });
        }
        return out;
    }

    private void pickTab(int index) {
        if (index == tab) return;
        tab = index;
        selected = 0;
        render();
        scroll.scrollTo(0, 0);
        list.setTranslationX(-dp(50));
        list.animate().translationX(0f).setDuration(180).setInterpolator(new DecelerateInterpolator()).start();
    }

    private void flipSort() {
        readyFirst = !readyFirst;
        selected = 0;
        render();
        scroll.scrollTo(0, 0);
    }

    private void render() {
        shown = snapshot();
        for (int i = 0; i < tabViews.length; i++) paint(tabViews[i], i == tab);
        sortButton.setVisibility(tab == TAB_LINKS ? View.VISIBLE : View.GONE);
        sortButton.setText(readyFirst ? t("Y  ORDEN: LISTOS", "Y  SORT: READY")
                : t("Y  ORDEN: JUEGO", "Y  SORT: GAME"));
        list.removeAllViews();
        rows.clear();
        if (tab == TAB_LINKS) {
            for (Confidants.Entry e : links()) {
                boolean ready = e.rank < 10 && e.need > 0 && e.points >= e.need;
                addRow((ready ? "★ " : "") + e.person, String.valueOf(e.rank));
            }
        } else {
            for (Confidants.Stat s : Confidants.social()) addRow(s.name, String.valueOf(s.level));
        }
        selected = Math.max(0, Math.min(selected, rows.size() - 1));
        select(selected, false);
    }

    private void addRow(String name, String rank) {
        final int index = rows.size();
        TextView row = text(name + "   " + rank, 22, P5Theme.PAPER_WHITE);
        row.setPadding(dp(12), dp(5), dp(8), dp(5));
        row.setSingleLine(true);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                P5Feedback.tick(act);
                select(index, true);
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(3);
        list.addView(row, lp);
        rows.add(row);
    }

    private void select(int index, boolean animate) {
        selected = index;
        for (int i = 0; i < rows.size(); i++) paint(rows.get(i), i == index);
        detail.removeAllViews();
        if (rows.isEmpty()) {
            detail.addView(text(t("Aún no hay datos.\nCarga una partida y espera un momento.",
                    "Nothing yet.\nLoad a save and wait a moment."), 20, P5Theme.PAPER_WHITE));
            return;
        }
        if (tab == TAB_LINKS) showLink(links(), animate);
        else showStat(Confidants.social(), animate);
    }

    private void showLink(List<Confidants.Entry> all, boolean animate) {
        if (selected >= all.size()) return;
        Confidants.Entry e = all.get(selected);
        LinearLayout card = column();
        card.addView(text(e.arcanaName.toUpperCase(java.util.Locale.ROOT), 20, P5Theme.P5_RED));
        card.addView(text(e.person, 40, P5Theme.PAPER_WHITE));
        card.addView(text("RANK " + e.rank, 54, P5Theme.PAPER_WHITE));
        card.addView(text(stars(e.rank, 10), 24, P5Theme.P5_RED));
        boolean counted = e.rank < 10 && e.need > 0;
        String line;
        if (e.rank >= 10) line = t("VÍNCULO AL MÁXIMO", "BOND MAXED");
        else if (e.need == 0) line = t("Avanza con la historia", "Advances with the story");
        else if (e.points >= e.need) line = t("¡LISTO PARA SUBIR!", "READY TO RANK UP!");
        else line = (e.need - e.points) + " " + t("puntos para subir", "points to go");
        if (counted) addBar(card, e.points / (float) e.need, animate);
        card.addView(text(line, 24, P5Theme.PAPER_WHITE));
        if (counted) card.addView(text(e.points + " / " + e.need + " pts", 18, P5Theme.MUTED_TEXT));
        detail.addView(card);
        if (animate) pop(card);
    }

    private void showStat(List<Confidants.Stat> all, boolean animate) {
        if (selected >= all.size()) return;
        Confidants.Stat s = all.get(selected);
        int[] levels = new int[all.size()];
        for (int i = 0; i < levels.length; i++) levels[i] = all.get(i).level;
        Star chart = new Star(act, levels, selected, new Star.OnPick() {
            @Override
            public void onPick(int i) { select(i, true); }
        });
        detail.addView(chart, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        LinearLayout card = column();
        card.addView(text(s.name.toUpperCase(java.util.Locale.ROOT), 20, P5Theme.P5_RED));
        card.addView(text(s.title, 32, P5Theme.PAPER_WHITE));
        card.addView(text(stars(s.level, 5), 28, P5Theme.P5_RED));
        if (s.need > 0) {
            addBar(card, s.have / (float) s.need, animate);
            card.addView(text((s.need - s.have) + " " + t("puntos para subir", "points to go"),
                    22, P5Theme.PAPER_WHITE));
            card.addView(text(s.have + " / " + s.need + " pts", 18, P5Theme.MUTED_TEXT));
        } else {
            card.addView(text("MAX", 30, P5Theme.PAPER_WHITE));
        }
        detail.addView(card, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (animate) pop(card);
    }

    private static String stars(int filled, int total) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < total; i++) sb.append(i < filled ? '★' : '☆');
        return sb.toString();
    }

    private void addBar(LinearLayout card, float fraction, boolean animate) {
        final Bar bar = new Bar(act);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(230), dp(18));
        lp.topMargin = dp(6);
        lp.bottomMargin = dp(4);
        card.addView(bar, lp);
        float end = Math.max(0f, Math.min(1f, fraction));
        if (!animate) {
            bar.set(end);
            return;
        }
        ValueAnimator a = ValueAnimator.ofFloat(0f, end);
        a.setDuration(420);
        a.setInterpolator(new DecelerateInterpolator());
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator v) { bar.set((Float) v.getAnimatedValue()); }
        });
        a.start();
    }

    private void pop(View v) {
        v.setTranslationX(dp(30));
        v.setAlpha(0f);
        v.animate().translationX(0f).alpha(1f).setDuration(180).start();
    }

    private LinearLayout column() {
        LinearLayout c = new LinearLayout(act);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        return c;
    }

    private TextView text(String value, float size, int color) {
        TextView v = new TextView(act);
        v.setText(value);
        v.setTextSize(size);
        v.setTextColor(color);
        v.setTypeface(P5Theme.posterDisplay());
        v.setLetterSpacing(0.04f);
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }

    private TextView chip(String value, final Runnable action) {
        TextView v = text(value, 17, P5Theme.PAPER_WHITE);
        v.setPadding(dp(14), dp(5), dp(14), dp(5));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(8);
        v.setLayoutParams(lp);
        v.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                P5Feedback.tab(act);
                action.run();
            }
        });
        paint(v, false);
        return v;
    }

    private void paint(TextView v, boolean on) {
        v.setBackgroundColor(on ? P5Theme.P5_RED : Color.rgb(34, 34, 44));
    }

    private boolean key(KeyEvent e) {
        int code = e.getKeyCode();
        if (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN
                || code == KeyEvent.KEYCODE_VOLUME_MUTE) {
            return false;
        }
        if (e.getAction() == KeyEvent.ACTION_UP) {
            held.remove(code);
            if (P5Views.isBackKey(code)) dialog.dismiss();
            return true;
        }
        if (e.getAction() != KeyEvent.ACTION_DOWN) return true;
        held.add(code);
        // The opening combo closes the pop-up too.
        boolean closes = combo[0] > 0 && (combo[1] <= 0 ? code == combo[0]
                : (code == combo[0] && held.contains(combo[1])) || (code == combo[1] && held.contains(combo[0])));
        if (closes && e.getRepeatCount() == 0) {
            dialog.dismiss();
        } else if (code == KeyEvent.KEYCODE_BUTTON_L1 || code == KeyEvent.KEYCODE_BUTTON_R1) {
            P5Feedback.tab(act);
            pickTab(code == KeyEvent.KEYCODE_BUTTON_L1 ? TAB_LINKS : TAB_STATS);
        } else if (code == KeyEvent.KEYCODE_BUTTON_Y && tab == TAB_LINKS) {
            flipSort();
        } else if ((code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN) && !rows.isEmpty()) {
            int step = code == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1;
            P5Feedback.tick(act);
            select((selected + step + rows.size()) % rows.size(), true);
            View row = rows.get(selected);
            scroll.smoothScrollTo(0, Math.max(0, row.getTop() - scroll.getHeight() / 2));
        }
        return true;
    }

    /** Black slanted card with a red edge. */
    private static final class Panel extends LinearLayout {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        Panel(Context c) {
            super(c);
            setWillNotDraw(false);
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), s = P5Theme.dp(getContext(), 1f);
            shape(c, P5Theme.P5_RED, 0, 10 * s, w - 8 * s, 0, w, h - 8 * s, 10 * s, h);
            shape(c, P5Theme.INK_BLACK, 8 * s, 15 * s, w - 15 * s, 7 * s, w - 9 * s, h - 15 * s, 16 * s, h - 7 * s);
        }

        private void shape(Canvas c, int color, float... p) {
            path.reset();
            path.moveTo(p[0], p[1]);
            for (int i = 2; i < p.length; i += 2) path.lineTo(p[i], p[i + 1]);
            path.close();
            paint.setColor(color);
            c.drawPath(path, paint);
        }
    }

    private static final class Bar extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private float value;

        Bar(Context c) {
            super(c);
        }

        void set(float v) {
            value = v;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            slant(c, getWidth(), Color.rgb(52, 52, 64));
            if (value > 0f) slant(c, getWidth() * value, P5Theme.P5_RED);
        }

        private void slant(Canvas c, float end, int color) {
            float h = getHeight(), lean = h * 0.6f;
            path.reset();
            path.moveTo(Math.min(lean, end), 0);
            path.lineTo(end, 0);
            path.lineTo(Math.max(0, end - lean), h);
            path.lineTo(0, h);
            path.close();
            paint.setColor(color);
            c.drawPath(path, paint);
        }
    }

    /** Five-point chart of the social stat levels; tap a label to pick that stat. */
    private static final class Star extends View {
        interface OnPick {
            void onPick(int index);
        }

        private static final String[] SHORT = {"KNOW", "CHARM", "PROF", "GUTS", "KIND"};
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int[] levels;
        private final int selected;
        private final OnPick pick;

        Star(Context c, int[] levels, int selected, OnPick pick) {
            super(c);
            this.levels = levels;
            this.selected = selected;
            this.pick = pick;
        }

        private float[] point(int i, float radius) {
            double a = -Math.PI / 2 + i * 2 * Math.PI / levels.length;
            return new float[] {getWidth() / 2f + (float) Math.cos(a) * radius,
                    getHeight() / 2f + (float) Math.sin(a) * radius};
        }

        private float radius() {
            return Math.min(getWidth(), getHeight()) / 2f - P5Theme.dp(getContext(), 24f);
        }

        private Path ring(float radius, int[] by) {
            Path p = new Path();
            for (int i = 0; i < levels.length; i++) {
                float[] xy = point(i, by == null ? radius : radius * by[i] / 5f);
                if (i == 0) p.moveTo(xy[0], xy[1]);
                else p.lineTo(xy[0], xy[1]);
            }
            p.close();
            return p;
        }

        @Override
        protected void onDraw(Canvas c) {
            float r = radius(), s = P5Theme.dp(getContext(), 1f);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(s);
            paint.setColor(Color.argb(90, 246, 245, 240));
            for (int step = 1; step <= 5; step++) c.drawPath(ring(r * step / 5f, null), paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.argb(190, 228, 0, 18));
            c.drawPath(ring(r, levels), paint);
            paint.setTypeface(P5Theme.posterDisplay());
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(15 * s);
            for (int i = 0; i < levels.length; i++) {
                float[] xy = point(i, r + 13 * s);
                paint.setColor(i == selected ? P5Theme.P5_RED : P5Theme.PAPER_WHITE);
                c.drawText(i < SHORT.length ? SHORT[i] : "", xy[0], xy[1] + 5 * s, paint);
            }
        }

        @Override
        public boolean onTouchEvent(android.view.MotionEvent e) {
            if (e.getAction() != android.view.MotionEvent.ACTION_UP) return true;
            int best = 0;
            double near = Double.MAX_VALUE;
            for (int i = 0; i < levels.length; i++) {
                float[] xy = point(i, radius());
                double d = Math.hypot(e.getX() - xy[0], e.getY() - xy[1]);
                if (d < near) {
                    near = d;
                    best = i;
                }
            }
            pick.onPick(best);
            return true;
        }
    }
}
