package io.github.p5rrecomp;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The Phantom Stats pop-up, opened in game by its own button combo. This class holds the window, input, files
 * and portraits; {@link PopupScene} does the drawing.
 */
public final class StatsPopup implements PopupScene.Host {
    private static final String PREFS = "p5r_popup";
    private static StatsPopup current;
    private static int lastTab = PopupScene.TAB_LINKS;

    private final Activity act;
    private final Dialog dialog;
    private final boolean spanish;
    private final int[] combo;
    private final Set<Integer> held = new HashSet<Integer>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<String, Bitmap> portraits = new HashMap<String, Bitmap>();
    private final SharedPreferences prefs;
    private PopupScene scene;
    private Stage stage;
    private String shown = "";
    private boolean muted;

    /** Called from native code (and the Quick Menu): opens the pop-up, or closes it if it is open. */
    public static void toggle(final Activity act, final String dataRoot) {
        if (act == null || act.isFinishing()) return;
        act.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (current != null) {
                    // A second press while it is leaving, or if it could not draw, closes it at once.
                    if (current.scene.closing()) current.dialog.dismiss();
                    else current.press(PopupScene.KEY_BACK);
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
        Map<String, String> config = Launcher.readConfig(new File(Launcher.dataDir(), "config.txt"));
        String lang = config.get("language");
        if (lang == null) lang = "";
        lang = lang.toLowerCase(java.util.Locale.ROOT);
        spanish = lang.startsWith("es") || (!lang.startsWith("en")
                && java.util.Locale.getDefault().getLanguage().startsWith("es"));
        combo = GamepadRemapper.parseShortcut(config.get(GamepadRemapper.KEY_SHORTCUT_STATS),
                GamepadRemapper.DEFAULT_STATS);
        prefs = act.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        P5Feedback.loadMenuVolume(act);
        muted = prefs.getBoolean("muted", false);
        dialog = new Dialog(act, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen) {
            @Override
            public boolean dispatchKeyEvent(KeyEvent e) {
                return key(e) || super.dispatchKeyEvent(e);
            }
        };
    }

    private void open() {
        scene = new PopupScene(this, P5Theme.posterDisplay(), P5Theme.titleCondensed(), spanish);
        stage = new Stage(act);
        load();
        dialog.setContentView(stage);
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface d) {
                current = null;
                lastTab = scene.tab();
                handler.removeCallbacksAndMessages(null);
                portraits.clear();
                try {
                    QuickMenuOverlay.notifyClosed();
                } catch (Throwable ignored) {
                }
            }
        });
        // Not focusable while showing, so the system bars stay hidden.
        Window window = dialog.getWindow();
        if (window != null) window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        scene.open(now(), lastTab);
        dialog.show();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            QuickMenuOverlay.applyImmersive(window);
            window.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        }
        handler.postDelayed(refresh, 1000);
    }

    private static long now() {
        return android.os.SystemClock.uptimeMillis();
    }

    // ------------------------------------------------------------------ data

    private void load() {
        shown = snapshot();
        int day = -1, time = 0;
        try (BufferedReader in = new BufferedReader(new FileReader(new File(Launcher.dataDir(), "today.txt")))) {
            String[] p = in.readLine().trim().split(" ");
            day = Integer.parseInt(p[0]);
            time = Integer.parseInt(p[1]);
        } catch (Exception ignored) {
            // Not written yet.
        }
        if (day < 0 || day > 364) day = -1;
        List<Confidants.Entry> links = Confidants.read(spanish ? "MÁX" : "MAX", spanish ? "Historia" : "Story",
                spanish ? "¡LISTO!" : "READY!", spanish ? "faltan" : "to go");
        scene.setData(links, Confidants.social(), day, time);
    }

    // The game rewrites the files as the numbers change.
    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            if (!snapshot().equals(shown)) {
                load();
                stage.invalidate();
            }
            handler.postDelayed(this, 1000);
        }
    };

    private String snapshot() {
        StringBuilder sb = new StringBuilder();
        for (String name : new String[] {"confidants.txt", "social.txt", "today.txt"}) {
            try {
                sb.append(new String(Files.readAllBytes(new File(Launcher.dataDir(), name).toPath()),
                        StandardCharsets.UTF_8));
            } catch (Exception ignored) {
            }
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ portraits

    private static File portraitDir() {
        return new File(Launcher.dataDir(), "portraits");
    }

    @Override
    public Bitmap portrait(String key) {
        if (portraits.containsKey(key)) return portraits.get(key);
        Bitmap found = null;
        for (String ext : new String[] {".png", ".jpg", ".jpeg", ".webp"}) {
            File file = new File(portraitDir(), key + ext);
            if (!file.canRead()) continue;
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getPath(), options);
            options.inSampleSize = 1;
            while (options.outHeight / options.inSampleSize > 1100) options.inSampleSize *= 2;
            options.inJustDecodeBounds = false;
            found = BitmapFactory.decodeFile(file.getPath(), options);
            break;
        }
        portraits.put(key, found);
        return found;
    }

    @Override
    public void snap(final String key) {
        final File file = new File(portraitDir(), key + ".png");
        final long before = file.lastModified();
        ScreenshotHelper.requestPortrait(file);
        QuickMenuOverlay.takePortraitShot();
        handler.postDelayed(new Runnable() {
            private int tries = 0;

            @Override
            public void run() {
                if (file.lastModified() != before) {
                    portraits.remove(key);
                    scene.portraitTaken(now());
                    stage.invalidate();
                } else if (++tries < 16) {
                    handler.postDelayed(this, 250);
                } else {
                    ScreenshotHelper.requestPortrait(null);
                    scene.toast(spanish ? "No se pudo capturar" : "Could not snap the screen");
                    stage.invalidate();
                }
            }
        }, 250);
    }

    // ------------------------------------------------------------------ sound and closing

    @Override
    public void sfx(int id) {
        if (!muted) PopupSfx.play(id);
    }

    @Override
    public boolean muted() {
        return muted;
    }

    @Override
    public void toggleMute() {
        muted = !muted;
        prefs.edit().putBoolean("muted", muted).apply();
    }

    @Override
    public void closed() {
        // Asked for from inside a draw: dismiss once it has finished.
        handler.post(new Runnable() {
            @Override
            public void run() {
                if (dialog.isShowing()) dialog.dismiss();
            }
        });
    }

    // ------------------------------------------------------------------ input

    private void press(int key) {
        scene.key(key, now());
        stage.invalidate();
    }

    private boolean key(KeyEvent e) {
        int code = e.getKeyCode();
        if (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN
                || code == KeyEvent.KEYCODE_VOLUME_MUTE) {
            return false;
        }
        if (e.getAction() == KeyEvent.ACTION_UP) {
            held.remove(code);
            if (P5Views.isBackKey(code)) press(PopupScene.KEY_BACK);
            return true;
        }
        if (e.getAction() != KeyEvent.ACTION_DOWN) return true;
        held.add(code);
        // The opening combo closes the pop-up too.
        boolean closes = combo[0] > 0 && (combo[1] <= 0 ? code == combo[0]
                : (code == combo[0] && held.contains(combo[1])) || (code == combo[1] && held.contains(combo[0])));
        if (closes) {
            if (e.getRepeatCount() == 0) press(PopupScene.KEY_BACK);
            return true;
        }
        if (P5Views.isBackKey(code)) return true;  // acted on when released
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP:
                press(PopupScene.KEY_UP);
                break;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                press(PopupScene.KEY_DOWN);
                break;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                press(PopupScene.KEY_LEFT);
                break;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                press(PopupScene.KEY_RIGHT);
                break;
            case KeyEvent.KEYCODE_BUTTON_L1:
                press(PopupScene.KEY_TAB_PREV);
                break;
            case KeyEvent.KEYCODE_BUTTON_R1:
                press(PopupScene.KEY_TAB_NEXT);
                break;
            case KeyEvent.KEYCODE_BUTTON_X:
                if (e.getRepeatCount() == 0) press(PopupScene.KEY_SNAP);
                break;
            case KeyEvent.KEYCODE_BUTTON_Y:
                if (e.getRepeatCount() == 0) press(PopupScene.KEY_SORT);
                break;
            case KeyEvent.KEYCODE_BUTTON_A:
            case KeyEvent.KEYCODE_BUTTON_B:  // whichever of the two is not "back"
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                press(PopupScene.KEY_CONFIRM);
                break;
            default:
        }
        return true;
    }

    /** The full-screen view: dims the game and fits the 1600 x 720 card in the middle. */
    private final class Stage extends View {
        private float scale = 1f, left, top, downX, downY, lastY;
        private boolean dragging;

        Stage(Context c) {
            super(c);
        }

        @Override
        protected void onDraw(Canvas c) {
            long at = now();
            scale = Math.min(getWidth() * 0.97f / PopupScene.W, getHeight() * 0.96f / PopupScene.H);
            left = (getWidth() - PopupScene.W * scale) / 2f;
            top = (getHeight() - PopupScene.H * scale) / 2f;
            c.drawColor(Color.argb(scene.dimAlpha(at), 0, 0, 0));
            c.save();
            c.translate(left, top);
            c.scale(scale, scale);
            scene.draw(c, at);
            c.restore();
            // Every frame while things fly about, a few times a second once they settle.
            if (scene.busy(at)) postInvalidateOnAnimation();
            else postInvalidateDelayed(120);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            float x = (e.getX() - left) / scale, y = (e.getY() - top) / scale;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = x;
                    downY = lastY = y;
                    dragging = false;
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (dragging || Math.abs(y - downY) > 24) {
                        dragging = scene.drag(downX, y - lastY) || dragging;
                        lastY = y;
                        invalidate();
                    }
                    break;
                case MotionEvent.ACTION_UP:
                    if (!dragging && Math.abs(x - downX) < 40 && Math.abs(y - downY) < 40) {
                        scene.tap(x, y, now());
                        invalidate();
                    }
                    break;
                default:
            }
            return true;
        }
    }
}
