package io.github.p5rrecomp;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Draws and drives the Phantom Stats pop-up on a 1600 x 720 virtual canvas. Everything animated is worked out
 * from the time passed in, so the class has no timers of its own. All art is drawn here with plain shapes.
 */
final class PopupScene {
    static final float W = 1600f, H = 720f;

    static final int SFX_OPEN = 0, SFX_MOVE = 1, SFX_PICK = 2, SFX_TAB = 3, SFX_STAMP = 4, SFX_CLOSE = 5,
            SFX_DENY = 6, SFX_SNAP = 7;
    static final int KEY_UP = 0, KEY_DOWN = 1, KEY_LEFT = 2, KEY_RIGHT = 3, KEY_CONFIRM = 4, KEY_BACK = 5,
            KEY_SNAP = 6, KEY_SORT = 7, KEY_TAB_PREV = 8, KEY_TAB_NEXT = 9;
    static final int TAB_LINKS = 0, TAB_WHO = 1, TAB_STATS = 2, TAB_NEG = 3;
    private static final int TABS = 4;

    interface Host {
        void sfx(int id);

        /** The saved portrait for this Confidant, or null. */
        Bitmap portrait(String key);

        /** Take a portrait for this Confidant from the game screen behind the pop-up. */
        void snap(String key);

        boolean muted();

        void toggleMute();

        /** The closing animation has finished. */
        void closed();
    }

    private static final int INK = 0xFF0A0A0C, RED = 0xFFE40012, BLOOD = 0xFF8E000B, PAPER = 0xFFF6F5F0,
            YELLOW = 0xFFFFE600, DIM = 0xFF9A9AA4, SLATE = 0xFF24242C;

    // By the game's arcana number, which counts the Fool as 1.
    private static final String[] ROMAN = {"", "0", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X",
            "XI", "XII", "XIII", "XIV", "XV", "XVI", "XVII", "XVIII", "XIX", "XX"};
    private static final String[] MONTH_NAMES = {"", "JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG",
            "SEP", "OCT", "NOV", "DEC"};

    private static final float LIST_TOP = 134f, ROW = 66f, LIST_BOTTOM = 628f;

    private static final int HIT_TAB = 0, HIT_ROW = 1, HIT_DAY = 2, HIT_CARD = 3, HIT_STAT = 4, HIT_SNAP = 5,
            HIT_SORT = 6, HIT_MUTE = 7, HIT_CLOSE = 8, HIT_MOOD = 9;

    private static final class Hit {
        final RectF box;
        final int kind, arg;

        Hit(float l, float t, float r, float b, int kind, int arg) {
            box = new RectF(l, t, r, b);
            this.kind = kind;
            this.arg = arg;
        }
    }

    private final Host host;
    private final Typeface display, body;
    private final boolean spanish;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final List<Hit> hits = new ArrayList<Hit>();

    private List<Confidants.Entry> links = new ArrayList<Confidants.Entry>();
    private List<Confidants.Stat> stats = new ArrayList<Confidants.Stat>();
    private int today = -1, time = 0;

    private int tab = TAB_LINKS, selected = 0, stat = 0, whoOffset = 0, whoCard = 0, mood = 0;
    private boolean readyFirst = false;
    private long now, openAt, selectAt, tabAt = -10000, closeAt = -1, snapAt = -10000, toastAt = -10000, frameAt;
    private int tabDirection = 1, fromTab = 0;
    private boolean stamped = true;
    private String toast = "";
    private float scroll = 0f, scrollTarget = 0f;

    PopupScene(Host host, Typeface display, Typeface body, boolean spanish) {
        this.host = host;
        this.display = display;
        this.body = body;
        this.spanish = spanish;
    }

    private String t(String es, String en) {
        return spanish ? es : en;
    }

    // ------------------------------------------------------------------ state

    void open(long time, int startTab) {
        now = openAt = selectAt = frameAt = time;
        tab = startTab;
        stamped = false;
        host.sfx(SFX_OPEN);
    }

    int tab() {
        return tab;
    }

    boolean closing() {
        return closeAt >= 0;
    }

    void setData(List<Confidants.Entry> entries, List<Confidants.Stat> social, int day, int timeOfDay) {
        String keep = current() == null ? null : current().person;
        links = new ArrayList<Confidants.Entry>(entries);
        stats = social;
        today = day;
        time = timeOfDay;
        if (readyFirst) sortReady();
        selected = 0;
        for (int i = 0; i < links.size(); i++) if (links.get(i).person.equals(keep)) selected = i;
        stat = Math.max(0, Math.min(stat, stats.size() - 1));
    }

