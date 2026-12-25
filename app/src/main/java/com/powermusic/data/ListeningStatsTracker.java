package com.powermusic.data;

import android.content.Context;
import android.content.SharedPreferences;
import com.powermusic.model.Track;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Tracks local playback statistics (listening minutes, top track, top artist, and codec/format distribution).
 */
public final class ListeningStatsTracker {
    private static final String PREFS_NAME = "neon_wave_listening_stats";
    private static final String KEY_TOTAL_SECONDS = "total_listen_sec";
    private static final String KEY_TOTAL_PLAYS = "total_plays";
    private static final String KEY_TRACK_PLAYS_PREFIX = "track_plays_";
    private static final String KEY_TRACK_TITLE_PREFIX = "track_title_";
    private static final String KEY_ARTIST_PLAYS_PREFIX = "artist_plays_";
    private static final String KEY_FORMAT_PLAYS_PREFIX = "format_plays_";
    /** Saturation caps: counters never overflow or grow without bound. */
    static final int MAX_COUNT = 999_999_999;
    static final long MAX_TOTAL_SECONDS = 3_155_760_000L; // ~100 years
    static final long MAX_DELTA_SECONDS = 3_600L;
    static final int MAX_PREF_ENTRIES = 2_000;
    static final int MAX_FORMAT_ENTRIES = 64;
    private static final int MAX_TITLE_LEN = 200;
    private static final int MAX_ARTIST_LEN = 200;
    private static final int MAX_FORMAT_LEN = 32;

    public static final class InsightsSummary {
        public final long totalListeningSeconds;
        public final int totalPlays;
        public final String topTrackTitle;
        public final int topTrackPlays;
        public final String topArtistName;
        public final int topArtistPlays;
        public final Map<String, Integer> formatCounts;

        public InsightsSummary(
                long totalListeningSeconds,
                int totalPlays,
                String topTrackTitle,
                int topTrackPlays,
                String topArtistName,
                int topArtistPlays,
                Map<String, Integer> formatCounts) {
            this.totalListeningSeconds = totalListeningSeconds;
            this.totalPlays = totalPlays;
            this.topTrackTitle = topTrackTitle;
            this.topTrackPlays = topTrackPlays;
            this.topArtistName = topArtistName;
            this.topArtistPlays = topArtistPlays;
            this.formatCounts = Collections.unmodifiableMap(formatCounts);
        }
    }

    private final SharedPreferences prefs;

