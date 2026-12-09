/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab.learn;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

/**
 * Saved learning progress: stars per lesson, XP, badges and best times.
 * Stored with Java's built-in Preferences (the registry on Windows), so no files to manage.
 */
public final class Progress {

    public static final int XP_PER_LEVEL = 300;

    private final Preferences p;

    /** Where progress is kept; a video recording (AutoPlay, PromoPlay) sets another place with this property. */
    public static final String NODE_PROPERTY = "protocollab.progress";

    public Progress() {
        this(Preferences.userRoot().node(System.getProperty(NODE_PROPERTY, "digimetz/protocollab/progress")));
    }

    /** For tests: progress kept under a separate node. */
    public Progress(Preferences node) {
        this.p = node;
    }

    public int stars(String lessonId) {
        return p.getInt("stars." + lessonId, 0);
    }

    public boolean completed(String lessonId) {
        return stars(lessonId) > 0;
    }

    public int xp() {
        return p.getInt("xp", 0);
    }

    public int level() {
        return 1 + xp() / XP_PER_LEVEL;
    }

    /** XP earned inside the current level. */
    public int xpInLevel() {
        return xp() % XP_PER_LEVEL;
    }

    public Set<String> badges() {
        Set<String> s = new LinkedHashSet<String>();
        for (String b : p.get("badges", "").split(",")) {
            if (!b.trim().isEmpty()) {
                s.add(b.trim());
            }
        }
        return s;
    }

    public long bestTime(String lessonId) {
        return p.getLong("best." + lessonId, 0);
    }

    public boolean sounds() {
        return p.getBoolean("sounds", true);
    }

    public void setSounds(boolean on) {
        p.putBoolean("sounds", on);
        flush();
    }

    public void addXp(int amount) {
        p.putInt("xp", Math.max(0, xp() + amount));
        flush();
    }

    /**
     * Records a finished lesson. Stars only ever go up. Returns the XP awarded:
     * the first finish pays by stars; replays pay only for stars gained.
     */
    public int finish(Lesson les, int stars, long timeMs) {
        int before = stars(les.id);
        int award = 0;
        if (stars > before) {
            award = les.xp * (stars - before) / 3;
            p.putInt("stars." + les.id, stars);
        }
        if (les.timed && timeMs > 0) {
            long best = bestTime(les.id);
            if (best == 0 || timeMs < best) {
                p.putLong("best." + les.id, timeMs);
            }
        }
        addXp(award);
        return award;
    }

    /** Returns true if the badge is new. */
    public boolean addBadge(String id) {
        Set<String> s = badges();
        if (!s.add(id)) {
            return false;
        }
        StringBuilder sb = new StringBuilder();
        for (String b : s) {
            sb.append(sb.length() > 0 ? "," : "").append(b);
        }
        p.put("badges", sb.toString());
        flush();
        return true;
    }

    public void reset() {
        try {
            boolean snd = sounds();
            p.clear();
            p.putBoolean("sounds", snd);
        } catch (BackingStoreException ignored) {
            // nothing saved, nothing to clear
        }
        flush();
    }

    private void flush() {
        try {
            p.flush();
        } catch (BackingStoreException ignored) {
            // best effort: progress stays in memory for this session
        }
    }
}
