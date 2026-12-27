package io.github.p5rrecomp;

import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.animation.DecelerateInterpolator;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** Extra P5-style screen for mods and cheats. The launcher rows and the Mods dialog stay as they are. */
final class PhantomMenu {
    private static final int TAB_MODS = 0, TAB_CHEATS = 1, TAB_LINKS = 2;
    private static final String[] CHEATS = {"NX_CHEAT_CONFIDANT", "NX_CHEAT_SOCIAL", "NX_CHEAT_EXP",
            "NX_CHEAT_MONEY"};

    private static PhantomMenu current;

    /** What the controller can do on one row; unused actions are null. */
    private static final class Row {
        P5Views.AngledRowLayout view;
        P5Views.SegmentedControl seg;
        Runnable up, down;
    }

    private final Launcher act;
    private final Dialog dialog;
    private final LinearLayout list;
    private final ScrollView scroll;
    private final P5Views.SubTabBar tabs;
    private final P5Views.SlashButton importButton;
    private final TextView hint;
    private final List<Row> rows = new ArrayList<Row>();
    private int tab = TAB_MODS;
    private int focus = 0;

    static void show(Launcher act) {
        if (!act.hasAccess()) { act.askAccess(); return; }
        if (current != null) return;
        current = new PhantomMenu(act);
        current.open();
    }

    static boolean refreshIfOpen() {
        if (current == null) return false;
        current.render();
        return true;
    }

