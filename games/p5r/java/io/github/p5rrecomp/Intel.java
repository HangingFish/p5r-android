package io.github.p5rrecomp;

/**
 * Where and when each Confidant can be met in Persona 5 Royal, from public guides, plus the date maths.
 * Guides disagree in places and story days, exams and rain can override this, so treat it as the usual pattern.
 * A "day" is the game's own count, where April 1 (a Friday) is 0.
 */
final class Intel {
    static final int DAY = 0, NIGHT = 1, STORY = 2;
    // Weekday bits, Sunday first.
    private static final int SUN = 1, MON = 2, TUE = 4, WED = 8, THU = 16, FRI = 32, SAT = 64, ALL = 127;

    private static final int[] MONTH_DAYS = {30, 31, 30, 31, 31, 30, 31, 30, 31, 31, 28, 31};
    static final String[] WEEKDAY = {"SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT"};

    final int slot, days, last;
    final boolean rainOk;
    final String place, dayOff, perk, note;

    private Intel(int slot, int days, boolean rainOk, int last, String place, String dayOff, String perk,
            String note) {
        this.slot = slot;
        this.days = days;
        this.rainOk = rainOk;
        this.last = last;
        this.place = place;
        this.dayOff = dayOff;
        this.perk = perk;
        this.note = note;
    }

    private static Intel at(int slot, int days, String place, String perk) {
        return new Intel(slot, days, true, 364, place, null, perk, null);
    }

    private Intel dry() {
        return new Intel(slot, days, false, last, place, dayOff, perk, note);
    }

    private Intel off(String where) {
        return new Intel(slot, days, rainOk, last, place, where, perk, note);
    }

    private Intel note(String text) {
        return new Intel(slot, days, rainOk, last, place, dayOff, perk, text);
    }

    private Intel until(int month, int date) {
        return new Intel(slot, days, rainOk, dayOf(month, date), place, dayOff, perk, note);
    }

    /** By the game's arcana number; null for one this table does not know. */
    static Intel of(int arcana) {
        switch (arcana) {
            case 1: return at(STORY, 0, "Velvet Room", "More room for Personas and better fusions");
            case 2: return at(STORY, 0, "Leblanc attic", "Infiltration tools and party support");
            case 3: return at(DAY, TUE | THU | SAT | SUN, "Shujin 3F, by Student Council",
                    "Shadow analysis and battle support").off("Shujin front gate");
            case 4: return at(DAY, ALL & ~SUN, "Shujin rooftop", "Home-grown items from her planters").dry();
            case 5: return at(DAY, ALL, "Shibuya underground walkway", "Copies Skill Cards");
            case 6: return at(NIGHT, ALL & ~WED, "Cafe Leblanc counter", "Better coffee and curry")
                    .note("Stops at rank 4 until Futaba's Palace is done");
            case 7: return at(DAY, MON | TUE | WED | FRI | SUN, "Shibuya underground mall",
                    "Negotiation help and follow-ups");
            case 8: return at(DAY, ALL, "Shujin, by the classroom stairs", "Follow-ups and Insta-kill")
                    .off("Shibuya Central St. arcade");
            case 9: return at(NIGHT, ALL & ~SUN, "Penguin Sniper, Kichijoji", "Battle and negotiation perks")
                    .note("Reach rank 8 before 11/20. Some guides add Sundays").until(11, 19);
            case 10: return at(DAY, WED | THU | SAT | SUN, "Outside Leblanc, Yongen-Jaya",
                    "Stronger navigator support").dry();
            case 11: return at(NIGHT, TUE | THU | SAT | SUN, "Shinjuku red-light district",
                    "Fortunes that boost stats, money, bonds").dry();
            case 12: return at(STORY, 0, "Velvet Room", "Fuse Personas above your level")
                    .note("Ranks up by finishing their fusion requests");
            case 13: return at(NIGHT, THU | SAT | SUN, "Untouchable, Shibuya", "Custom guns and discounts");
            case 14: return at(DAY, ALL, "Her clinic, Yongen-Jaya", "Better medicine at the clinic");
            case 15: return at(NIGHT, FRI | SAT, "Call her from Leblanc's phone", "Free time back at night");
            case 16: return at(NIGHT, ALL, "Crossroads bar, Shinjuku", "Keeps Palace security down");
            case 17: return at(DAY, MON | TUE | THU | SAT, "Arcade, Akihabara", "Gun skills like Down Shot");
            case 18: return at(NIGHT, MON | WED | SAT | SUN, "Church in Kanda", "Swap party members in battle");
            case 19: return at(NIGHT, ALL, "Shibuya, later Shinjuku / Akiba", "EXP for benched members")
                    .note("Needs his Mementos requests done");
            case 20: return at(NIGHT, SUN, "Shibuya Station Square", "Stronger negotiation")
                    .note("Sundays and some holidays, until 11/13").dry().until(11, 13);
            case 21: return at(STORY, 0, "Story events", "Ranks up as the story moves");
            case 29: return at(DAY, WED, "Kichijoji", "Raises max HP")
                    .note("Wed in Jun to Dec, rarely Thu/Sun. Rank 5 by 12/18").dry().until(12, 18);
            case 30: return at(DAY, MON | TUE | WED | FRI, "Counselor's office, Shujin 1F", "SP perks")
                    .note("Reach rank 9 by 11/18").until(11, 18);
            default: return null;
        }
    }

    static int weekday(int day) {
        return (day + 5) % 7;
    }

    /** Calendar month (1 to 12) and date of a game day. */
    static int[] monthDate(int day) {
        int left = Math.max(0, day), i = 0;
        while (i < 11 && left >= MONTH_DAYS[i]) left -= MONTH_DAYS[i++];
        return new int[] {(i + 3) % 12 + 1, left + 1};
    }

    static int dayOf(int month, int date) {
        int day = date - 1;
        for (int i = 0; i < (month + 8) % 12; i++) day += MONTH_DAYS[i];
        return day;
    }

    static String label(int day) {
        int[] md = monthDate(day);
        return md[0] + "/" + md[1];
    }

    boolean freeOn(int day) {
        return slot != STORY && day <= last && (days & (1 << weekday(day))) != 0;
    }

    /** True if the weekday pattern alone allows it, for when the date is not known. */
    boolean freeOnWeekday(int weekday) {
        return slot != STORY && (days & (1 << weekday)) != 0;
    }

    /** Whether today's slot is still ahead. Times 5 and 6 are the evening. */
    boolean openToday(int time) {
        return slot == NIGHT ? time <= 5 : time <= 4;
    }

    /** The next day they can be met, counting today if there is still time; -1 if there is none. */
    int nextFree(int today, int time) {
        for (int day = openToday(time) ? today : today + 1; day <= Math.min(last, today + 45); day++)
            if (freeOn(day)) return day;
        return -1;
    }
}
