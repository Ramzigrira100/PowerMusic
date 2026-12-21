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
        String format = track.getFormat() != null && !track.getFormat().trim().isEmpty()
                ? track.getFormat().trim()
                : "AUDIO";
        format = format.toUpperCase(Locale.US);

        try {
        SharedPreferences.Editor ed = prefs.edit();
        ed.putInt(KEY_TOTAL_PLAYS, prefs.getInt(KEY_TOTAL_PLAYS, 0) + 1);
        ed.putInt(KEY_TRACK_PLAYS_PREFIX + id, prefs.getInt(KEY_TRACK_PLAYS_PREFIX + id, 0) + 1);
        ed.putString(KEY_TRACK_TITLE_PREFIX + id,
                track.getTitle() != null ? track.getTitle() : id);
        ed.putInt(KEY_ARTIST_PLAYS_PREFIX + artist, prefs.getInt(KEY_ARTIST_PLAYS_PREFIX + artist, 0) + 1);
        ed.putInt(KEY_FORMAT_PLAYS_PREFIX + format, prefs.getInt(KEY_FORMAT_PLAYS_PREFIX + format, 0) + 1);
        ed.apply();
        pruneIfNeeded();
        } catch (ClassCastException ignored) {
            // Corrupt pref types must never crash playback bookkeeping.
        }
    }

    /** Bounds pref growth: drops the least-played half of per-track entries past the cap. */
    private void pruneIfNeeded() {
        Map<String, ?> all = prefs.getAll();
        if (all.size() <= 2000) return;
        List<Map.Entry<String, ?>> trackPlays = new ArrayList<>();
        for (Map.Entry<String, ?> e : all.entrySet()) {
            if (e.getKey().startsWith(KEY_TRACK_PLAYS_PREFIX) && e.getValue() instanceof Integer) {
                trackPlays.add(e);
            }
        }
        trackPlays.sort((a, b) -> Integer.compare((Integer) a.getValue(), (Integer) b.getValue()));
        SharedPreferences.Editor ed = prefs.edit();
        int removeCount = trackPlays.size() / 2;
        for (int i = 0; i < removeCount; i++) {
            String key = trackPlays.get(i).getKey();
            ed.remove(key);
            ed.remove(KEY_TRACK_TITLE_PREFIX + key.substring(KEY_TRACK_PLAYS_PREFIX.length()));
        }
        ed.apply();
    }

    public void addListeningSeconds(long deltaSeconds) {
        if (deltaSeconds <= 0L) return;
        try {
            long total = prefs.getLong(KEY_TOTAL_SECONDS, 0L) + deltaSeconds;
            prefs.edit().putLong(KEY_TOTAL_SECONDS, Math.max(0L, total)).apply();
        } catch (ClassCastException ignored) {
            // Corrupt pref type: ignore rather than crash.
        }
    }

    public InsightsSummary buildSummary() {
        Map<String, ?> all = prefs.getAll();
        long totalSec = 0L;
        int totalPlays = 0;
        try {
            totalSec = Math.max(0L, prefs.getLong(KEY_TOTAL_SECONDS, 0L));
            totalPlays = Math.max(0, prefs.getInt(KEY_TOTAL_PLAYS, 0));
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
            int count = (Integer) v;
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
                formats.put(k.substring(KEY_FORMAT_PLAYS_PREFIX.length()), count);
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
