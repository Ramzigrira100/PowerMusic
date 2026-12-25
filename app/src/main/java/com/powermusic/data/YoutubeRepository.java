package com.powermusic.data;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Log;
import com.powermusic.BuildConfig;
import com.powermusic.model.YoutubeTrack;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Manages parsing of YouTube URLs/IDs, persistence of the YouTube music queue,
 * and per-video playback resume positions in SharedPreferences.
 */
public class YoutubeRepository {
    private static final String TAG = "YoutubeRepository";
    private static final int MAX_QUEUE = 40;
    private static final String PREFS_NAME = "neon_wave_youtube";
    private static final String KEY_QUEUE_JSON = "youtube_queue_json";
    private static final String KEY_LAST_VIDEO_ID = "youtube_last_video_id";
    private static final String KEY_QUEUE_CORRUPT_BACKUP = "youtube_queue_json_corrupt_backup";

    private static final Pattern VIDEO_ID_PATTERN = Pattern.compile("^[A-Za-z0-9_-]{11}$");
    private static final Pattern PLAYLIST_ID_PATTERN = Pattern.compile("^[A-Za-z0-9_-]{8,80}$");
    private static final int MAX_TITLE_LEN = 180;
    private static final int MAX_CHANNEL_LEN = 120;

    private final SharedPreferences prefs;