    static String portraitKey(String person) {
        return person.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    void toast(String text) {
        toast = text;
        toastAt = now;
    }

    /** A new portrait arrived: flash it in. */
    void portraitTaken(long at) {
        now = snapAt = at;
        host.sfx(SFX_SNAP);
        toast(t("Retrato guardado", "Portrait saved"));
    }

    private Confidants.Entry current() {
        return selected >= 0 && selected < links.size() ? links.get(selected) : null;
    }

    private static boolean ready(Confidants.Entry e) {
        return e.rank < 10 && e.need > 0 && e.points >= e.need;
    }

    private void sortReady() {
        Collections.sort(links, new Comparator<Confidants.Entry>() {
            private int weight(Confidants.Entry e) {
                return e.rank >= 10 || e.need == 0 ? Integer.MAX_VALUE : Math.max(0, e.need - e.points);
            }

            @Override
            public int compare(Confidants.Entry a, Confidants.Entry b) {
                int x = weight(a), y = weight(b);
                return x < y ? -1 : x > y ? 1 : a.arcana - b.arcana;
            }
        });
    }

    private void select(int index) {
        if (links.isEmpty()) return;
        selected = (index + links.size()) % links.size();
        selectAt = now;
        stamped = false;
        float top = selected * ROW, visible = LIST_BOTTOM - LIST_TOP;
        if (top - ROW < scrollTarget) scrollTarget = top - ROW;
        if (top + 2 * ROW > scrollTarget + visible) scrollTarget = top + 2 * ROW - visible;
        clampScroll();
    }

    private void clampScroll() {
        float max = Math.max(0f, links.size() * ROW - (LIST_BOTTOM - LIST_TOP));
        scrollTarget = Math.max(0f, Math.min(max, scrollTarget));
    }

    private void goTab(int next) {
        if (next == tab || closeAt >= 0) return;
        tabDirection = next > tab ? 1 : -1;
        fromTab = tab;
        tab = next;
        tabAt = now;
        selectAt = now + 130;
        stamped = false;
        whoCard = 0;
        host.sfx(SFX_TAB);
    }

    private void close() {
        if (closeAt >= 0) return;
        closeAt = now;
        host.sfx(SFX_CLOSE);
    }

    private void sort() {
        if (tab != TAB_LINKS) return;
        readyFirst = !readyFirst;
        String keep = current() == null ? null : current().person;
        if (readyFirst) sortReady();
        else Collections.sort(links, new Comparator<Confidants.Entry>() {
            @Override
            public int compare(Confidants.Entry a, Confidants.Entry b) {
                return a.arcana - b.arcana;
            }
        });
        int at = 0;
        for (int i = 0; i < links.size(); i++) if (links.get(i).person.equals(keep)) at = i;
        scrollTarget = 0f;
        select(at);
        host.sfx(SFX_PICK);
        toast(readyFirst ? t("Listos primero", "Ready ones first") : t("Orden de arcanos", "Arcana order"));
    }

    private void snap() {
        Confidants.Entry e = current();
        if (tab != TAB_LINKS || e == null) return;
        host.sfx(SFX_PICK);
        toast(t("Capturando para ", "Snapping the game for ") + e.person + "...");
        host.snap(portraitKey(e.person));
    }

    // ------------------------------------------------------------------ input

    void key(int key, long at) {
        now = at;
        if (closeAt >= 0) return;
        switch (key) {
            case KEY_BACK:
                close();
                break;
            case KEY_TAB_PREV:
                goTab((tab + TABS - 1) % TABS);
                break;
            case KEY_TAB_NEXT:
                goTab((tab + 1) % TABS);
                break;
            case KEY_UP:
            case KEY_DOWN: {
                int step = key == KEY_UP ? -1 : 1;
                if (tab == TAB_LINKS && !links.isEmpty()) {
                    select(selected + step);
                    host.sfx(SFX_MOVE);
                } else if (tab == TAB_STATS && !stats.isEmpty()) {
                    stat = (stat + step + stats.size()) % stats.size();
                    selectAt = now;
                    host.sfx(SFX_MOVE);
                } else if (tab == TAB_NEG) {
                    pickMood((mood + step + 4) % 4);
                } else if (tab == TAB_WHO) {
                    int n = whoList(DAY_SLOT).size() + whoList(NIGHT_SLOT).size();
                    if (n > 0) {
                        whoCard = (whoCard + step + n) % n;
                        host.sfx(SFX_MOVE);
                    }
                }
                break;
            }
            case KEY_LEFT:
            case KEY_RIGHT: {
                int step = key == KEY_LEFT ? -1 : 1;
                if (tab == TAB_WHO) {
                    pickDay((whoOffset + step + 7) % 7);
                } else if (tab == TAB_NEG) {
                    pickMood((mood + step + 4) % 4);
                } else {
                    goTab((tab + step + TABS) % TABS);
                }
                break;
            }
            case KEY_CONFIRM:
                if (tab == TAB_WHO) openCard(whoCard);
                break;
            case KEY_SNAP:
                snap();
                break;
            case KEY_SORT:
                sort();
                break;
            default:
        }
    }

    void tap(float x, float y, long at) {
        now = at;
        if (closeAt >= 0 || at - openAt < 250) return;
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (!h.box.contains(x, y)) continue;
            switch (h.kind) {
                case HIT_MOOD:
                    pickMood(h.arg);
                    break;
                case HIT_TAB:
                    goTab(h.arg);
                    break;
                case HIT_ROW:
                    if (h.arg != selected) {
                        select(h.arg);
                        host.sfx(SFX_MOVE);
                    }
                    break;
                case HIT_DAY:
                    pickDay(h.arg);
                    break;
                case HIT_CARD:
                    openCard(h.arg);
                    break;
                case HIT_STAT:
                    stat = h.arg;
                    selectAt = now;
                    host.sfx(SFX_MOVE);
                    break;
                case HIT_SNAP:
                    snap();
                    break;
                case HIT_SORT:
                    sort();
                    break;
                case HIT_MUTE:
                    host.toggleMute();
                    host.sfx(SFX_PICK);
                    break;
                case HIT_CLOSE:
                    close();
                    break;
                default:
            }
            return;
        }
        if (x < 0 || y < 0 || x > W || y > H) close();  // tapped outside the card
    }

    /** A finger dragging on the Confidant list. */
    boolean drag(float startX, float dy) {
        if (tab != TAB_LINKS || startX > 500) return false;
        scrollTarget -= dy;
        clampScroll();
        scroll = scrollTarget;
        return true;
    }

    private void pickDay(int offset) {
        if (offset == whoOffset) return;
        whoOffset = offset;
        whoCard = 0;
        selectAt = now;
        host.sfx(SFX_MOVE);
    }

    private void pickMood(int next) {
        if (next == mood) return;
        mood = next;
        selectAt = now;
        host.sfx(SFX_MOVE);
    }

    private void openCard(int card) {
        List<Integer> all = whoList(DAY_SLOT);
        all.addAll(whoList(NIGHT_SLOT));
        if (card < 0 || card >= all.size()) return;
        int index = all.get(card);
        goTab(TAB_LINKS);
        host.sfx(SFX_PICK);
        scrollTarget = 0f;
        select(index);
        selectAt = now + 130;
    }

    private static final int DAY_SLOT = Intel.DAY, NIGHT_SLOT = Intel.NIGHT;

    private List<Integer> whoList(int slot) {
        List<Integer> out = new ArrayList<Integer>();
        for (int i = 0; i < links.size(); i++) {
            Intel in = Intel.of(links.get(i).arcana);
            if (in == null || in.slot != slot) continue;
            boolean free = today >= 0 ? in.freeOn(today + whoOffset) : in.freeOnWeekday(whoOffset);
            if (free) out.add(i);
        }
        return out;
    }

    // ------------------------------------------------------------------ easing

    private static float clamp(float v) {
        return v < 0f ? 0f : v > 1f ? 1f : v;
    }

    private float since(long start, float duration) {
        return clamp((now - start) / duration);
    }

    private static float out(float t) {
        float u = 1f - t;
        return 1f - u * u * u;
    }

    private static float back(float t) {
        float u = t - 1f;
        return 1f + 2.7f * u * u * u + 1.7f * u * u;
    }

    /** The hand-drawn wobble: shapes move a pixel or two, a few times a second. */
    private float jit(int seed, float size) {
        int n = (int) (now / 120) * 7919 + seed * 104729;
        n ^= n << 13;
        n ^= n >>> 17;
        n ^= n << 5;
        return ((n & 1023) / 511.5f - 1f) * size;
    }

    /** True while something is moving quickly enough to need every frame. */
    boolean busy(long at) {
        return at - openAt < 1200 || at - selectAt < 1100 || at - tabAt < 500 || closeAt >= 0
                || at - snapAt < 600 || at - toastAt < 1800 || Math.abs(scroll - scrollTarget) > 0.5f;
    }

    int dimAlpha(long at) {
        float in = clamp((at - openAt) / 200f);
        float leaving = closeAt < 0 ? 0f : clamp((at - closeAt) / 220f);
        return (int) (185 * in * (1f - leaving));
    }

    // ------------------------------------------------------------------ drawing helpers

    private void poly(Canvas c, int color, float... p) {
        path.reset();
        path.moveTo(p[0], p[1]);
        for (int i = 2; i < p.length; i += 2) path.lineTo(p[i], p[i + 1]);
        path.close();
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        c.drawPath(path, paint);
    }

