package com.powermusic.data;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;
import com.powermusic.BuildConfig;
import com.powermusic.model.Playlist;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Playlist persistence in SharedPreferences.
 *
 * <p>Data-safety contract:
 * <ul>
 *   <li>If the stored JSON cannot be parsed, the raw payload is quarantined under
 *       {@link #KEY_PLAYLISTS_CORRUPT_BACKUP} (first corrupt copy wins, never overwritten)
 *       and every mutating operation refuses to write until the payload parses again.
 *       A corrupt read therefore can never erase the user's playlists.</li>
 *   <li>Creating a playlist at {@link #MAX_PLAYLISTS} returns {@code null} (explicit
 *       rejection) instead of silently returning an unrelated existing playlist.</li>
 *   <li>All instances share one process-wide lock, so concurrent repositories
 *       (MainActivity + backup import) cannot interleave read-modify-write cycles.</li>
 *   <li>{@code saveAllLocked} builds the full JSON first and only writes on success;
 *       a serialization failure leaves the previous payload untouched.</li>
 * </ul>
 */
public class PlaylistRepository {
    private static final String TAG = "PlaylistRepository";
    private static final String PREFS_NAME = "neon_wave_playlists";
    private static final String KEY_PLAYLISTS = "playlists_json";
    private static final String KEY_PLAYLISTS_CORRUPT_BACKUP = "playlists_json_corrupt_backup";
    public static final int MAX_PLAYLISTS = 100;
    public static final int MAX_TRACKS_PER_PLAYLIST = 2000;
    public static final int MAX_PLAYLIST_NAME_LEN = 120;
    public static final int MAX_TRACK_ID_LEN = 512;

    /** Process-wide: multiple repository instances must not race each other. */
    private static final Object LOCK = new Object();

    private final SharedPreferences prefs;

    public PlaylistRepository(Context context) {
        this.prefs = context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    private static String sanitizeName(String raw) {
        if (raw == null) return "My Playlist";
        String cleaned = raw.replaceAll("[\\p{Cntrl}]", " ")
                .replaceAll("\\s+", " ")
                .trim();
        if (cleaned.isEmpty()) return "My Playlist";
        return cleaned.length() > MAX_PLAYLIST_NAME_LEN
                ? cleaned.substring(0, MAX_PLAYLIST_NAME_LEN)
                : cleaned;
    }

    /** Result of a read: {@code corrupt == true} means writes must be refused. */
    private static final class ReadResult {
        final List<Playlist> playlists;
        final boolean corrupt;

        ReadResult(List<Playlist> playlists, boolean corrupt) {
            this.playlists = playlists;
            this.corrupt = corrupt;
        }
    }

    private ReadResult readPlaylistsLocked() {
        List<Playlist> list = new ArrayList<>();
        String raw;
        try {
            raw = prefs.getString(KEY_PLAYLISTS, "[]");
        } catch (ClassCastException e) {
            // Wrong type stored under our key: treat as corrupt, never overwrite blindly.
            if (BuildConfig.DEBUG) Log.w(TAG, "playlists pref has wrong type", e);
            return new ReadResult(list, true);
        }
        if (raw == null || raw.trim().isEmpty()) {
            return new ReadResult(list, false);
        }
        try {
            JSONArray array = new JSONArray(raw);
            Set<String> seenIds = new HashSet<>();
            int limit = Math.min(MAX_PLAYLISTS, array.length());
            for (int i = 0; i < limit; i++) {
                JSONObject obj = array.optJSONObject(i);
                if (obj == null) continue;
                String id = obj.optString("id", "").trim();
                if (id.isEmpty() || id.length() > 128 || !seenIds.add(id)) continue;
                String name = sanitizeName(obj.optString("name", "My Playlist"));
                JSONArray trackArr = obj.optJSONArray("tracks");
                List<String> trackIds = new ArrayList<>();
                if (trackArr != null) {
                    Set<String> seenTracks = new HashSet<>();
                    int trackLimit = Math.min(MAX_TRACKS_PER_PLAYLIST, trackArr.length());
                    for (int j = 0; j < trackLimit; j++) {
                        String tid = trackArr.optString(j, "").trim();
                        if (!tid.isEmpty() && tid.length() <= MAX_TRACK_ID_LEN && seenTracks.add(tid)) {
                            trackIds.add(tid);
                        }
                    }
                }
                list.add(new Playlist(id, name, trackIds));
            }
            return new ReadResult(list, false);
        } catch (Throwable e) {
            if (BuildConfig.DEBUG) Log.w(TAG, "corrupt playlists JSON quarantined", e);
            quarantineCorruptPayloadLocked(raw);
            return new ReadResult(list, true);
        }
    }

    private void quarantineCorruptPayloadLocked(String raw) {
        try {
            if (!prefs.contains(KEY_PLAYLISTS_CORRUPT_BACKUP)) {
                prefs.edit().putString(KEY_PLAYLISTS_CORRUPT_BACKUP, raw).apply();
            }
        } catch (Throwable e) {
            if (BuildConfig.DEBUG) Log.w(TAG, "failed to quarantine corrupt playlists", e);
        }
    }

    /** True when stored data is unreadable and mutations are being refused to protect it. */
    public boolean hasCorruptStoredData() {
        synchronized (LOCK) {
            return readPlaylistsLocked().corrupt;
        }
    }

    public List<Playlist> getPlaylists() {
        synchronized (LOCK) {
            return readPlaylistsLocked().playlists;
        }
    }

    /**
     * @return the created playlist, or {@code null} when the {@link #MAX_PLAYLISTS}
     *         limit is reached or stored data is corrupt. Callers must handle null
     *         and tell the user; tracks are never appended to an unrelated playlist.
     */
    public Playlist createPlaylist(String name) {
        return createPlaylistWithTracks(name, null);
    }

    /** Same contract as {@link #createPlaylist(String)}. */
    public Playlist createPlaylistWithTracks(String name, Collection<String> trackIds) {
        return createPlaylistWithTracks(name, trackIds, null);
    }

    /**
     * Same contract, but keeps {@code preferredId} when it is valid and not
     * already taken (backup import: a restored playlist keeps its identity,
     * so re-importing the same backup is recognised as a duplicate instead
     * of creating a second copy).
     */
    public Playlist createPlaylistWithTracks(String name, Collection<String> trackIds,
                                             String preferredId) {
        synchronized (LOCK) {
            ReadResult read = readPlaylistsLocked();
            if (read.corrupt || read.playlists.size() >= MAX_PLAYLISTS) {
                return null;
            }
            List<String> cleanIds = new ArrayList<>();
            if (trackIds != null) {
                Set<String> seen = new HashSet<>();
                for (String rawId : trackIds) {
                    if (cleanIds.size() >= MAX_TRACKS_PER_PLAYLIST) break;
                    if (rawId == null) continue;
                    String tid = rawId.replaceAll("[\\p{Cntrl}]", "").trim();
                    if (!tid.isEmpty() && tid.length() <= MAX_TRACK_ID_LEN && seen.add(tid)) {
                        cleanIds.add(tid);
                    }
                }
            }
            String newId = null;
            if (preferredId != null) {
                String candidate = preferredId.replaceAll("[\\p{Cntrl}]", "").trim();
                if (!candidate.isEmpty() && candidate.length() <= 128) {
                    boolean taken = false;
                    for (Playlist existing : read.playlists) {
                        if (candidate.equals(existing.getId())) { taken = true; break; }
                    }
                    if (!taken) newId = candidate;
                }
            }
            Playlist created = new Playlist(
                    newId != null ? newId : UUID.randomUUID().toString(),
                    sanitizeName(name), cleanIds);
            read.playlists.add(created);
            return saveAllLocked(read.playlists) ? created : null;
        }
    }

    /** @return true if the playlist existed and the deletion was persisted. */
    public boolean deletePlaylist(String playlistId) {
        if (playlistId == null) return false;
        synchronized (LOCK) {
            ReadResult read = readPlaylistsLocked();
            if (read.corrupt) return false;
            boolean removed = read.playlists.removeIf(p -> playlistId.equals(p.getId()));
            return removed && saveAllLocked(read.playlists);
        }
    }

    /** @return true if the track was actually added (false: full, duplicate, missing, corrupt). */
    public boolean addTrackToPlaylist(String playlistId, String trackId) {
        if (playlistId == null || trackId == null) return false;
        String cleanTid = trackId.trim();
        if (cleanTid.isEmpty() || cleanTid.length() > MAX_TRACK_ID_LEN) return false;
        synchronized (LOCK) {
            ReadResult read = readPlaylistsLocked();
            if (read.corrupt) return false;
            for (Playlist p : read.playlists) {
                if (playlistId.equals(p.getId())) {
                    if (p.getTrackIds().size() >= MAX_TRACKS_PER_PLAYLIST
                            || p.getTrackIds().contains(cleanTid)) {
                        return false;
                    }
                    p.getTrackIds().add(cleanTid);
                    return saveAllLocked(read.playlists);
                }
            }
            return false;
        }
    }

    /** @return true if the track was present and the removal was persisted. */
    public boolean removeTrackFromPlaylist(String playlistId, String trackId) {
        if (playlistId == null || trackId == null) return false;
        synchronized (LOCK) {
            ReadResult read = readPlaylistsLocked();
            if (read.corrupt) return false;
            for (Playlist p : read.playlists) {
                if (playlistId.equals(p.getId())) {
                    return p.getTrackIds().remove(trackId) && saveAllLocked(read.playlists);
                }
            }
            return false;
        }
    }

    /**
     * Builds the complete JSON payload first; writes only on full success so a
     * serialization failure can never replace good data with a partial array.
     */
    private boolean saveAllLocked(List<Playlist> playlists) {
        try {
            JSONArray array = new JSONArray();
            int maxPls = Math.min(MAX_PLAYLISTS, playlists.size());
            for (int i = 0; i < maxPls; i++) {
                Playlist p = playlists.get(i);
                JSONObject obj = new JSONObject();
                obj.put("id", p.getId());
                obj.put("name", sanitizeName(p.getName()));
                JSONArray tracks = new JSONArray();
                List<String> tids = p.getTrackIds();
                int maxT = Math.min(MAX_TRACKS_PER_PLAYLIST, tids.size());
                for (int j = 0; j < maxT; j++) {
                    tracks.put(tids.get(j));
                }
                obj.put("tracks", tracks);
                array.put(obj);
            }
            prefs.edit().putString(KEY_PLAYLISTS, array.toString()).apply();
            return true;
        } catch (Throwable e) {
            if (BuildConfig.DEBUG) Log.w(TAG, "failed to serialize playlists; keeping old data", e);
            return false;
        }
    }
}