    private PhantomMenu(final Launcher act) {
        this.act = act;
        P5Theme.initFonts(act);
        dialog = new Dialog(act, android.R.style.Theme_Black_NoTitleBar_Fullscreen);

        LinearLayout root = new Backdrop(act);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(act.dp(28), act.dp(14), act.dp(28), act.dp(12));

        LinearLayout header = new LinearLayout(act);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(act);
        title.setText(act.t("MENÚ PHANTOM", "PHANTOM MENU"));
        title.setTypeface(P5Theme.posterDisplay());
        title.setTextSize(30);
        title.setTextColor(P5Theme.INK_BLACK);
        title.setBackgroundColor(P5Theme.PAPER_WHITE);
        title.setPadding(act.dp(14), 0, act.dp(14), 0);
        title.setRotation(-3f);
        header.addView(title);
        header.addView(new View(act), new LinearLayout.LayoutParams(0, 1, 1f));
        tabs = new P5Views.SubTabBar(act, new String[] {"MODS", act.t("TRUCOS", "CHEATS"), "LINKS"}, TAB_MODS,
                new P5Views.SubTabBar.OnSubTabListener() {
                    @Override
                    public void onPick(int index) { pickTab(index); }
                });
        header.addView(tabs, new LinearLayout.LayoutParams(act.dp(320), ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(header);

        list = new LinearLayout(act);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, act.dp(8), 0, act.dp(8));
        scroll = new ScrollView(act);
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout footer = new LinearLayout(act);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        hint = label("", 11.5f, P5Theme.MUTED_TEXT);
        footer.addView(hint, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        importButton = button(act.t("IMPORTAR ZIP", "IMPORT ZIP"), false, new Runnable() {
            @Override
            public void run() { act.pick(Launcher.PICK_MOD, "*/*", false); }
        });
        footer.addView(importButton);
        footer.addView(button(act.t("CERRAR", "CLOSE"), true, new Runnable() {
            @Override
            public void run() { dialog.dismiss(); }
        }));
        root.addView(footer);

        dialog.setContentView(root);
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface d) { current = null; }
        });
        dialog.setOnKeyListener(new DialogInterface.OnKeyListener() {
            @Override
            public boolean onKey(DialogInterface d, int code, KeyEvent e) { return key(code, e); }
        });
    }

    private void open() {
        render();
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        list.setTranslationX(-act.dp(60));
        list.setAlpha(0f);
        list.animate().translationX(0f).alpha(1f).setDuration(220)
                .setInterpolator(new DecelerateInterpolator()).start();
    }

    private void pickTab(int index) {
        if (index == tab) return;
        tab = index;
        focus = 0;
        tabs.setSelected(index);
        render();
        scroll.scrollTo(0, 0);
    }

    private void render() {
        list.removeAllViews();
        rows.clear();
        if (tab == TAB_MODS) renderMods();
        else if (tab == TAB_CHEATS) renderCheats();
        else renderLinks();
        importButton.setVisibility(tab == TAB_MODS ? View.VISIBLE : View.GONE);
        hint.setText(tab == TAB_MODS
                ? act.t("Gana el mod de abajo · se aplica al iniciar el juego · X/Y mueve · L1/R1 pestaña",
                        "Lower mod wins · applies at next game start · X/Y move · L1/R1 tab")
                : tab == TAB_LINKS
                ? act.t("De tu última partida · solo versión 1.0.0 · L1/R1 pestaña",
                        "From your last play · game version 1.0.0 only · L1/R1 tab")
                : act.t("Solo para la versión 1.0.0 del juego · L1/R1 pestaña",
                        "For game version 1.0.0 only · L1/R1 tab"));
        focus = Math.max(0, Math.min(focus, rows.size() - 1));
        if (P5Views.isControllerModeActive()) highlight();
    }

    private void renderMods() {
        final List<ModManager.Mod> mods = ModManager.scan();
        if (mods.isEmpty()) {
            list.addView(label(act.t("Aún no hay mods. Importa un ZIP.", "No mods yet. Import a ZIP."),
                    14, P5Theme.PAPER_WHITE));
        }
        for (int i = 0; i < mods.size(); i++) {
            final ModManager.Mod m = mods.get(i);
            StringBuilder note = new StringBuilder("#" + (i + 1));
            if (!m.usable) {
                note.append(act.t(" · Ignorado: falta romfs, exefs o CPK", " · Ignored: no romfs, exefs or CPK folder"));
            }
            for (Map.Entry<String, Integer> e : m.lost.entrySet()) {
                note.append(" · ⚠ ").append(e.getValue())
                        .append(act.t(" archivo(s) reemplazado(s) por ", " file(s) overridden by ")).append(e.getKey());
            }
            final Row row = addRow(m.name, note.toString(), new String[] {"OFF", "ON"}, m.on ? 1 : 0,
                    new P5Views.SegmentedControl.OnPickListener() {
                        @Override
                        public void onPick(int index) {
                            if ((index == 1) != m.on) ModManager.toggle(act, m);
                            renderLater();
                        }
                    });
            row.up = mover(mods, i, i - 1);
            row.down = mover(mods, i, i + 1);
            row.view.addView(button("▲", false, row.up));
            row.view.addView(button("▼", false, row.down));
        }
    }

    private Runnable mover(final List<ModManager.Mod> mods, final int from, final int to) {
        return new Runnable() {
            @Override
            public void run() {
                if (to < 0 || to >= mods.size()) return;
                Collections.swap(mods, from, to);
                ModManager.writeOrder(act, mods);
                focus = to;
                render();
            }
        };
    }

    private void renderCheats() {
        for (String key : CHEATS) {
            final Launcher.Option o = act.findOption(key);
            if (o == null) continue;
            addRow(act.t(o.es, o.en), act.t(o.descEs, o.descEn), act.labelsOf(o), o.pick,
                    new P5Views.SegmentedControl.OnPickListener() {
                        @Override
                        public void onPick(int index) {
                            o.pick = index;
                            act.save();
                            act.syncOptionViews();
                        }
                    });
        }
    }

    private void renderLinks() {
        List<Confidants.Entry> links = Confidants.read(act);
        if (links.isEmpty()) {
            list.addView(label(act.t("Aún no hay datos. Carga una partida primero.",
                    "Nothing yet. Load a save in the game first."), 14, P5Theme.PAPER_WHITE));
        }
        for (Confidants.Entry e : links) {
            P5Views.AngledRowLayout view = new P5Views.AngledRowLayout(act);
            TextView name = label(e.name, 16, P5Theme.PAPER_WHITE);
            name.setTypeface(P5Theme.condensedBold());
            view.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            view.addView(label(e.progress, 13, P5Theme.PAPER_WHITE));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = act.dp(6);
            list.addView(view, lp);
        }
    }

    // Rebuilding inside a control's own callback would detach it mid-event.
    private void renderLater() {
        list.post(new Runnable() {
            @Override
            public void run() { render(); }
        });
    }

    private Row addRow(String name, String note, String[] labels, int pick,
                       P5Views.SegmentedControl.OnPickListener listener) {
        Row row = new Row();
        row.view = new P5Views.AngledRowLayout(act);
        LinearLayout text = new LinearLayout(act);
        text.setOrientation(LinearLayout.VERTICAL);
        text.setPadding(act.dp(4), 0, act.dp(10), 0);
        TextView title = label(name, 16, P5Theme.PAPER_WHITE);
        title.setTypeface(P5Theme.condensedBold());
        text.addView(title);
        text.addView(label(note, 11.5f, P5Theme.MUTED_TEXT));
        row.view.addView(text, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.seg = new P5Views.SegmentedControl(act, labels, pick, "OFF".equals(labels[0]) && labels.length == 2,
                listener);
        row.view.addView(row.seg, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, act.dp(36)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = act.dp(6);
        list.addView(row.view, lp);
        rows.add(row);
        return row;
    }

    private TextView label(String value, float size, int color) {
        TextView view = new TextView(act);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    private P5Views.SlashButton button(String text, boolean primary, final Runnable action) {
        P5Views.SlashButton b = new P5Views.SlashButton(act, text, primary, 38);
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { action.run(); }
        });
        return b;
    }

    private void highlight() {
        for (int i = 0; i < rows.size(); i++) {
            rows.get(i).view.setControllerFocused(i == focus);
            rows.get(i).seg.setControllerFocused(i == focus);
        }
    }

    private boolean key(int code, KeyEvent e) {
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (P5Views.isBackKey(code)) {
            if (!down) dialog.dismiss();
            return true;
        }
        if (code == KeyEvent.KEYCODE_BUTTON_L1 || code == KeyEvent.KEYCODE_BUTTON_R1) {
            if (down) {
                int step = code == KeyEvent.KEYCODE_BUTTON_L1 ? -1 : 1;
                pickTab(Math.max(TAB_MODS, Math.min(TAB_LINKS, tab + step)));
            }
            return true;
        }
        boolean vertical = code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN;
        boolean horizontal = code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT;
        boolean move = code == KeyEvent.KEYCODE_BUTTON_X || code == KeyEvent.KEYCODE_BUTTON_Y;
        if (!vertical && !horizontal && !move && !P5Views.isConfirmKey(code)) return false;
        if (down && tab == TAB_LINKS && vertical) {
            scroll.smoothScrollBy(0, act.dp(code == KeyEvent.KEYCODE_DPAD_UP ? -80 : 80));
        }
        if (!down || rows.isEmpty()) return true;
        Row row = rows.get(focus);
        if (vertical) {
            focus = Math.max(0, Math.min(rows.size() - 1, focus + (code == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1)));
            View v = rows.get(focus).view;
            scroll.smoothScrollTo(0, Math.max(0, v.getTop() - scroll.getHeight() / 3));
        } else if (horizontal) {
            row.seg.step(code == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1);
        } else if (move) {
            Runnable action = code == KeyEvent.KEYCODE_BUTTON_X ? row.up : row.down;
            if (action != null) action.run();
        } else {
            row.seg.cycle();
        }
        highlight();
        return true;
    }

    /** Black page with slanted red slabs behind the content. */
    private static final class Backdrop extends LinearLayout {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        Backdrop(Context c) {
            super(c);
            setWillNotDraw(false);
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            c.drawColor(P5Theme.INK_BLACK);
            slab(c, P5Theme.P5_DEEP_RED, w * 0.55f, 0, w, 0, w, h, w * 0.72f, h);
            slab(c, P5Theme.P5_RED, 0, 0, w * 0.46f, 0, w * 0.40f, h * 0.22f, 0, h * 0.30f);
            slab(c, P5Theme.PAPER_WHITE, w * 0.53f, 0, w * 0.55f, 0, w * 0.72f, h, w * 0.71f, h);
        }

        private void slab(Canvas c, int color, float... p) {
            path.reset();
            path.moveTo(p[0], p[1]);
            for (int i = 2; i < p.length; i += 2) path.lineTo(p[i], p[i + 1]);
            path.close();
            paint.setColor(color);
            c.drawPath(path, paint);
        }
    }
}