    private void outline(Canvas c, int color, float width, float... p) {
        path.reset();
        path.moveTo(p[0], p[1]);
        for (int i = 2; i < p.length; i += 2) path.lineTo(p[i], p[i + 1]);
        path.close();
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(width);
        paint.setColor(color);
        c.drawPath(path, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private float measure(String s, float size, Typeface face) {
        paint.setTypeface(face);
        paint.setTextSize(size);
        return paint.measureText(s);
    }

    private void text(Canvas c, String s, float x, float y, float size, int color, Typeface face,
            Paint.Align align) {
        paint.setStyle(Paint.Style.FILL);
        paint.setTypeface(face);
        paint.setTextSize(size);
        paint.setTextAlign(align);
        paint.setColor(color);
        c.drawText(s, x, y, paint);
    }

    /** Text that shrinks to stay inside the given width. */
    private void fit(Canvas c, String s, float x, float y, float size, float width, int color, Typeface face) {
        float w = measure(s, size, face);
        text(c, s, x, y, w > width ? size * width / w : size, color, face, Paint.Align.LEFT);
    }

    private void burst(Canvas c, float cx, float cy, float outer, float inner, int points, float turn,
            int color) {
        path.reset();
        for (int i = 0; i < points * 2; i++) {
            float r = (i % 2 == 0 ? outer : inner) * (1f + ((i * 37) % 7 - 3) * 0.035f);
            double a = turn + i * Math.PI / points;
            float x = cx + (float) Math.cos(a) * r, y = cy + (float) Math.sin(a) * r;
            if (i == 0) path.moveTo(x, y);
            else path.lineTo(x, y);
        }
        path.close();
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        c.drawPath(path, paint);
    }

    private void star(Canvas c, float cx, float cy, float r, int color) {
        path.reset();
        for (int i = 0; i < 10; i++) {
            float len = i % 2 == 0 ? r : r * 0.45f;
            double a = -Math.PI / 2 + i * Math.PI / 5;
            float x = cx + (float) Math.cos(a) * len, y = cy + (float) Math.sin(a) * len;
            if (i == 0) path.moveTo(x, y);
            else path.lineTo(x, y);
        }
        path.close();
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        c.drawPath(path, paint);
    }

    private void dots(Canvas c, float left, float top, int columns, int rows, float gap, int color) {
        float drift = (now / 90) % (int) gap;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        for (int y = 0; y < rows; y++) {
            float size = gap * 0.34f * (1f - y / (float) rows);
            for (int x = 0; x < columns; x++)
                c.drawCircle(left + x * gap + (y % 2) * gap / 2 + drift, top + y * gap, size, paint);
        }
    }

    /** A button prompt: the button's letter in a circle, then what it does. Returns where it ends. */
    private float prompt(Canvas c, float x, float y, String button, String label, int hit) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(PAPER);
        c.drawCircle(x + 19, y, 19, paint);
        text(c, button, x + 19, y + 11, 30, INK, display, Paint.Align.CENTER);
        float w = measure(label, 30, display);
        text(c, label, x + 46, y + 11, 30, PAPER, display, Paint.Align.LEFT);
        float end = x + 46 + w;
        if (hit >= 0) hits.add(new Hit(x - 10, y - 30, end + 10, y + 30, hit, 0));
        return end + 36;
    }

    // ------------------------------------------------------------------ the frame

    void draw(Canvas c, long at) {
        now = at;
        float dt = Math.min(64, Math.max(0, at - frameAt));
        frameAt = at;
        scroll += (scrollTarget - scroll) * Math.min(1f, dt * 0.018f);
        hits.clear();

        float leaving = closeAt < 0 ? 0f : clamp((at - closeAt) / 220f);
        float open = since(openAt, 380f);

        // A red burst throws the card onto the screen.
        if (open < 1f) {
            int a = (int) (255 * (1f - open));
            burst(c, W / 2, H / 2, 200 + 900 * out(open), 90 + 500 * out(open), 16, open * 0.6f,
                    (a << 24) | (RED & 0xFFFFFF));
        }

        c.save();
        c.translate(-(1f - back(open)) * 900f + leaving * leaving * 1900f, 0);
        c.rotate(-(1f - back(open)) * 7f + leaving * 5f, W / 2, H / 2);

        // The card itself.
        poly(c, RED, 4 + jit(1, 3), 40, 1566, 2 + jit(2, 3), 1598 + jit(3, 3), 690, 46, 718);
        poly(c, INK, 22, 30, 1576, 20, 1570, 694 + jit(4, 2), 28, 704);

        c.save();
        path.reset();
        path.moveTo(22, 30);
        path.lineTo(1576, 20);
        path.lineTo(1570, 694);
        path.lineTo(28, 704);
        path.close();
        c.clipPath(path);

        poly(c, BLOOD, 700, 720, 1150, 0, 1600, 0, 1600, 720);
        poly(c, RED, 800, 720, 1250, 0, 1330, 0, 880, 720);
        dots(c, 1150, 30, 22, 12, 22, 0x55000000);

        float change = since(tabAt, 300f);
        int shown = change < 0.5f ? fromTab : tab;
        if (change >= 1f) shown = tab;
        if (shown == TAB_LINKS) drawLinks(c);
        else if (shown == TAB_WHO) drawWho(c);
        else if (shown == TAB_STATS) drawStats(c);
        else drawNegotiation(c);

        drawHeader(c);
        drawFooter(c);

        // Tab change: a slanted black blade crosses the card and the page changes behind it.
        if (change < 1f) {
            float lead = -500 + 2600 * change;
            if (tabDirection < 0) lead = W + 500 - 2600 * change;
            poly(c, RED, lead - 560, 0, lead + 330, 0, lead + 150, 720, lead - 740, 720);
            poly(c, INK, lead - 470, 0, lead + 240, 0, lead + 60, 720, lead - 650, 720);
            poly(c, PAPER, lead + 260, 0, lead + 290, 0, lead + 110, 720, lead + 80, 720);
        }

        float flash = since(snapAt, 450f);
        if (flash < 1f) {
            paint.setColor(((int) (230 * (1f - flash)) << 24) | 0xFFFFFF);
            c.drawRect(0, 0, W, H, paint);
        }
        drawToast(c);
        c.restore();
        c.restore();

        if (closeAt >= 0 && leaving >= 1f) host.closed();
    }

    private void drawHeader(Canvas c) {
        String[] names = {t("CONFIDENTES", "CONFIDANTS"), t("QUIÉN ESTÁ LIBRE", "WHO'S FREE"),
                t("PERFIL SOCIAL", "SOCIAL STATS"), t("NEGOCIAR", "NEGOTIATE")};
        // Shrink the tabs when the four of them would run under the date.
        float total = 0;
        for (int i = 0; i < names.length; i++) total += measure(names[i], i == tab ? 52 : 38, display) + 70;
        float scale = Math.min(1f, 1210f / total);
        float x = 48;
        for (int i = 0; i < names.length; i++) {
            boolean on = i == tab;
            float size = (on ? 52 : 38) * scale;
            float w = measure(names[i], size, display) + 44;
            c.save();
            if (on) {
                float pop = back(since(tabAt < openAt ? openAt : tabAt, 260f));
                c.rotate(-4f, x + w / 2, 72);
                c.scale(0.8f + 0.2f * pop, 0.8f + 0.2f * pop, x + w / 2, 72);
                poly(c, RED, x + 10, 46 + jit(10, 3), x + w + 20, 38, x + w + 4, 108, x - 2, 112 + jit(11, 3));
                poly(c, PAPER, x, 40, x + w + 4 + jit(12, 3), 34, x + w - 12, 100, x - 10, 104);
                text(c, names[i], x + w / 2 - 4, 88, size, INK, display, Paint.Align.CENTER);
            } else {
                poly(c, SLATE, x + 8, 50, x + w, 48, x + w - 14, 98, x - 6, 100);
                text(c, names[i], x + w / 2 - 2, 87, size, PAPER, display, Paint.Align.CENTER);
            }
            c.restore();
            hits.add(new Hit(x - 8, 30, x + w + 8, 116, HIT_TAB, i));
            x += w + 26;
        }

        // Today, as the game has it.
        if (today >= 0) {
            float in = back(since(openAt + 180, 300f));
            c.save();
            c.translate(0, -(1f - in) * 160f);
            c.rotate(5f, 1420, 70);
            poly(c, PAPER, 1286, 26, 1560, 34, 1546, 116, 1300 + jit(13, 3), 108);
            int[] md = Intel.monthDate(today);
            fit(c, md[0] + "/" + md[1], 1310, 98, 78, 120, INK, display);
            text(c, Intel.WEEKDAY[Intel.weekday(today)], 1442, 68, 40, RED, display, Paint.Align.LEFT);
            fit(c, timeName(), 1442, 100, 28, 100, INK, body);
            c.restore();
        }
    }

    private String timeName() {
        if (time >= 6) return t("NOCHE", "LATE NIGHT");
        if (time == 5) return t("TARDE", "EVENING");
        if (time == 4) return t("TRAS CLASE", "AFTER SCHOOL");
        return t("DÍA", "DAYTIME");
    }

    private void drawFooter(Canvas c) {
        float y = 668;
        float x = 56;
        x = prompt(c, x, y, "L", "/", -1) - 26;
        x = prompt(c, x, y, "R", t("PESTAÑA", "TAB"), -1);
        if (tab == TAB_LINKS) {
            x = prompt(c, x, y, "X", t("FOTO", "SNAP FACE"), HIT_SNAP);
            x = prompt(c, x, y, "Y", t("ORDEN", "SORT"), HIT_SORT);
        }
        prompt(c, 1420, y, "B", t("CERRAR", "CLOSE"), HIT_CLOSE);
        String sound = host.muted() ? t("SONIDO NO", "SOUND OFF") : t("SONIDO SÍ", "SOUND ON");
        float w = measure(sound, 30, display);
        text(c, sound, 1380 - w, y + 11, 30, host.muted() ? DIM : YELLOW, display, Paint.Align.LEFT);
        hits.add(new Hit(1370 - w, y - 30, 1390, y + 30, HIT_MUTE, 0));
    }

    private void drawToast(Canvas c) {
        float age = now - toastAt;
        if (age > 1800) return;
        float in = back(clamp(age / 220f));
        float w = measure(toast, 36, display) + 60;
        float x = W / 2 - w / 2, y = 560 + (1f - in) * 200f;
        poly(c, RED, x + 10, y + 10, x + w + 16, y + 6, x + w + 6, y + 72, x, y + 76);
        poly(c, PAPER, x, y, x + w, y - 4, x + w - 10, y + 62, x - 10, y + 66);
        text(c, toast, W / 2 - 5, y + 44, 36, INK, display, Paint.Align.CENTER);
    }

    // ------------------------------------------------------------------ Confidants

    private void drawEmpty(Canvas c) {
        text(c, t("AÚN NO HAY DATOS", "NOTHING YET"), W / 2, 360, 90, PAPER, display, Paint.Align.CENTER);
        text(c, t("Carga una partida y espera un momento.", "Load a save and give it a second."), W / 2, 420,
                38, PAPER, body, Paint.Align.CENTER);
    }

    private void drawLinks(Canvas c) {
        Confidants.Entry e = current();
        if (e == null) {
            drawEmpty(c);
            return;
        }
        drawPortrait(c, e);
        drawList(c);
        drawDetail(c, e);
    }

    private void drawList(Canvas c) {
        c.save();
        c.clipRect(20, LIST_TOP - 10, 520, LIST_BOTTOM);
        for (int i = 0; i < links.size(); i++) {
            float y = LIST_TOP + i * ROW - scroll;
            if (y > LIST_BOTTOM || y + ROW < LIST_TOP - 10) continue;
            Confidants.Entry e = links.get(i);
            boolean on = i == selected;
            float slide = (1f - back(since(openAt + 100 + Math.min(i, 9) * 40, 280f))) * -560f;
            if (tabAt > openAt) slide += (1f - back(since(tabAt + 100 + Math.min(i, 9) * 28, 240f))) * -560f;
            float x = 44 + slide + (i % 2) * 6;
            if (on) {
                float grow = back(since(selectAt, 200f));
                float r = 440 + 44 * grow;
                poly(c, RED, x + 4 + jit(20, 4), y + 12, r + 18 + jit(21, 5), y + 4, r + 2, y + 66 + jit(22, 3),
                        x + 18, y + 68);
                poly(c, PAPER, x - 8, y + 3 + jit(23, 2), r, y - 1, r - 20 + jit(24, 3), y + 56, x + 4, y + 60);
            } else {
                poly(c, SLATE, x, y + 5, x + 414, y + 3 + (i % 3), x + 400, y + 56, x + 12, y + 57);
            }
            int ink = on ? INK : PAPER;
            String numeral = e.arcana == 29 ? "F" : e.arcana == 30 ? "C"
                    : e.arcana > 0 && e.arcana < ROMAN.length ? ROMAN[e.arcana] : "?";
            poly(c, on ? INK : BLOOD, x + 10, y + 9, x + 66, y + 7, x + 58, y + 51, x + 16, y + 53);
            text(c, numeral, x + 38, y + 40, numeral.length() > 3 ? 24 : 30, PAPER, display, Paint.Align.CENTER);
            fit(c, e.person.toUpperCase(java.util.Locale.ROOT), x + 78, y + 44, 40, 232, ink, display);
            Intel in = Intel.of(e.arcana);
            if (today >= 0 && in != null && e.rank < 10 && in.freeOn(today) && in.openToday(time)) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(on ? RED : YELLOW);
                c.drawCircle(x + 326, y + 30, 8 + jit(30 + i, 1), paint);
            }
            if (ready(e)) star(c, x + 356, y + 30, 19 + jit(40 + i, 2), on ? RED : YELLOW);
            text(c, e.rank >= 10 ? "MAX" : String.valueOf(e.rank), x + 402, y + 47, e.rank >= 10 ? 34 : 50, ink,
                    display, Paint.Align.CENTER);
            hits.add(new Hit(30, Math.max(LIST_TOP - 6, y), 505, Math.min(LIST_BOTTOM, y + ROW), HIT_ROW, i));
        }
        c.restore();
        // More rows above or below.
        if (scroll > 2) poly(c, PAPER, 478, 130, 494, 112 + jit(31, 3), 510, 130);
        if (scroll < links.size() * ROW - (LIST_BOTTOM - LIST_TOP) - 2)
            poly(c, PAPER, 478, 630, 494, 646 + jit(32, 3), 510, 630);
    }