    public ListeningStatsTracker(Context context) {
        this.prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public void recordTrackStarted(Track track) {
        if (track == null || track.getId() == null || track.getId().isEmpty()) return;
        String id = track.getId();
        if (id.length() > 512) id = id.substring(0, 512);
        String artist = track.getArtist() != null && !track.getArtist().trim().isEmpty()
                ? track.getArtist().trim()
                : "Unknown Artist";
        if (artist.length() > MAX_ARTIST_LEN) artist = artist.substring(0, MAX_ARTIST_LEN);
        // No invented format: an unknown format is simply not counted.
        String format = track.getFormat() != null ? track.getFormat().trim() : "";
        if (format.length() > MAX_FORMAT_LEN) format = format.substring(0, MAX_FORMAT_LEN);
        format = format.toUpperCase(Locale.US);
        String title = track.getTitle() != null ? track.getTitle() : id;
        if (title.length() > MAX_TITLE_LEN) title = title.substring(0, MAX_TITLE_LEN);

        try {
        int totalPlays = nextCount(KEY_TOTAL_PLAYS);
        SharedPreferences.Editor ed = prefs.edit();
        ed.putInt(KEY_TOTAL_PLAYS, totalPlays);
        ed.putInt(KEY_TRACK_PLAYS_PREFIX + id, nextCount(KEY_TRACK_PLAYS_PREFIX + id));
        ed.putString(KEY_TRACK_TITLE_PREFIX + id, title);
        ed.putInt(KEY_ARTIST_PLAYS_PREFIX + artist, nextCount(KEY_ARTIST_PLAYS_PREFIX + artist));
        if (!format.isEmpty()) {
            ed.putInt(KEY_FORMAT_PLAYS_PREFIX + format, nextCount(KEY_FORMAT_PLAYS_PREFIX + format));
        }
        ed.apply();
        // getAll() copies every entry; only sweep periodically.
        if ((totalPlays & 31) == 0) {
            pruneIfNeeded();
        }
        } catch (ClassCastException ignored) {
            // Corrupt pref types must never crash playback bookkeeping.
        }
    }

    private int nextCount(String key) {
        int current = prefs.getInt(key, 0);
        if (current < 0) current = 0;
        return current >= MAX_COUNT ? MAX_COUNT : current + 1;
    }

    /**
     * Bounds pref growth past {@link #MAX_PREF_ENTRIES}: drops the
     * least-played half of per-track AND per-artist entries (formats are
     * few and length-capped at write time).
     */
    private void pruneIfNeeded() {
        Map<String, ?> all = prefs.getAll();
        if (all.size() <= MAX_PREF_ENTRIES) return;
        SharedPreferences.Editor ed = prefs.edit();
        pruneLeastPlayedHalf(all, KEY_TRACK_PLAYS_PREFIX, KEY_TRACK_TITLE_PREFIX, ed);
        pruneLeastPlayedHalf(all, KEY_ARTIST_PLAYS_PREFIX, null, ed);
        ed.apply();
    }

    private static void pruneLeastPlayedHalf(Map<String, ?> all, String prefix,
                                             String companionPrefix,
                                             SharedPreferences.Editor ed) {
        List<Map.Entry<String, ?>> entries = new ArrayList<>();
        for (Map.Entry<String, ?> e : all.entrySet()) {
            if (e.getKey().startsWith(prefix) && e.getValue() instanceof Integer) {
                entries.add(e);
            }
        }
        entries.sort((a, b) -> Integer.compare((Integer) a.getValue(), (Integer) b.getValue()));
        int removeCount = entries.size() / 2;
        for (int i = 0; i < removeCount; i++) {
            String key = entries.get(i).getKey();
            ed.remove(key);
            if (companionPrefix != null) {
                ed.remove(companionPrefix + key.substring(prefix.length()));
            }
        }
    }

    public void addListeningSeconds(long deltaSeconds) {
        if (deltaSeconds <= 0L) return;
        // A single tick can never legitimately add hours (e.g. after the
        // process was frozen); cap it instead of inflating the total.
        long delta = Math.min(deltaSeconds, MAX_DELTA_SECONDS);
        try {
            long current = Math.max(0L, prefs.getLong(KEY_TOTAL_SECONDS, 0L));
            long total = Math.min(MAX_TOTAL_SECONDS, current + delta);
            prefs.edit().putLong(KEY_TOTAL_SECONDS, total).apply();
        } catch (ClassCastException ignored) {
            // Corrupt pref type: ignore rather than crash.
        }
    }

    public InsightsSummary buildSummary() {
        Map<String, ?> all = prefs.getAll();
        long totalSec = 0L;
        int totalPlays = 0;
        try {
            totalSec = Math.min(MAX_TOTAL_SECONDS,
                    Math.max(0L, prefs.getLong(KEY_TOTAL_SECONDS, 0L)));
            totalPlays = Math.min(MAX_COUNT, Math.max(0, prefs.getInt(KEY_TOTAL_PLAYS, 0)));
        } catch (ClassCastException ignored) {
            // Fall through with zeroes; per-entry values below are type-checked.
        }

        String topTrack = "-";
        int topTrackPlays = 0;
        String topArtist = "-";
        int topArtistPlays = 0;
        Map<String, Integer> formats = new LinkedHashMap<>();

        for (Map.Entry<String, ?> entry : all.entrySet()) {
            String k = entry.getKey();
            Object v = entry.getValue();
            if (!(v instanceof Integer)) continue;
            int count = Math.min(MAX_COUNT, (Integer) v);
            if (count <= 0) continue;
            if (k.startsWith(KEY_TRACK_PLAYS_PREFIX)) {
                if (count > topTrackPlays) {
                    topTrackPlays = count;
                    String id = k.substring(KEY_TRACK_PLAYS_PREFIX.length());
                    Object titleVal = all.get(KEY_TRACK_TITLE_PREFIX + id);
                    topTrack = titleVal instanceof String ? (String) titleVal : id;
                }
            } else if (k.startsWith(KEY_ARTIST_PLAYS_PREFIX)) {
                if (count > topArtistPlays) {
                    topArtistPlays = count;
                    topArtist = k.substring(KEY_ARTIST_PLAYS_PREFIX.length());
                }
            } else if (k.startsWith(KEY_FORMAT_PLAYS_PREFIX)) {
                String formatName = k.substring(KEY_FORMAT_PLAYS_PREFIX.length());
                if (formats.size() < MAX_FORMAT_ENTRIES || formats.containsKey(formatName)) {
                    formats.put(formatName, count);
                }
            }
        }

        return new InsightsSummary(
                totalSec,
                totalPlays,
                topTrack,
                topTrackPlays,
                topArtist,
                topArtistPlays,
                formats
        );
    }

    public void resetStats() {
        prefs.edit().clear().apply();
    }
}