    public YoutubeRepository(Context context) {
        this.prefs = context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    /**
     * Extracts an 11-char YouTube Video ID from standard, mobile, shorts, music.youtube, or youtu.be URLs.
     */
    public static String extractVideoId(String input) {
        if (input == null) return null;
        String trimmed = input.trim();
        if (trimmed.isEmpty()) return null;

        if (VIDEO_ID_PATTERN.matcher(trimmed).matches()) {
            return trimmed;
        }

        try {
            // Validate the host BEFORE extracting anything: a substring
            // search would also match lookalikes such as
            // notyoutube.com/watch?v=..., youtube.com.evil.com/... or
            // evil.com/youtube.com/watch?v=...
            String candidate = trimmed.contains("://") ? trimmed : "https://" + trimmed;
            Uri uri = Uri.parse(candidate);
            String scheme = uri.getScheme();
            if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
                return null;
            }
            if (!isYoutubeHost(uri.getHost())) {
                return null;
            }
            String host = uri.getHost().toLowerCase(java.util.Locale.US);
            List<String> segments = uri.getPathSegments();
            if ("youtu.be".equals(host)) {
                if (segments != null && !segments.isEmpty()) {
                    String id = segments.get(0);
                    if (VIDEO_ID_PATTERN.matcher(id).matches()) return id;
                }
                return null;
            }
            String vParam = uri.getQueryParameter("v");
            if (vParam != null && VIDEO_ID_PATTERN.matcher(vParam).matches()) {
                return vParam;
            }
            if (segments != null && segments.size() >= 2) {
                String prefix = segments.get(0);
                if ("shorts".equals(prefix) || "embed".equals(prefix)
                        || "live".equals(prefix) || "v".equals(prefix)) {
                    String id = segments.get(1);
                    if (VIDEO_ID_PATTERN.matcher(id).matches()) return id;
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static boolean isYoutubeHost(String host) {
        if (host == null) return false;
        String h = host.toLowerCase(java.util.Locale.US);
        return "youtube.com".equals(h) || h.endsWith(".youtube.com")
                || "youtu.be".equals(h) || "youtube-nocookie.com".equals(h)
                || h.endsWith(".youtube-nocookie.com");
    }

    public static String extractPlaylistId(String input) {
        if (input == null) return null;
        try {
            String trimmed = input.trim();
            String candidate = trimmed.contains("://") ? trimmed : "https://" + trimmed;
            Uri uri = Uri.parse(candidate);
            if (!isYoutubeHost(uri.getHost())) return null;
            String list = uri.getQueryParameter("list");
            if (list != null) {
                String trimmedList = list.trim();
                if (PLAYLIST_ID_PATTERN.matcher(trimmedList).matches()) {
                    return trimmedList;
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static String sanitizeMetadata(String raw, String fallback, int maxLen) {
        if (raw == null) return fallback;
        String cleaned = raw.replaceAll("[\\p{Cntrl}]", " ").replaceAll("\\s+", " ").trim();
        if (cleaned.isEmpty()) return fallback;
        return cleaned.length() > maxLen ? cleaned.substring(0, maxLen) : cleaned;
    }

    private boolean queueCorrupt;

    public synchronized List<YoutubeTrack> getSavedQueue() {
        List<YoutubeTrack> list = new ArrayList<>();
        String raw;
        try {
            raw = prefs.getString(KEY_QUEUE_JSON, "[]");
        } catch (ClassCastException e) {
            queueCorrupt = true;
            return list;
        }
        if (raw == null || raw.trim().isEmpty()) {
            queueCorrupt = false;
            return list;
        }
        try {
            JSONArray arr = new JSONArray(raw);
            java.util.Set<String> seen = new java.util.HashSet<>();
            int limit = Math.min(MAX_QUEUE, arr.length());
            for (int i = 0; i < limit; i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String id = o.optString("videoId", "");
                if (!VIDEO_ID_PATTERN.matcher(id).matches() || !seen.add(id)) continue;
                list.add(new YoutubeTrack(
                        id,
                        sanitizeMetadata(o.optString("title", "YouTube \u2022 " + id),
                                "YouTube \u2022 " + id, MAX_TITLE_LEN),
                        sanitizeMetadata(o.optString("channel", "YouTube Music"),
                                "YouTube Music", MAX_CHANNEL_LEN),
                        Math.max(0L, o.optLong("lastPositionSec", 0L)),
                        Math.max(0L, o.optLong("durationSec", 0L)),
                        o.optLong("addedAtMs", System.currentTimeMillis())
                ));
            }
            queueCorrupt = false;
        } catch (Throwable e) {
            // Quarantine instead of letting the next save erase the queue.
            queueCorrupt = true;
            if (BuildConfig.DEBUG) Log.w(TAG, "corrupt youtube queue quarantined", e);
            try {
                if (!prefs.contains(KEY_QUEUE_CORRUPT_BACKUP)) {
                    prefs.edit().putString(KEY_QUEUE_CORRUPT_BACKUP, raw).apply();
                }
            } catch (Throwable ignored) {}
        }
        return list;
    }

    public synchronized void saveQueue(List<YoutubeTrack> tracks) {
        getSavedQueue(); // refresh corruption state from storage before any overwrite
        if (queueCorrupt) return; // protect unreadable stored queue from being overwritten
        JSONArray arr = new JSONArray();
        if (tracks != null) {
            for (YoutubeTrack t : tracks) {
                if (t == null || t.getVideoId() == null) continue;
                try {
                    JSONObject o = new JSONObject();
                    o.put("videoId", t.getVideoId());
                    o.put("title", t.getTitle());
                    o.put("channel", t.getChannel());
                    o.put("lastPositionSec", t.getLastPositionSec());
                    o.put("durationSec", t.getDurationSec());
                    o.put("addedAtMs", t.getAddedAtMs());
                    arr.put(o);
                } catch (Throwable e) {
                    if (BuildConfig.DEBUG) Log.w(TAG, "queue serialize failed; keeping old data", e);
                    return;
                }
            }
        }
        prefs.edit().putString(KEY_QUEUE_JSON, arr.toString()).apply();
    }

    public synchronized YoutubeTrack addOrUpdateTrack(String videoId, String title, String channel) {
        if (videoId == null || !VIDEO_ID_PATTERN.matcher(videoId).matches()) return null;
        String safeTitle = sanitizeMetadata(title, "YouTube • " + videoId, MAX_TITLE_LEN);
        String safeChannel = sanitizeMetadata(channel, "YouTube Music", MAX_CHANNEL_LEN);
        List<YoutubeTrack> queue = getSavedQueue();
        YoutubeTrack existing = null;
        for (YoutubeTrack t : queue) {
            if (videoId.equals(t.getVideoId())) {
                existing = t;
                break;
            }
        }
        if (existing != null) {
            if (title != null && !title.trim().isEmpty()) {
                existing.setTitle(safeTitle);
            }
            if (channel != null && !channel.trim().isEmpty()) {
                existing.setChannel(safeChannel);
            }
            queue.remove(existing);
            queue.add(0, existing);
        } else {
            existing = new YoutubeTrack(videoId, safeTitle, safeChannel, 0L, 0L, System.currentTimeMillis());
            queue.add(0, existing);
            while (queue.size() > MAX_QUEUE) {
                queue.remove(queue.size() - 1);
            }
        }
        saveQueue(queue);
        prefs.edit().putString(KEY_LAST_VIDEO_ID, videoId).apply();
        return existing;
    }

    public synchronized void updateResumePosition(String videoId, long positionSec, long durationSec) {
        if (videoId == null) return;
        List<YoutubeTrack> queue = getSavedQueue();
        boolean changed = false;
        long sanitizedPos = Math.max(0L, positionSec);
        if (durationSec > 6L && sanitizedPos >= durationSec - 3L) {
            sanitizedPos = 0L;
        }
        for (YoutubeTrack t : queue) {
            if (videoId.equals(t.getVideoId())) {
                t.setLastPositionSec(sanitizedPos);
                if (durationSec > 0L) {
                    t.setDurationSec(durationSec);
                }
                changed = true;
                break;
            }
        }
        if (changed) {
            saveQueue(queue);
        }
    }

    public synchronized void removeTrack(String videoId) {
        if (videoId == null) return;
        List<YoutubeTrack> queue = getSavedQueue();
        for (int i = queue.size() - 1; i >= 0; i--) {
            if (videoId.equals(queue.get(i).getVideoId())) {
                queue.remove(i);
            }
        }
        saveQueue(queue);
    }

    public String getLastVideoId() {
        try {
            String id = prefs.getString(KEY_LAST_VIDEO_ID, null);
            return id != null && VIDEO_ID_PATTERN.matcher(id).matches() ? id : null;
        } catch (ClassCastException e) {
            return null;
        }
    }

    public void setLastVideoId(String videoId) {
        if (videoId == null || !VIDEO_ID_PATTERN.matcher(videoId).matches()) return;
        prefs.edit().putString(KEY_LAST_VIDEO_ID, videoId).apply();
    }
}