    private void drawPortrait(Canvas c, Confidants.Entry e) {
        float in = back(since(selectAt, 340f));
        c.save();
        c.translate((1f - in) * 260f, 0);
        Bitmap face = host.portrait(portraitKey(e.person));
        poly(c, PAPER, 1186 + jit(50, 4), 132, 1556, 140 + jit(51, 4), 1540 + jit(52, 4), 640, 1096, 632);
        poly(c, INK, 1198, 144, 1544, 152, 1529, 628, 1112, 621);
        if (face != null) {
            path.reset();
            path.moveTo(1198, 144);
            path.lineTo(1544, 152);
            path.lineTo(1529, 628);
            path.lineTo(1112, 621);
            path.close();
            c.save();
            c.clipPath(path);
            // Fill the frame, keeping the picture's shape; a slow push-in keeps it alive.
            float fw = 432, fh = 484;
            float zoom = Math.max(fw / face.getWidth(), fh / face.getHeight())
                    * (1.04f + 0.04f * out(since(selectAt, 1100f)));
            float w = face.getWidth() * zoom, h = face.getHeight() * zoom;
            paint.setColor(0xFFFFFFFF);
            paint.setFilterBitmap(true);
            c.drawBitmap(face, new Rect(0, 0, face.getWidth(), face.getHeight()),
                    new RectF(1328 - w / 2, 386 - h / 2, 1328 + w / 2, 386 + h / 2), paint);
            c.restore();
        } else {
            String numeral = e.arcana == 29 || e.arcana == 30 ? e.person.substring(0, 1)
                    : e.arcana > 0 && e.arcana < ROMAN.length ? ROMAN[e.arcana] : "?";
            burst(c, 1332, 256, 116, 80, 13, now / 2600f, BLOOD);
            float size = numeral.length() > 3 ? 92 : numeral.length() > 2 ? 112 : 140;
            text(c, numeral, 1332, 256 + size * 0.36f, size, PAPER, display, Paint.Align.CENTER);
            text(c, t("SIN RETRATO", "NO PORTRAIT YET"), 1328, 414, 40, PAPER, display, Paint.Align.CENTER);
            text(c, t("1. Deja su pantalla abierta en el juego", "1. Leave their screen open in the game"),
                    1326, 450, 23, DIM, body, Paint.Align.CENTER);
            text(c, t("2. Abre este men\u00fa encima", "2. Open this pop-up on top of it"), 1324, 480, 23, DIM, body,
                    Paint.Align.CENTER);
            // A button of its own: the on-screen X of the touch controls belongs to the game, not to the pop-up.
            float beat = (float) Math.sin(now / 320.0) * 3f;
            poly(c, PAPER, 1168, 512 - beat, 1504, 503 - beat, 1488, 596 + beat, 1150, 601 + beat);
            poly(c, RED, 1158, 505 - beat, 1492, 497 - beat, 1478, 587 + beat, 1142, 592 + beat);
            text(c, t("TOCA AQU\u00cd", "TAP HERE TO SNAP"), 1318, 560, 44, PAPER, display, Paint.Align.CENTER);
            hits.add(new Hit(1110, 140, 1550, 630, HIT_SNAP, 0));
        }
        c.restore();
    }

