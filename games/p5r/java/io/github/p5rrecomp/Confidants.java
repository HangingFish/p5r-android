package io.github.p5rrecomp;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.List;

/** Confidant ranks and points, as the game last wrote them to confidants.txt. */
final class Confidants {
    static final class Entry {
        String name, progress;
    }

    // Indexed by the game's arcana number.
    private static final String[] NAMES = {null,
            "Igor", "Morgana", "Makoto", "Haru", "Yusuke", "Sojiro", "Ann", "Ryuji", "Akechi", "Futaba",
            "Chihaya", "Caroline & Justine", "Iwai", "Takemi", "Kawakami", "Ohya", "Shinya", "Hifumi",
            "Mishima", "Yoshida", "Sae"};
    private static final String[] ARCANA = {null,
            "Fool", "Magician", "Priestess", "Empress", "Emperor", "Hierophant", "Lovers", "Chariot",
            "Justice", "Hermit", "Fortune", "Strength", "Hanged Man", "Death", "Temperance", "Devil",
            "Tower", "Star", "Moon", "Sun", "Judgement"};

    static List<Entry> read(Launcher act) {
        return read(act.t("MÁX", "MAX"), act.t("Historia", "Story"), act.t("¡LISTO!", "READY!"),
                act.t("faltan", "to go"));
    }

    static List<Entry> read(String max, String story, String ready, String toGo) {
        List<Entry> out = new ArrayList<Entry>();
        File file = new File(Launcher.dataDir(), "confidants.txt");
        try (BufferedReader in = new BufferedReader(new FileReader(file))) {
            for (String line = in.readLine(); line != null; line = in.readLine()) {
                String[] p = line.trim().split(" ");
                if (p.length != 5) continue;
                int id = Integer.parseInt(p[0]), arcana = Integer.parseInt(p[1]);
                int rank = Integer.parseInt(p[2]), points = Integer.parseInt(p[3]), need = Integer.parseInt(p[4]);
                Entry e = new Entry();
                if (arcana > 0 && arcana < NAMES.length) e.name = NAMES[arcana] + " · " + ARCANA[arcana];
                else if (arcana == 29) e.name = "Kasumi · Faith";
                else if (arcana == 30) e.name = "Maruki · Councillor";
                else e.name = "Arcana " + arcana;
                e.name += "  #" + id;
                String head = "RANK " + rank + "  ·  ";
                if (rank >= 10) e.progress = head + max;
                else if (need == 0) e.progress = head + story;
                else if (points >= need) e.progress = head + points + "/" + need + " pts · " + ready;
                else e.progress = head + points + "/" + need + " pts · " + (need - points) + " " + toGo;
                out.add(e);
            }
        } catch (Exception ignored) {
            // No file yet, or one that cannot be read: nothing to show.
        }
        return out;
    }
}
