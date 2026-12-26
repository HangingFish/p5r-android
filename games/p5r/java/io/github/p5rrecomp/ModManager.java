package io.github.p5rrecomp;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.net.Uri;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Mods screen over <data>/mods: on/off (the "_" prefix), load order (order.txt) and ZIP import. */
final class ModManager {
    private static final int THEME = android.R.style.Theme_Material_Dialog_Alert;
    private static final String ORDER = "order.txt";
    private static final List<String> MARKERS = Arrays.asList(
            "romfs", "exefs", "CPK", "cpk", "sound", "movie", "field", "app_config");

    static final class Mod {
        File dir;
        String name;
        boolean on, usable;
        final Map<String, Integer> lost = new TreeMap<String, Integer>();
    }

    static File root() { return new File(Launcher.dataDir(), "mods"); }

    static void show(final Launcher act) {
        if (!act.hasAccess()) { act.askAccess(); return; }
        LinearLayout list = new LinearLayout(act);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(act.dp(20), act.dp(8), act.dp(20), act.dp(8));
        ScrollView scroll = new ScrollView(act);
        scroll.addView(list);
        render(act, list);
        new AlertDialog.Builder(act, THEME)
                .setTitle("Mods")
                .setView(scroll)
                .setPositiveButton(act.t("Cerrar", "Close"), null)
                .setNeutralButton(act.t("Importar ZIP", "Import ZIP"), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        act.pick(Launcher.PICK_MOD, "*/*", false);
                    }
                })
                .show();
    }

    // Same order as the game (mod_order.h): order.txt first, then unlisted mods by name; the last one wins.
    static List<Mod> scan() {
        List<Mod> mods = new ArrayList<Mod>();
        File[] dirs = root().listFiles();
        if (dirs == null) return mods;
        for (File d : dirs) {
            String n = d.getName();
            if (!d.isDirectory() || n.startsWith(".") || n.equals("romfs") || n.equals("exefs")) continue;
            Mod m = new Mod();
            m.dir = d;
            m.on = !n.startsWith("_");
            m.name = n.replaceFirst("^_+", "");
            for (String k : MARKERS) if (new File(d, k).isDirectory()) m.usable = true;
            mods.add(m);
        }
        final List<String> order = readOrder();
        Collections.sort(mods, new Comparator<Mod>() {
            @Override
            public int compare(Mod a, Mod b) {
                int byRank = rank(order, a.name) - rank(order, b.name);
                return byRank != 0 ? byRank : a.name.compareTo(b.name);
            }
        });
        findConflicts(mods);
        return mods;
    }

    private static int rank(List<String> order, String name) {
        int i = order.indexOf(name);
        return i < 0 ? order.size() : i;
    }

    private static void findConflicts(List<Mod> mods) {
        Map<String, List<Mod>> owners = new HashMap<String, List<Mod>>();
        for (Mod m : mods) {
            if (!m.on || !m.usable) continue;
            File romfs = new File(m.dir, "romfs");
            boolean hasRomfs = romfs.isDirectory();
            List<String> files = new ArrayList<String>();
            collect(hasRomfs ? romfs : m.dir, "", files);
            if (hasRomfs) collect(new File(m.dir, "exefs"), "exefs/", files);
            for (String f : files) {
                if (!hasRomfs && f.indexOf('/') < 0) continue; // readme files and the like
                String key = f.toLowerCase(Locale.ROOT);
                List<Mod> list = owners.get(key);
                if (list == null) owners.put(key, list = new ArrayList<Mod>());
                list.add(m);
            }
        }
        for (List<Mod> list : owners.values()) {
            Mod winner = list.get(list.size() - 1);
            for (Mod m : list) {
                if (m == winner) continue;
                Integer count = m.lost.get(winner.name);
                m.lost.put(winner.name, count == null ? 1 : count + 1);
            }
        }
    }

    private static void collect(File dir, String prefix, List<String> out) {
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File c : children) {
            if (c.isDirectory()) collect(c, prefix + c.getName() + "/", out);
            else out.add(prefix + c.getName());
        }
    }

    private static void render(final Launcher act, final LinearLayout list) {
        list.removeAllViews();
        final List<Mod> mods = scan();
        text(act, list, act.t("Los mods de abajo ganan. Los cambios se aplican al iniciar el juego.",
                "Mods lower in the list win. Changes apply the next time the game starts."));
        if (mods.isEmpty()) text(act, list, act.t("Aún no hay mods.", "No mods yet."));
        if (new File(root(), "romfs").isDirectory() || new File(root(), "exefs").isDirectory())
            text(act, list, act.t("Los archivos en mods/romfs o mods/exefs siempre están activos.",
                    "Files in mods/romfs or mods/exefs are always on."));

        for (int i = 0; i < mods.size(); i++) {
            final Mod m = mods.get(i);
            final int at = i;
            LinearLayout row = new LinearLayout(act);
            CheckBox box = new CheckBox(act);
            box.setText(m.name);
            box.setChecked(m.on);
            box.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    toggle(act, m);
                    render(act, list);
                }
            });
            row.addView(box, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
            row.addView(arrow(act, list, mods, at, at - 1, "▲"));
            row.addView(arrow(act, list, mods, at, at + 1, "▼"));
            list.addView(row);

            if (!m.usable) {
                text(act, list, act.t("Ignorado: falta la carpeta romfs, exefs o CPK",
                        "Ignored by the game: no romfs, exefs or CPK folder inside"));
            }
            for (Map.Entry<String, Integer> e : m.lost.entrySet()) {
                text(act, list, "⚠ " + e.getValue() + act.t(" archivo(s) reemplazado(s) por ",
                        " file(s) overridden by ") + e.getKey());
            }
        }
    }

    static void toggle(Launcher act, Mod m) {
        File to = new File(root(), m.on ? "_" + m.name : m.name);
        if (to.exists() || !m.dir.renameTo(to)) {
            toast(act, act.t("No se pudo renombrar la carpeta", "Could not rename the folder"));
        }
    }

    private static Button arrow(final Launcher act, final LinearLayout list, final List<Mod> mods,
                                final int from, final int to, String label) {
        Button b = new Button(act);
        b.setText(label);
        b.setEnabled(to >= 0 && to < mods.size());
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Collections.swap(mods, from, to);
                writeOrder(act, mods);
                render(act, list);
            }
        });
        return b;
    }

    private static void text(Launcher act, LinearLayout list, String value) {
        TextView view = new TextView(act);
        view.setText(value);
        view.setTextSize(13);
        view.setPadding(0, act.dp(4), 0, act.dp(4));
        list.addView(view);
    }

    private static void toast(Launcher act, String message) {
        Toast.makeText(act, message, Toast.LENGTH_LONG).show();
    }

    private static List<String> readOrder() {
        List<String> order = new ArrayList<String>();
        File file = new File(root(), ORDER);
        if (!file.isFile()) return order;
        try (InputStream in = new FileInputStream(file)) {
            byte[] data = new byte[(int) file.length()];
            int n = 0, r;
            while (n < data.length && (r = in.read(data, n, data.length - n)) > 0) n += r;
            for (String line : new String(data, 0, n, "UTF-8").split("\r?\n")) {
                if (!line.isEmpty()) order.add(line);
            }
        } catch (IOException ignored) {
            // unreadable order file: fall back to name order
        }
        return order;
    }

    static void writeOrder(Launcher act, List<Mod> mods) {
        StringBuilder s = new StringBuilder();
        for (Mod m : mods) s.append(m.name).append('\n');
        try (OutputStream out = new FileOutputStream(new File(root(), ORDER))) {
            out.write(s.toString().getBytes("UTF-8"));
        } catch (IOException e) {
            toast(act, act.t("No se pudo guardar el orden", "Could not save the order"));
        }
    }

    static void importZip(final Launcher act, final Uri uri) {
        final AlertDialog busy = new AlertDialog.Builder(act, THEME)
                .setMessage(act.t("Importando…", "Importing…")).setCancelable(false).show();
        new Thread(new Runnable() {
            @Override
            public void run() {
                String result;
                try {
                    result = act.t("Instalado: ", "Installed: ") + unzip(act, uri);
                } catch (Exception e) {
                    result = act.t("Error al importar: ", "Import failed: ") + e.getMessage();
                }
                final String message = result;
                act.runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (act.isFinishing() || act.isDestroyed()) return;
                        busy.dismiss();
                        toast(act, message);
                        if (!PhantomMenu.refreshIfOpen()) show(act);
                    }
                });
            }
        }).start();
    }

    // Extracts into a hidden folder first, so a failed import never leaves half a mod behind.
    private static String unzip(Launcher act, Uri uri) throws IOException {
        String name = act.displayName(uri).replaceAll("(?i)\\.zip$", "").replaceFirst("^[._]+", "").trim();
        if (name.isEmpty() || name.equals("romfs") || name.equals("exefs") || name.contains("/")) name = "mod";
        File target = new File(root(), name);
        if (target.exists() || new File(root(), "_" + name).exists())
            throw new IOException("a mod named " + name + " already exists");
        File tmp = new File(root(), ".import");
        delete(tmp);
        if (!tmp.mkdirs()) throw new IOException("cannot create the mods folder");
        int count = 0;
        try (InputStream in = act.getContentResolver().openInputStream(uri);
             ZipInputStream zip = new ZipInputStream(in)) {
            String base = tmp.getCanonicalPath() + File.separator;
            byte[] buffer = new byte[1 << 16];
            for (ZipEntry e; (e = zip.getNextEntry()) != null; ) {
                if (e.isDirectory()) continue;
                String[] parts = e.getName().replace('\\', '/').split("/");
                int from = 0;
                while (from < parts.length && !MARKERS.contains(parts[from])) from++;
                if (from >= parts.length - 1) continue; // not inside a mod folder
                File out = tmp;
                for (int i = from; i < parts.length; i++) out = new File(out, parts[i]);
                if (!out.getCanonicalPath().startsWith(base)) throw new IOException("unsafe path in ZIP");
                out.getParentFile().mkdirs();
                try (OutputStream os = new FileOutputStream(out)) {
                    for (int n; (n = zip.read(buffer)) > 0; ) os.write(buffer, 0, n);
                }
                count++;
            }
            if (count == 0) throw new IOException("no romfs, exefs or CPK folder in this ZIP");
            if (!tmp.renameTo(target)) throw new IOException("could not move the mod into place");
        } finally {
            delete(tmp);
        }
        return name;
    }

    private static void delete(File f) {
        File[] children = f.listFiles();
        if (children != null) for (File c : children) delete(c);
        f.delete();
    }
}