    /** The name in cut-out letters that slam down one after another. */
    private void cutout(Canvas c, String name, float left, float baseline, float maxWidth) {
        float size = 92;
        int n = name.length(), seed = name.hashCode() & 0xFFFF;
        float[] widths = new float[n];
        float total = 0;
        for (int i = 0; i < n; i++) {
            widths[i] = name.charAt(i) == ' ' ? 24 : measure(name.substring(i, i + 1), size, display) + 20;
            total += widths[i] + 3;
        }
        float fit = Math.min(1f, maxWidth / total);
        float x = left;
        for (int i = 0; i < n; i++) {
            float w = widths[i] * fit;
            if (name.charAt(i) != ' ') {
                float p = since(selectAt + 40 + i * 32, 190f);
                if (p > 0f) {
                    int style = i == 0 ? 0 : (i + seed) % 5;
                    float tilt = ((i * 41 + seed) % 11 - 5) * 1.1f;
                    float lift = ((i * 29 + seed) % 9 - 4) * 1.6f;
                    float grow = 1f + (1f - back(p)) * 1.4f;
                    c.save();
                    c.translate(x + w / 2, baseline - 32 * fit + lift);
                    c.rotate(tilt + (1f - p) * 30f);
                    c.scale(grow * fit, grow * fit);
                    float half = widths[i] / 2;
                    int tile = style == 0 ? RED : style == 1 || style == 3 ? PAPER : INK;
                    int ink = tile == PAPER ? INK : PAPER;
                    if (tile == INK) outline(c, PAPER, 6, -half, -44, half, -41, half - 3, 45, -half + 2, 42);
                    poly(c, tile, -half, -44, half, -41, half - 3, 45, -half + 2, 42);
                    text(c, name.substring(i, i + 1), 0, 33, size, ink, display, Paint.Align.CENTER);
                    c.restore();
                }
            }
            x += w + 3 * fit;
        }
    }

    private void drawDetail(Canvas c, Confidants.Entry e) {
        float left = 540;
        Intel in = Intel.of(e.arcana);
        float a = out(since(selectAt, 220f));

        // Arcana strip.
        String arcana = e.arcanaName.toUpperCase(java.util.Locale.ROOT);
        float aw = measure(arcana, 34, display) + 36;
        float ax = left - (1f - a) * 80f;
        poly(c, RED, ax, 130, ax + aw + 14, 127, ax + aw, 168, ax - 8, 170);
        text(c, arcana, ax + 14, 161, 34, PAPER, display, Paint.Align.LEFT);

        cutout(c, e.person.toUpperCase(java.util.Locale.ROOT), left, 266, 540);

        // Rank and stars.
        float pop = back(since(selectAt + 120, 260f));
        c.save();
        c.rotate(-6f, 610, 350);
        c.scale(0.4f + 0.6f * pop, 0.4f + 0.6f * pop, 610, 350);
        text(c, String.valueOf(e.rank), 616, 396, 132, RED, display, Paint.Align.CENTER);
        text(c, String.valueOf(e.rank), 610, 390, 132, PAPER, display, Paint.Align.CENTER);
        c.restore();
        text(c, t("RANGO", "RANK"), 684, 330, 36, PAPER, display, Paint.Align.LEFT);
        for (int i = 0; i < 10; i++) {
            float p = since(selectAt + 160 + i * 36, 180f);
            if (p <= 0f) continue;
            float sx = 778 + i * 31;
            star(c, sx, 316 - (i % 2) * 3, 17 * back(p), i < e.rank ? PAPER : 0xFF4A4A56);
        }

        // Points toward the next rank.
        boolean counted = e.rank < 10 && e.need > 0;
        if (counted) {
            float fill = clamp(e.points / (float) e.need) * out(since(selectAt + 220, 520f));
            gauge(c, 686, 350, 386, 24, fill, ready(e) ? YELLOW : RED);
            String line = ready(e) ? e.points + " / " + e.need + " PTS"
                    : (e.need - e.points) + " " + t("PARA SUBIR", "TO GO") + "   " + e.points + "/" + e.need;
            text(c, line, 686, 408, 32, PAPER, display, Paint.Align.LEFT);
        } else {
            text(c, e.rank >= 10 ? t("VÍNCULO AL MÁXIMO", "BOND MAXED")
                    : t("AVANZA CON LA HISTORIA", "RANKS UP WITH THE STORY"), 686, 390, 40, YELLOW, display,
                    Paint.Align.LEFT);
        }

        if (in != null) drawIntel(c, e, in, left);

        // The stamp lands last.
        if (ready(e)) {
            float p = since(selectAt + 560, 170f);
            if (p > 0f) {
                if (!stamped && p > 0.6f) {
                    stamped = true;
                    host.sfx(SFX_STAMP);
                }
                float scale = 3f - 2f * out(p);
                float shake = p >= 1f && since(selectAt + 730, 220f) < 1f
                        ? (float) Math.sin(now / 14.0) * 7f * (1f - since(selectAt + 730, 220f)) : 0f;
                c.save();
                c.translate(1100 + shake, 196);
                c.rotate(-13f);
                c.scale(scale, scale);
                burst(c, 0, 0, 112, 74, 14, 0.2f, INK);
                burst(c, 0, 0, 100, 66, 14, 0.2f, YELLOW);
                text(c, t("¡LISTO!", "READY!"), 0, 21, 62, INK, display, Paint.Align.CENTER);
                c.restore();
            }
        }
    }

