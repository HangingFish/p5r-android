package io.github.p5rrecomp;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.List;

/** Confidant ranks and social stats, as the game last wrote them to confidants.txt and social.txt. */
final class Confidants {
    static final class Entry {
        String name, person, arcanaName, progress;
        int arcana, rank, points, need;
    }

    static final class Stat {
        String name, title;
        int level, points, have, need;  // have/need: progress inside the current level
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

    // The game's own order of the five stats.
    private static final String[] STATS = {"Knowledge", "Charm", "Proficiency", "Guts", "Kindness"};
    private static final String[][] TITLES = {
            {"Oblivious", "Learned", "Scholarly", "Encyclopedic", "Erudite"},
            {"Existent", "Head-turning", "Suave", "Charismatic", "Debonair"},
            {"Bumbling", "Decent", "Skilled", "Masterful", "Transcendent"},
            {"Milquetoast", "Bold", "Staunch", "Dauntless", "Lionhearted"},
            {"Inoffensive", "Considerate", "Empathetic", "Selfless", "Angelic"}};

    static List<Entry> read(Launcher act) {
        return read(act.t("MÁX", "MAX"), act.t("Historia", "Story"), act.t("¡LISTO!", "READY!"),
                act.t("faltan", "to go"));
    }

    static List<Entry> read(String max, String story, String ready, String toGo) {
        List<Entry> out = new ArrayList<Entry>();
        for (int[] p : numbers("confidants.txt", 5)) {
            int id = p[0], arcana = p[1];
            Entry e = new Entry();
            e.arcana = arcana;
            e.rank = p[2];
            e.points = p[3];
            e.need = p[4];
            if (arcana > 0 && arcana < NAMES.length) {
                e.person = NAMES[arcana];
                e.arcanaName = ARCANA[arcana];
            } else if (arcana == 29) {
                e.person = "Kasumi";
                e.arcanaName = "Faith";
            } else if (arcana == 30) {
                e.person = "Maruki";
                e.arcanaName = "Councillor";
            } else {
                e.person = "#" + id;
                e.arcanaName = "Arcana " + arcana;
            }
            e.name = e.person + " · " + e.arcanaName + "  #" + id;
            String head = "RANK " + e.rank + "  ·  ";
            if (e.rank >= 10) e.progress = head + max;
            else if (e.need == 0) e.progress = head + story;
            else if (e.points >= e.need) e.progress = head + e.points + "/" + e.need + " pts · " + ready;
            else e.progress = head + e.points + "/" + e.need + " pts · " + (e.need - e.points) + " " + toGo;
            out.add(e);
        }
        return out;
    }

    /** Lines are: stat, total points, then the points each of levels 2 to 5 costs. */
    static List<Stat> social() {
        List<Stat> out = new ArrayList<Stat>();
        for (int[] p : numbers("social.txt", 6)) {
            if (p[0] < 0 || p[0] >= STATS.length) continue;
            Stat s = new Stat();
            s.name = STATS[p[0]];
            s.points = p[1];
            int left = s.points, level = 1;
            while (level < 5 && left >= p[1 + level]) {
                left -= p[1 + level];
                level++;
            }
            s.level = level;
            s.title = TITLES[p[0]][level - 1];
            s.have = left;
            s.need = level < 5 ? p[1 + level] : 0;
            out.add(s);
        }
        return out;
    }

    private static List<int[]> numbers(String name, int count) {
        List<int[]> out = new ArrayList<int[]>();
        File file = new File(Launcher.dataDir(), name);
        try (BufferedReader in = new BufferedReader(new FileReader(file))) {
            for (String line = in.readLine(); line != null; line = in.readLine()) {
                String[] p = line.trim().split(" ");
                if (p.length != count) continue;
                int[] v = new int[count];
                for (int i = 0; i < count; i++) v[i] = Integer.parseInt(p[i]);
                out.add(v);
            }
        } catch (Exception ignored) {
            // No file yet, or one that cannot be read: nothing to show.
        }
        return out;
    }
}