    private void gauge(Canvas c, float x, float y, float width, float height, float fill, int color) {
        int parts = 14;
        float step = width / parts, lean = height * 0.55f;
        for (int i = 0; i < parts; i++) {
            float l = x + i * step, r = l + step - 5;
            poly(c, 0xFF34343F, l + lean, y, r + lean, y, r, y + height, l, y + height);
            float part = clamp(fill * parts - i);
            if (part > 0f) {
                float e = l + (step - 5) * part;
                poly(c, color, l + lean, y, e + lean, y, e, y + height, l, y + height);
            }
        }
    }

    private void label(Canvas c, String s, float x, float y) {
        float w = measure(s, 28, display) + 20;
        poly(c, PAPER, x, y - 28, x + Math.max(w, 90), y - 30, x + Math.max(w, 90) - 8, y + 6, x - 4, y + 8);
        text(c, s, x + 8, y, 28, INK, display, Paint.Align.LEFT);
    }

    private void drawIntel(Canvas c, Confidants.Entry e, Intel in, float left) {
        float slide = (1f - out(since(selectAt + 140, 260f))) * -60f;
        c.save();
        c.translate(slide, 0);
        poly(c, 0xF2121218, left - 12, 424, 1092, 420, 1076, 640, left - 20, 644);
        poly(c, RED, left - 12, 424, left - 4, 424, left - 12, 644, left - 20, 644);

        float x = left + 4, value = left + 110;
        // Where.
        label(c, t("DÓNDE", "WHERE"), x, 460);
        fit(c, in.place, value, 461, 32, 440, PAPER, body);
        if (in.dayOff != null)
            fit(c, t("Días libres: ", "Days off: ") + in.dayOff, value, 492, 27, 440, DIM, body);

        // When.
        label(c, t("CUÁNDO", "WHEN"), x, 530);
        if (in.slot == Intel.STORY) {
            fit(c, t("Sin horario: va con la historia", "No schedule: follows the story"), value, 531, 30, 440,
                    PAPER, body);
        } else {
            int todayDow = today >= 0 ? Intel.weekday(today) : -1;
            for (int d = 0; d < 7; d++) {
                int dow = (d + 1) % 7;  // show Monday first
                float cx = value + d * 42;
                boolean on = in.freeOnWeekday(dow);
                poly(c, on ? RED : SLATE, cx + 3, 503, cx + 39, 501, cx + 35, 537, cx - 1, 539);
                if (dow == todayDow) outline(c, YELLOW, 4, cx + 3, 503, cx + 39, 501, cx + 35, 537, cx - 1, 539);
                text(c, Intel.WEEKDAY[dow].substring(0, 1), cx + 19, 531, 30, on ? PAPER : DIM, display,
                        Paint.Align.CENTER);
            }
            fit(c, in.slot == Intel.DAY ? t("TARDE TRAS CLASE", "AFTER SCHOOL")
                    : t("DE NOCHE", "EVENINGS"), value + 302, 522, 28, 140, PAPER, display);
            if (!in.rainOk) fit(c, t("No si llueve", "Not in rain"), value + 302, 548, 22, 140, YELLOW, body);
        }

        // Next chance.
        if (in.slot != Intel.STORY) {
            label(c, t("PRÓXIMO", "NEXT"), x, 580);
            String next;
            int color = PAPER;
            if (e.rank >= 10) {
                next = t("Ya está al máximo", "Already maxed");
                color = DIM;
            } else if (today < 0) {
                next = t("Fecha aún desconocida", "Date not read yet");
                color = DIM;
            } else {
                int day = in.nextFree(today, time);
                if (day < 0) {
                    next = t("Ya no hay más fechas", "No more free days");
                    color = DIM;
                } else if (day == today) {
                    next = in.slot == Intel.DAY ? t("HOY, TRAS CLASE", "TODAY, AFTER SCHOOL")
                            : t("ESTA NOCHE", "TONIGHT");
                    color = YELLOW;
                } else {
                    int wait = day - today;
                    next = Intel.WEEKDAY[Intel.weekday(day)] + " " + Intel.label(day)
                            + (wait == 1 ? t("  (mañana)", "  (tomorrow)")
                            : "  (" + t("en ", "in ") + wait + t(" días)", " days)"));
                }
            }
            fit(c, next, value, 582, 40, 440, color, display);
        }

        // What the bond is for, or what to watch out for.
        label(c, t("BONUS", "PERK"), x, 620);
        fit(c, in.perk, value, 620, 28, 440, PAPER, body);
        c.restore();
        if (in.note != null) drawNote(c, in.note);
    }

    /** A warning strip along the bottom of the portrait, on one or two lines. */
    private void drawNote(Canvas c, String note) {
        float p = back(since(selectAt + 420, 260f));
        if (p <= 0f) return;
        float width = 420, size = 26;
        String first = note, second = "";
        while (measure(first, size, body) > width && first.lastIndexOf(' ') > 0) {
            int cut = first.lastIndexOf(' ');
            second = first.substring(cut + 1) + (second.isEmpty() ? "" : " " + second);
            first = first.substring(0, cut);
        }
        float x = 1112 + (1f - p) * 700f, top = second.isEmpty() ? 598 : 568;
        poly(c, YELLOW, x, top + 4, x + 444, top + jit(60, 2), x + 430, 642, x - 8, 644);
        fit(c, first, x + 14, top + 32, size, width, INK, body);
        if (!second.isEmpty()) fit(c, second, x + 14, top + 62, size, width, INK, body);
    }

    // ------------------------------------------------------------------ Who's free

    private void drawWho(Canvas c) {
        if (links.isEmpty()) {
            drawEmpty(c);
            return;
        }
        // Seven days to choose from.
        for (int i = 0; i < 7; i++) {
            float x = 48 + i * 216;
            boolean on = i == whoOffset;
            String top, bottom;
            if (today >= 0) {
                int day = today + i;
                top = i == 0 ? t("HOY", "TODAY") : Intel.WEEKDAY[Intel.weekday(day)];
                int[] md = Intel.monthDate(day);
                bottom = MONTH_NAMES[md[0]] + " " + md[1];
            } else {
                top = Intel.WEEKDAY[i];
                bottom = "";
            }
            float lift = on ? -8 : 0;
            if (on) poly(c, RED, x + 8, 134, x + 210, 128 + jit(70, 3), x + 196, 204, x - 2, 208);
            poly(c, on ? PAPER : SLATE, x, 134 + lift, x + 198, 130 + lift, x + 186, 196 + lift, x - 10, 200 + lift);
            text(c, top, x + 18, 182 + lift, 42, on ? INK : PAPER, display, Paint.Align.LEFT);
            text(c, bottom, x + 172, 182 + lift, 30, on ? RED : DIM, display, Paint.Align.RIGHT);
            hits.add(new Hit(x - 8, 124, x + 208, 208, HIT_DAY, i));
        }
        List<Integer> day = whoList(Intel.DAY), night = whoList(Intel.NIGHT);
        drawColumn(c, 48, t("TRAS CLASE", "AFTER SCHOOL"), day, 0);
        drawColumn(c, 820, t("DE NOCHE", "EVENING"), night, day.size());
        text(c, t("Los días de historia, los exámenes y la lluvia pueden cambiarlo.",
                "Story days, exams and rain can change this."), 760, 677, 26, PAPER, body, Paint.Align.CENTER);
    }

    private void drawColumn(Canvas c, float x, String title, List<Integer> who, int first) {
        float tw = measure(title, 40, display) + 40;
        poly(c, RED, x, 224, x + tw + 16, 220, x + tw, 266, x - 8, 268);
        text(c, title, x + 16, 258, 40, PAPER, display, Paint.Align.LEFT);
        text(c, String.valueOf(who.size()), x + tw + 40, 260, 46, PAPER, display, Paint.Align.LEFT);
        if (who.isEmpty()) {
            text(c, t("Nadie de tus confidentes.", "None of your Confidants."), x + 12, 340, 34, DIM, body,
                    Paint.Align.LEFT);
            return;
        }
        // Big cards while there is room, smaller ones as the list grows.
        float row = Math.min(112f, 340f / ((Math.min(10, who.size()) + 1) / 2));
        float h = row - 10, pic = h * 1.3f;
        for (int i = 0; i < who.size() && i < 10; i++) {
            if (selectAt + i * 34 > now) continue;
            Confidants.Entry e = links.get(who.get(i));
            float cx = x + (i % 2) * 366, cy = 282 + (i / 2) * row;
            cy += (1f - back(since(selectAt + i * 34, 260f))) * 60f;
            boolean on = first + i == whoCard;
            if (on) {
                poly(c, RED, cx + 8, cy + 10, cx + 364 + jit(80, 4), cy + 2, cx + 352, cy + h + 8, cx + 4,
                        cy + h + 10);
                poly(c, PAPER, cx - 4, cy + 2, cx + 356, cy - 2 + jit(81, 3), cx + 342, cy + h, cx + 2, cy + h + 2);
            } else {
                poly(c, SLATE, cx, cy + 4, cx + 350, cy + 2, cx + 338, cy + h, cx - 2, cy + h);
            }
            Bitmap face = host.portrait(portraitKey(e.person));
            path.reset();
            path.moveTo(cx + 8, cy + 6);
            path.lineTo(cx + 8 + pic, cy + 5);
            path.lineTo(cx - 6 + pic, cy + h - 4);
            path.lineTo(cx + 6, cy + h - 4);
            path.close();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(on ? INK : BLOOD);
            c.drawPath(path, paint);
            if (face != null) {
                c.save();
                c.clipPath(path);
                // The part of the picture where the face is.
                int fw = face.getWidth(), fh = face.getHeight();
                paint.setColor(0xFFFFFFFF);
                paint.setFilterBitmap(true);
                c.drawBitmap(face, new Rect(fw * 24 / 100, fh * 32 / 100, fw * 84 / 100, fh * 74 / 100),
                        new RectF(cx + 6, cy + 5, cx + 8 + pic, cy + h - 4), paint);
                c.restore();
            } else {
                text(c, e.person.substring(0, 1), cx + 6 + pic / 2, cy + h / 2 + 16, Math.min(66, h * 0.7f), PAPER,
                        display, Paint.Align.CENTER);
            }
            float mid = cy + h / 2 + 1;
            fit(c, e.person.toUpperCase(java.util.Locale.ROOT), cx + pic + 18, mid + 14, row > 80 ? 44 : 38,
                    258 - pic, on ? INK : PAPER, display);
            if (ready(e)) star(c, cx + 286, mid, 18 + jit(90 + i, 2), on ? RED : YELLOW);
            text(c, e.rank >= 10 ? "MAX" : String.valueOf(e.rank), cx + 322, mid + 16, e.rank >= 10 ? 28 : 46,
                    on ? INK : PAPER, display, Paint.Align.CENTER);
            hits.add(new Hit(cx - 4, cy, cx + 356, cy + h + 6, HIT_CARD, first + i));
        }
    }

    // ------------------------------------------------------------------ Social stats

    private float[] corner(int i, float cx, float cy, float r) {
        double a = -Math.PI / 2 + i * 2 * Math.PI / 5;
        return new float[] {cx + (float) Math.cos(a) * r, cy + (float) Math.sin(a) * r};
    }

    private void ring(Canvas c, float cx, float cy, float[] radius, int color, boolean fill, float width) {
        path.reset();
        for (int i = 0; i < 5; i++) {
            float[] p = corner(i, cx, cy, radius[i]);
            if (i == 0) path.moveTo(p[0], p[1]);
            else path.lineTo(p[0], p[1]);
        }
        path.close();
        paint.setStyle(fill ? Paint.Style.FILL : Paint.Style.STROKE);
        paint.setStrokeWidth(width);
        paint.setColor(color);
        c.drawPath(path, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private void drawStats(Canvas c) {
        if (stats.size() < 5) {
            drawEmpty(c);
            return;
        }
        float cx = 390, cy = 392, r = 196;
        float grow = back(since(Math.max(openAt, tabAt) + 160, 520f));
        burst(c, cx, cy, 262, 216, 18, now / 5200f, 0x66000000);
        for (int step = 5; step >= 1; step--) {
            float s = r * step / 5f;
            ring(c, cx, cy, new float[] {s, s, s, s, s}, step % 2 == 0 ? 0xFF17171D : 0xFF22222A, true, 0);
        }
        float[] value = new float[5], rim = new float[5];
        for (int i = 0; i < 5; i++) {
            Confidants.Stat s = stats.get(i);
            float part = s.need > 0 ? s.have / (float) s.need : 0f;
            value[i] = r * Math.min(5f, s.level + part) / 5f * grow;
            rim[i] = value[i] + 9 + jit(100 + i, 3);
        }
        ring(c, cx, cy, rim, PAPER, true, 0);
        ring(c, cx, cy, value, RED, true, 0);
        for (int i = 0; i < 5; i++) {
            float[] p = corner(i, cx, cy, value[i]);
            star(c, p[0], p[1], i == stat ? 22 + jit(110, 3) : 13, i == stat ? YELLOW : PAPER);
            float[] q = corner(i, cx, cy, r + 40);
            boolean on = i == stat;
            String name = stats.get(i).name.toUpperCase(java.util.Locale.ROOT);
            float w = measure(name, 28, display) + 20;
            poly(c, on ? PAPER : INK, q[0] - w / 2, q[1] - 22, q[0] + w / 2 + 4, q[1] - 26, q[0] + w / 2 - 4,
                    q[1] + 14, q[0] - w / 2 - 6, q[1] + 16);
            text(c, name, q[0], q[1] + 6, 28, on ? INK : PAPER, display, Paint.Align.CENTER);
            hits.add(new Hit(q[0] - 80, q[1] - 40, q[0] + 80, q[1] + 34, HIT_STAT, i));
        }

        for (int i = 0; i < 5; i++) {
            Confidants.Stat s = stats.get(i);
            float y = 134 + i * 100;
            boolean on = i == stat;
            float slide = (1f - back(since(Math.max(openAt, tabAt) + 120 + i * 55, 280f))) * 900f;
            float x = 750 + slide + i * 7;
            if (on) {
                poly(c, RED, x + 10, y + 12, x + 812, y + 2 + jit(120, 4), x + 796, y + 98, x + 2, y + 96);
                poly(c, PAPER, x - 6, y + 4, x + 800, y - 2, x + 780 + jit(121, 4), y + 86, x + 4, y + 88);
            } else {
                poly(c, 0xF224242C, x, y + 8, x + 790, y + 4, x + 776, y + 88, x - 4, y + 86);
            }
            int ink = on ? INK : PAPER;
            text(c, String.valueOf(s.level), x + 48, y + 74, 84, on ? RED : PAPER, display, Paint.Align.CENTER);
            text(c, s.name.toUpperCase(java.util.Locale.ROOT), x + 100, y + 40, 34, on ? RED : DIM, display,
                    Paint.Align.LEFT);
            fit(c, s.title.toUpperCase(java.util.Locale.ROOT), x + 100, y + 78, 44, 300, ink, display);
            if (s.need > 0) {
                float fill = s.have / (float) s.need
                        * out(since(Math.max(openAt, tabAt) + 300 + i * 55, 500f));
                gauge(c, x + 420, y + 22, 330, 24, fill, RED);
                text(c, (s.need - s.have) + " " + t("PARA SUBIR", "TO GO") + "   " + s.have + "/" + s.need,
                        x + 420, y + 76, 30, ink, display, Paint.Align.LEFT);
            } else {
                text(c, "MAX", x + 420, y + 64, 56, on ? RED : YELLOW, display, Paint.Align.LEFT);
            }
            hits.add(new Hit(x - 6, y, x + 800, y + 96, HIT_STAT, i));
        }
    }

    // ------------------------------------------------------------------ Shadow negotiation

    /** Draws the page for talking a Shadow into joining: its personality picks the tone to answer in. */
    private void drawNegotiation(Canvas c) {
        String[] moods = {t("ANIMADA", "UPBEAT"), t("TÍMIDA", "TIMID"), t("IRRITABLE", "IRRITABLE"),
                t("SOMBRÍA", "GLOOMY")};
        String[] pick = {t("GRACIOSA", "FUNNY"), t("AMABLE", "KIND"), t("SERIA", "SERIOUS"), t("VAGA", "VAGUE")};
        String[] how = {
                t("Bromea y síguele el juego.", "Joke around and play along."),
                t("Sé suave y tranquilízala.", "Be gentle and reassuring."),
                t("Ve al grano, sin bromas.", "Be straight and direct. No joking."),
                t("No te comprometas: quizá, quién sabe.", "Stay noncommittal: maybe, who knows.")};
        String[] avoid = {t("SERIA  /  VAGA", "SERIOUS  /  VAGUE"), t("VAGA  /  GRACIOSA", "VAGUE  /  FUNNY"),
                t("VAGA  /  AMABLE", "VAGUE  /  KIND"), t("SERIA  /  GRACIOSA", "SERIOUS  /  FUNNY")};

        text(c, t("LA SOMBRA ES...", "THE SHADOW IS..."), 56, 166, 40, PAPER, display, Paint.Align.LEFT);
        for (int i = 0; i < 4; i++) {
            float y = 188 + i * 108;
            boolean on = i == mood;
            float x = 48 + (1f - back(since(Math.max(openAt, tabAt) + 100 + i * 50, 260f))) * -600f + i * 6;
            if (on) {
                poly(c, RED, x + 10, y + 12, x + 500 + jit(130, 4), y + 2, x + 478, y + 96, x + 4, y + 98);
                poly(c, PAPER, x - 6, y + 4, x + 486, y - 2 + jit(131, 3), x + 466, y + 86, x + 4, y + 88);
            } else {
                poly(c, SLATE, x, y + 8, x + 450, y + 4, x + 436, y + 88, x - 4, y + 86);
            }
            text(c, moods[i], x + 30, y + 66, on ? 64 : 52, on ? INK : PAPER, display, Paint.Align.LEFT);
            hits.add(new Hit(x - 8, y, x + 500, y + 100, HIT_MOOD, i));
        }

        float grow = back(since(Math.max(selectAt, openAt + 160), 320f));
        burst(c, 1070, 310, 330, 265, 18, now / 5200f, 0x88000000);
        text(c, t("RESPONDE ALGO", "SAY SOMETHING"), 1060, 208, 46, PAPER, display, Paint.Align.CENTER);
        c.save();
        c.rotate(-4f, 1070, 310);
        c.scale(0.7f + 0.3f * grow, 0.7f + 0.3f * grow, 1070, 310);
        poly(c, RED, 744, 246 + jit(132, 4), 1412, 224, 1386, 390, 762, 400 + jit(133, 4));
        poly(c, PAPER, 728, 232, 1394 + jit(134, 3), 214, 1370, 374, 748, 388);
        float size = 160, width = measure(pick[mood], size, display);
        if (width > 560) size *= 560 / width;
        text(c, pick[mood], 1063, 300 + size * 0.36f, size, INK, display, Paint.Align.CENTER);
        c.restore();
        text(c, how[mood], 1060, 452, 38, PAPER, body, Paint.Align.CENTER);

        poly(c, INK, 700, 488, 1420, 480 + jit(135, 3), 1400, 576, 712, 584);
        poly(c, RED, 716, 500, 908, 497, 896, 562, 724, 566);
        text(c, t("EVITA", "AVOID"), 812, 547, 46, PAPER, display, Paint.Align.CENTER);
        fit(c, avoid[mood], 936, 549, 52, 440, PAPER, display);

        text(c, t("Mira su personalidad al acorralarla. Las frases cambian; el tono no.",
                "Check its personality at the hold up. The wording changes, the tone doesn't."),
                1060, 618, 28, PAPER, body, Paint.Align.CENTER);
    }
}
