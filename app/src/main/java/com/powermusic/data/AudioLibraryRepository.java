package com.powermusic.data;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.util.LruCache;
import android.util.Size;
import android.content.ComponentCallbacks2;
import com.powermusic.BuildConfig;
import com.powermusic.model.Track;
import com.powermusic.util.DeviceResourceOptimizer;
import com.powermusic.util.PermissionHelper;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

public class AudioLibraryRepository {
    private static final String TAG = "AudioLibraryRepo";
    /** Cap on persisted SAF imports so dead URIs cannot accumulate without bound. */
    private static final int MAX_IMPORTED_SAF_URIS = 512;
    private static final String PREFS_LIBRARY = "neon_wave_library";
    private static final String KEY_FAVORITES = "favorite_track_ids";
    private static final String KEY_SAF_URIS = "imported_saf_uris";
    private static final String KEY_RECENT_IDS = "recent_track_ids";
    private static final String KEY_LAST_TRACK_ID = "last_track_id";
    private static final String KEY_LAST_POSITION_MS = "last_position_ms";
    private static final String KEY_LYRICS_PREFIX = "lyrics_v2_";
    private static final String KEY_LYRICS_LEGACY_PREFIX = "lyrics_";
    private static final String KEY_HIDDEN_TRACK_IDS = "hidden_track_ids";
    private static final String KEY_AUTO_RESUME_ENABLED = "auto_resume_enabled";
    private static final String KEY_TRACK_RESUME_PREFIX = "track_resume_v2_";
    private static final String KEY_TRACK_RESUME_LEGACY_PREFIX = "track_resume_";
    /** Hard caps so a huge/crafted cover cannot exhaust memory or CPU. */
    private static final int MAX_ART_SOURCE_BYTES = 16 * 1024 * 1024;
    private static final int MAX_ART_SOURCE_DIMENSION = 12_000;
    private static final long MAX_ART_SOURCE_PIXELS = 48_000_000L;

    private static final Set<String> SUPPORTED_AUDIO_EXTENSIONS = new HashSet<>();
    static {
        Collections.addAll(SUPPORTED_AUDIO_EXTENSIONS,
                "mp3", "mp2", "mp1", "mpga", "mpa", "mpeg", "mpg",
                "flac", "wav", "wave", "aac", "m4a", "m4b", "m4p", "mp4",
                "ogg", "oga", "opus", "spx", "amr", "awb", "3gp", "3ga",
                "mka", "webm", "weba", "wma", "mid", "midi",
                "aiff", "aif", "aifc", "alac", "ac3", "eac3", "dts",
                "dsf", "dff", "wv", "ape", "mpc", "tta", "caf");
    }

    public interface LibraryCallback {
        void onLibraryLoaded(List<Track> tracks);
    }

    public interface AlbumArtCallback {
        void onArtLoaded(String trackId, Bitmap bitmap);
    }

    public interface MetadataCallback {
        void onMetadataUpdated(Track enrichedTrack);
    }

    public interface LyricsCallback {
        void onLyricsLoaded(String trackId, String rawLyrics);
    }

    private final Context appContext;
    private final DeviceResourceOptimizer optimizer;
    private final SharedPreferences prefs;
    private final ExecutorService libraryExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService metadataExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService artExecutor = Executors.newFixedThreadPool(2);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final LruCache<String, Bitmap> artCache;
    private final Set<String> noArtCache = ConcurrentHashMap.newKeySet();
    /**
     * In-flight album-art loads keyed by cache key (trackId@sizeBucket).
     * Identical concurrent requests join the first load's callback list
     * instead of decoding the same art several times in parallel.
     * Guarded by itself.
     */
    private final Map<String, List<AlbumArtCallback>> artInFlight = new ConcurrentHashMap<>();
    // loadAllTracks coalescing state, guarded by libraryLoadLock.
    private final Object libraryLoadLock = new Object();
    private boolean libraryScanInFlight = false;
    private long libraryScanStartedAtMs = 0L;
    private List<LibraryCallback> libraryScanCallbacks = new ArrayList<>();
    private List<LibraryCallback> libraryTrailingCallbacks = new ArrayList<>();

    public AudioLibraryRepository(Context context) {
        this.appContext = context.getApplicationContext();
        this.optimizer = DeviceResourceOptimizer.getInstance(appContext);
        this.prefs = appContext.getSharedPreferences(PREFS_LIBRARY, Context.MODE_PRIVATE);
        int maxKb = (int) (Runtime.getRuntime().maxMemory() / 1024L);
        int divider = Math.max(6, optimizer.getArtCacheDivider());
        int cacheSizeKb = Math.max(2048, maxKb / divider);
        this.artCache = new LruCache<String, Bitmap>(cacheSizeKb) {
            @Override
            protected int sizeOf(String key, Bitmap value) {
                return Math.max(1, value.getAllocationByteCount() / 1024);
            }
        };
    }

    private void markNoArt(String trackId) {
        if (trackId == null) return;
        if (noArtCache.size() >= 512) {
            noArtCache.clear();
        }
        noArtCache.add(trackId);
    }

    public void trimMemory(int level) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
                || level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            artCache.evictAll();
            noArtCache.clear();
        } else if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW
                || level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            artCache.trimToSize(Math.max(1024, artCache.maxSize() / 3));
        }
    }

    public void clearArtCache() {
        artCache.evictAll();
        noArtCache.clear();
    }

    public int getArtCacheKb() {
        return artCache.size();
    }

    public int getArtCacheCount() {
        return artCache.putCount();
    }

    private volatile boolean shutDown = false;

    /** Submits work unless shut down; never throws RejectedExecutionException to callers. */
    private boolean executeSafely(ExecutorService executor, Runnable task) {
        if (shutDown || executor.isShutdown()) return false;
        try {
            executor.execute(task);
            return true;
        } catch (RejectedExecutionException e) {
            if (BuildConfig.DEBUG) Log.w(TAG, "task rejected after shutdown", e);
            return false;
        }
    }

    public void shutdown() {
        shutDown = true;
        synchronized (libraryLoadLock) {
            libraryScanInFlight = false;
            libraryScanCallbacks = new ArrayList<>();
            libraryTrailingCallbacks = new ArrayList<>();
        }
        artInFlight.clear();
        mainHandler.removeCallbacksAndMessages(null);
        libraryExecutor.shutdownNow();
        metadataExecutor.shutdownNow();
        artExecutor.shutdownNow();
        artCache.evictAll();
        noArtCache.clear();
    }

    private Set<String> safeStringSet(String key) {
        try {
            Set<String> value = prefs.getStringSet(key, new HashSet<>());
            return value != null ? new HashSet<>(value) : new HashSet<>();
        } catch (ClassCastException e) {
            if (BuildConfig.DEBUG) Log.w(TAG, "pref " + key + " has wrong type", e);
            return new HashSet<>();
        }
    }

    public Set<String> getFavoriteIds() {
        return safeStringSet(KEY_FAVORITES);
    }

    public boolean toggleFavorite(Track track) {
        if (track == null || track.getId() == null) return false;
        Set<String> favs = getFavoriteIds();
        boolean nowFav = !favs.contains(track.getId());
        if (nowFav) {
            favs.add(track.getId());
        } else {
            favs.remove(track.getId());
        }
        prefs.edit().putStringSet(KEY_FAVORITES, favs).apply();
        track.setFavorite(nowFav);
        return nowFav;
    }

    public void recordRecentPlay(String trackId) {
        if (trackId == null) return;
        String current = prefs.getString(KEY_RECENT_IDS, "");
        List<String> list = new ArrayList<>();
        list.add(trackId);
        if (!current.isEmpty()) {
            for (String item : current.split("\\|\\|\\|")) {
                if (!item.isEmpty() && !item.equals(trackId)) {
                    list.add(item);
                }
                if (list.size() >= 25) break;
            }
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append("|||");
            sb.append(list.get(i));
        }
        prefs.edit().putString(KEY_RECENT_IDS, sb.toString()).apply();
    }

    public List<String> getRecentTrackIds() {
        String current = prefs.getString(KEY_RECENT_IDS, "");
        List<String> list = new ArrayList<>();
        if (!current.isEmpty()) {
            for (String item : current.split("\\|\\|\\|")) {
                if (!item.isEmpty()) list.add(item);
            }
        }
        return list;
    }

    public void saveLastPlaybackState(String trackId, long positionMs) {
        if (trackId == null) return;
        prefs.edit()
                .putString(KEY_LAST_TRACK_ID, trackId)
                .putLong(KEY_LAST_POSITION_MS, Math.max(0L, positionMs))
                .apply();
    }

    public String getLastTrackId() {
        return prefs.getString(KEY_LAST_TRACK_ID, null);
    }

    public long getLastPositionMs() {
        return prefs.getLong(KEY_LAST_POSITION_MS, 0L);
    }

    public boolean isAutoResumeEnabled() {
        return prefs.getBoolean(KEY_AUTO_RESUME_ENABLED, true);
    }

    public void setAutoResumeEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_AUTO_RESUME_ENABLED, enabled).apply();
    }

    /**
     * Stable per-track preference key: SHA-256 of the track id. The old
     * keys used String.hashCode() (32-bit), so two different tracks could
     * collide and share resume positions / lyrics. Legacy keys are
     * migrated on first read and removed on write.
     */
    private static String stableTrackKey(String prefix, String trackId) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(trackId.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(prefix.length() + digest.length * 2);
            sb.append(prefix);
            for (byte b : digest) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Throwable e) {
            // SHA-256 is guaranteed on Android; never fall back to hashCode.
            return prefix + "raw_" + trackId;
        }
    }

    private static String legacyTrackKey(String legacyPrefix, String trackId) {
        return legacyPrefix + trackId.hashCode();
    }

    public void saveTrackResumePosition(String trackId, long positionMs, long durationMs) {
        if (trackId == null) return;
        String key = stableTrackKey(KEY_TRACK_RESUME_PREFIX, trackId);
        String legacyKey = legacyTrackKey(KEY_TRACK_RESUME_LEGACY_PREFIX, trackId);
        long pos = Math.max(0L, positionMs);
        if (pos < 2500L || (durationMs > 5000L && pos >= durationMs - 2500L)) {
            prefs.edit().remove(key).remove(legacyKey).apply();
        } else {
            prefs.edit().putLong(key, pos).remove(legacyKey).apply();
        }
    }

    public long getTrackResumePosition(String trackId) {
        if (trackId == null || !isAutoResumeEnabled()) return 0L;
        try {
            String key = stableTrackKey(KEY_TRACK_RESUME_PREFIX, trackId);
            if (prefs.contains(key)) {
                return Math.max(0L, prefs.getLong(key, 0L));
            }
            String legacyKey = legacyTrackKey(KEY_TRACK_RESUME_LEGACY_PREFIX, trackId);
            if (prefs.contains(legacyKey)) {
                long migrated = Math.max(0L, prefs.getLong(legacyKey, 0L));
                prefs.edit().putLong(key, migrated).remove(legacyKey).apply();
                return migrated;
            }
            return 0L;
        } catch (ClassCastException e) {
            return 0L;
        }
    }

    public void clearTrackResumePosition(String trackId) {
        if (trackId == null) return;
        prefs.edit()
                .remove(stableTrackKey(KEY_TRACK_RESUME_PREFIX, trackId))
                .remove(legacyTrackKey(KEY_TRACK_RESUME_LEGACY_PREFIX, trackId))
                .apply();
    }

    public void saveCustomLyrics(String trackId, String rawLyrics) {
        if (trackId == null) return;
        String safe = rawLyrics != null ? rawLyrics : "";
        if (safe.length() > 512 * 1024) safe = safe.substring(0, 512 * 1024);
        prefs.edit()
                .putString(stableTrackKey(KEY_LYRICS_PREFIX, trackId), safe)
                .remove(legacyTrackKey(KEY_LYRICS_LEGACY_PREFIX, trackId))
                .apply();
    }

    public void loadLyricsAsync(Track track, LyricsCallback callback) {
        if (track == null || callback == null) return;
        boolean submitted = executeSafely(metadataExecutor, () -> {
            String saved = null;
            try {
                String key = stableTrackKey(KEY_LYRICS_PREFIX, track.getId());
                saved = prefs.getString(key, null);
                if (saved == null) {
                    String legacyKey = legacyTrackKey(KEY_LYRICS_LEGACY_PREFIX, track.getId());
                    saved = prefs.getString(legacyKey, null);
                    if (saved != null) {
                        prefs.edit().putString(key, saved).remove(legacyKey).apply();
                    }
                }
            } catch (ClassCastException ignored) {
                // Corrupt pref type: fall through to embedded lyrics.
            }
            if (saved != null && !saved.trim().isEmpty()) {
                String result = saved;
                mainHandler.post(() -> callback.onLyricsLoaded(track.getId(), result));
                return;
            }
            String embedded = extractId3UsltLyrics(track.getUri());
            mainHandler.post(() -> callback.onLyricsLoaded(track.getId(), embedded));
        });
        if (!submitted) {
            mainHandler.post(() -> callback.onLyricsLoaded(track.getId(), null));
        }
    }

    public Set<String> getHiddenTrackIds() {
        return safeStringSet(KEY_HIDDEN_TRACK_IDS);
    }

    public int getHiddenTrackCount() {
        return safeStringSet(KEY_HIDDEN_TRACK_IDS).size();
    }

    public void hideTrackFromLibrary(String trackId) {
        if (trackId == null) return;
        Set<String> hidden = getHiddenTrackIds();
        hidden.add(trackId);
        prefs.edit().putStringSet(KEY_HIDDEN_TRACK_IDS, hidden).apply();
        removeImportedUri(trackId);
        removeFavoriteTrackId(trackId);
        removeRecentTrackId(trackId);
    }

    public void unhideAllTracks() {
        prefs.edit().remove(KEY_HIDDEN_TRACK_IDS).apply();
    }

    public void removeFavoriteTrackId(String trackId) {
        if (trackId == null) return;
        Set<String> favs = getFavoriteIds();
        if (favs.remove(trackId)) {
            prefs.edit().putStringSet(KEY_FAVORITES, favs).apply();
        }
    }

    public void removeRecentTrackId(String trackId) {
        if (trackId == null) return;
        String current = prefs.getString(KEY_RECENT_IDS, "");
        if (current.isEmpty()) return;
        List<String> list = new ArrayList<>();
        for (String item : current.split("\\|\\|\\|")) {
            if (!item.isEmpty() && !item.equals(trackId)) {
                list.add(item);
            }
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append("|||");
            sb.append(list.get(i));
        }
        prefs.edit().putString(KEY_RECENT_IDS, sb.toString()).apply();
    }

    public void addImportedUris(List<Uri> uris) {
        if (uris == null || uris.isEmpty()) return;
        Set<String> stored = safeStringSet(KEY_SAF_URIS);
        Set<String> hidden = getHiddenTrackIds();
        boolean hiddenChanged = false;
        ContentResolver resolver = appContext.getContentResolver();
        for (Uri uri : uris) {
            if (uri == null || uri.getScheme() == null) continue;
            String scheme = uri.getScheme().toLowerCase(Locale.US);
            boolean persistable;
            if ("content".equals(scheme)) {
                // Only persist URIs whose read grant we actually hold persistently;
                // otherwise the entry would be a dead track after process death.
                try {
                    resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    persistable = hasPersistedReadPermission(resolver, uri);
                } catch (Throwable e) {
                    if (BuildConfig.DEBUG) Log.w(TAG, "no persistable grant for imported uri", e);
                    persistable = hasPersistedReadPermission(resolver, uri);
                }
            } else if ("file".equals(scheme)) {
                persistable = isSafeExternalUri(uri);
            } else {
                persistable = false;
            }
            if (!persistable) continue;
            String uriStr = uri.toString();
            if (!stored.contains(uriStr) && stored.size() >= MAX_IMPORTED_SAF_URIS) {
                if (BuildConfig.DEBUG) Log.w(TAG, "imported SAF uri cap reached");
                break;
            }
            stored.add(uriStr);
            if (hidden.remove(uriStr)) {
                hiddenChanged = true;
            }
        }
        SharedPreferences.Editor editor = prefs.edit().putStringSet(KEY_SAF_URIS, stored);
        if (hiddenChanged) {
            editor.putStringSet(KEY_HIDDEN_TRACK_IDS, hidden);
        }
        editor.apply();
    }

    private static boolean hasPersistedReadPermission(ContentResolver resolver, Uri uri) {
        try {
            for (android.content.UriPermission perm : resolver.getPersistedUriPermissions()) {
                if (perm.isReadPermission() && uri.equals(perm.getUri())) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
            // Provider/security failure: assume no durable grant.
        }
        return false;
    }

    public void removeImportedUri(String trackId) {
        if (trackId == null) return;
        Set<String> stored = safeStringSet(KEY_SAF_URIS);
        if (stored.remove(trackId)) {
            prefs.edit().putStringSet(KEY_SAF_URIS, stored).apply();
        }
    }

    /**
     * Loads the library, coalescing concurrent calls: calls arriving in a
     * burst share one scan instead of queueing duplicate full scans on the
     * single-thread executor. A call arriving well after the running scan
     * started (e.g. refresh after an import) is not served that scan's
     * possibly-stale result; it joins one trailing scan instead.
     */
    public void loadAllTracks(LibraryCallback callback) {
        if (callback == null) return;
        synchronized (libraryLoadLock) {
            if (libraryScanInFlight) {
                long ageMs = System.currentTimeMillis() - libraryScanStartedAtMs;
                if (ageMs <= 1500L) {
                    libraryScanCallbacks.add(callback);
                } else {
                    libraryTrailingCallbacks.add(callback);
                }
                return;
            }
            libraryScanInFlight = true;
            libraryScanStartedAtMs = System.currentTimeMillis();
            libraryScanCallbacks = new ArrayList<>();
            libraryScanCallbacks.add(callback);
        }
        startLibraryScan();
    }

    private void startLibraryScan() {
        boolean submitted = executeSafely(libraryExecutor, () -> {
            List<Track> result;
            try {
                Map<String, Track> trackMap = new LinkedHashMap<>();
                Set<String> knownPaths = new HashSet<>();
                Set<String> favorites = getFavoriteIds();
                Set<String> hiddenIds = getHiddenTrackIds();

                if (PermissionHelper.hasAudioReadPermission(appContext)) {
                    scanMediaStoreAudio(trackMap, knownPaths, favorites);
                    scanMediaStoreFilesFallback(trackMap, knownPaths, favorites);
                    scanExternalStorageDirectories(trackMap, knownPaths, favorites);
                }
                loadImportedSafTracks(trackMap, knownPaths, favorites);

                if (!hiddenIds.isEmpty()) {
                    for (String hid : hiddenIds) {
                        trackMap.remove(hid);
                    }
                }

                result = new ArrayList<>(trackMap.values());
            } catch (Throwable e) {
                if (BuildConfig.DEBUG) Log.w(TAG, "library scan failed", e);
                result = new ArrayList<>();
            }
            finishLibraryScan(result);
        });
        if (!submitted) {
            finishLibraryScan(new ArrayList<>());
        }
    }

    private void finishLibraryScan(List<Track> result) {
        List<LibraryCallback> toNotify;
        boolean startTrailing;
        synchronized (libraryLoadLock) {
            toNotify = libraryScanCallbacks;
            libraryScanCallbacks = new ArrayList<>();
            if (!libraryTrailingCallbacks.isEmpty() && !shutDown) {
                libraryScanCallbacks = libraryTrailingCallbacks;
                libraryTrailingCallbacks = new ArrayList<>();
                libraryScanStartedAtMs = System.currentTimeMillis();
                startTrailing = true; // libraryScanInFlight stays true
            } else {
                libraryTrailingCallbacks = new ArrayList<>();
                libraryScanInFlight = false;
                startTrailing = false;
            }
        }
        for (LibraryCallback cb : toNotify) {
            // Each callback gets its own list copy so one consumer
            // mutating its result cannot corrupt another's.
            List<Track> copy = new ArrayList<>(result);
            mainHandler.post(() -> cb.onLibraryLoaded(copy));
        }
        if (startTrailing) {
            startLibraryScan();
        }
    }

    public Track createTrackFromExternalUri(Uri uri) {
        if (!isSafeExternalUri(uri)) {
            return null;
        }
        Set<String> favorites = getFavoriteIds();
        Track track = buildTrackFromUri(uri, favorites, true);
        if (track != null) {
            List<Uri> single = new ArrayList<>();
            single.add(uri);
            addImportedUris(single);
        }
        return track;
    }

    private boolean isSafeExternalUri(Uri uri) {
        if (uri == null || uri.getScheme() == null) return false;
        String scheme = uri.getScheme().toLowerCase(Locale.US);
        if ("content".equals(scheme)) {
            String authority = uri.getAuthority();
            String ownProvider = appContext.getPackageName() + ".fileprovider";
            return authority == null || !ownProvider.equalsIgnoreCase(authority);
        }
        if (!"file".equals(scheme)) {
            return false;
        }
        String path = uri.getPath();
        if (path == null || path.isEmpty()) return false;
        try {
            File target = new File(path);
            String canonical = target.getCanonicalPath();
            if (!target.isFile() || !target.canRead()) return false;
            if (canonical.startsWith("/proc/")
                    || canonical.startsWith("/sys/")
                    || canonical.startsWith("/dev/")
                    || canonical.startsWith("/data/data/")
                    || canonical.startsWith("/data/user/")
                    || canonical.startsWith("/data/user_de/")) {
                return false;
            }
            File[] privateDirs = new File[]{
                    appContext.getFilesDir(),
                    appContext.getCacheDir(),
                    appContext.getNoBackupFilesDir(),
                    appContext.getExternalFilesDir(null),
                    new File(appContext.getApplicationInfo().dataDir)
            };
            for (File dir : privateDirs) {
                if (dir == null) continue;
                String base = dir.getCanonicalPath();
                if (canonical.equals(base) || canonical.startsWith(base + File.separator)) {
                    return false;
                }
            }
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void scanMediaStoreAudio(
            Map<String, Track> outMap,
            Set<String> knownPaths,
            Set<String> favorites) {
        ContentResolver resolver = appContext.getContentResolver();
        Uri collection = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                ? MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
                : MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;

        List<String> projList = new ArrayList<>();
        Collections.addAll(projList,
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.MIME_TYPE,
                MediaStore.Audio.Media.SIZE,
                MediaStore.Audio.Media.ALBUM_ID,
                MediaStore.Audio.Media.DISPLAY_NAME,
                MediaStore.Audio.Media.DATE_ADDED,
                MediaStore.Audio.Media.DATA
        );
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            projList.add(MediaStore.Audio.Media.BUCKET_DISPLAY_NAME);
            projList.add(MediaStore.Audio.Media.RELATIVE_PATH);
        } else {
            projList.add(MediaStore.Audio.Media.BUCKET_DISPLAY_NAME);
        }

        String[] projection = projList.toArray(new String[0]);
        String sortOrder = MediaStore.Audio.Media.DATE_ADDED + " DESC";
        try (Cursor cursor = resolver.query(collection, projection, null, null, sortOrder)) {
            if (cursor == null) return;
            int idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID);
            int titleCol = cursor.getColumnIndex(MediaStore.Audio.Media.TITLE);
            int artistCol = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST);
            int albumCol = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM);
            int durationCol = cursor.getColumnIndex(MediaStore.Audio.Media.DURATION);
            int mimeCol = cursor.getColumnIndex(MediaStore.Audio.Media.MIME_TYPE);
            int sizeCol = cursor.getColumnIndex(MediaStore.Audio.Media.SIZE);
            int albumIdCol = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM_ID);
            int displayNameCol = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME);
            int bucketCol = cursor.getColumnIndex(MediaStore.Audio.Media.BUCKET_DISPLAY_NAME);
            int relPathCol = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                    ? cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH) : -1;
            int dateCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATE_ADDED);
            int dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA);

            while (cursor.moveToNext()) {
                long id = cursor.getLong(idCol);
                long duration = durationCol >= 0 ? cursor.getLong(durationCol) : 0L;
                long size = sizeCol >= 0 ? cursor.getLong(sizeCol) : 0L;
                String filePath = dataCol >= 0 ? cursor.getString(dataCol) : null;
                String displayName = displayNameCol >= 0 ? cursor.getString(displayNameCol) : null;

                // Keep files even when MediaStore duration is 0/unpopulated; only skip empty/tiny UI click sounds
                if (size <= 0 && (filePath == null || !new File(filePath).exists())) {
                    continue;
                }
                if (duration > 0 && duration < 800 && size > 0 && size < 16384) {
                    continue;
                }
                if (filePath != null && isSystemRingtoneOrCachePath(filePath)) {
                    continue;
                }

                if (filePath != null) {
                    knownPaths.add(normalizePath(filePath));
                }

                String title = titleCol >= 0 ? cursor.getString(titleCol) : null;
                if (title == null || title.trim().isEmpty()) {
                    title = stripExtension(displayName != null ? displayName : fileNameFromPath(filePath));
                }
                String artist = artistCol >= 0 ? cursor.getString(artistCol) : null;
                if (artist == null || artist.trim().isEmpty() || "<unknown>".equalsIgnoreCase(artist)) {
                    artist = "Unknown Artist";
                }
                String album = albumCol >= 0 ? cursor.getString(albumCol) : null;
                if (album == null || album.trim().isEmpty()) album = "Unknown Album";
                String mimeType = mimeCol >= 0 ? cursor.getString(mimeCol) : null;
                String format = inferFormat(displayName != null ? displayName : filePath, mimeType);
                int estBitrate = duration > 0 && size > 0 ? (int) ((size * 8L) / duration) : 0;

                String folderName = bucketCol >= 0 ? cursor.getString(bucketCol) : null;
                if ((folderName == null || folderName.trim().isEmpty()) && relPathCol >= 0) {
                    folderName = folderFromRelativePath(cursor.getString(relPathCol));
                }
                if ((folderName == null || folderName.trim().isEmpty()) && filePath != null) {
                    File parent = new File(filePath).getParentFile();
                    if (parent != null) folderName = parent.getName();
                }
                if (folderName == null || folderName.trim().isEmpty()) {
                    folderName = "Music";
                }

                long dateAdded = dateCol >= 0 ? cursor.getLong(dateCol) : 0L;
                Uri contentUri = ContentUris.withAppendedId(collection, id);
                long albumId = albumIdCol >= 0 ? cursor.getLong(albumIdCol) : -1L;
                Uri artUri = albumId > 0
                        ? ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), albumId)
                        : null;

                String trackId = contentUri.toString();
                Track track = new Track(
                        trackId,
                        contentUri,
                        title,
                        artist,
                        album,
                        duration,
                        format,
                        estBitrate,
                        0, // sample rate unknown until enriched; never invent 44100
                        mimeType != null ? mimeType : "audio/*",
                        artUri,
                        size,
                        folderName,
                        dateAdded,
                        false,
                        favorites.contains(trackId)
                );
                outMap.put(trackId, track);
            }
        } catch (Throwable e) {
            if (BuildConfig.DEBUG) Log.w(TAG, "MediaStore audio scan failed", e);
        }
    }

    private void scanMediaStoreFilesFallback(
            Map<String, Track> outMap,
            Set<String> knownPaths,
            Set<String> favorites) {
        try {
            ContentResolver resolver = appContext.getContentResolver();
            Uri filesUri = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                    ? MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
                    : MediaStore.Files.getContentUri("external");

            String[] projection = new String[]{
                    MediaStore.Files.FileColumns._ID,
                    MediaStore.Files.FileColumns.DISPLAY_NAME,
                    MediaStore.Files.FileColumns.MIME_TYPE,
                    MediaStore.Files.FileColumns.SIZE,
                    MediaStore.Files.FileColumns.DATE_ADDED,
                    MediaStore.Files.FileColumns.DATA
            };
            String selection = MediaStore.Files.FileColumns.MEDIA_TYPE + "="
                    + MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO
                    + " OR " + MediaStore.Files.FileColumns.MIME_TYPE + " LIKE 'audio/%'"
                    + " OR " + MediaStore.Files.FileColumns.MIME_TYPE + "='application/ogg'"
                    + " OR LOWER(" + MediaStore.Files.FileColumns.DISPLAY_NAME + ") LIKE '%.mp3'"
                    + " OR LOWER(" + MediaStore.Files.FileColumns.DISPLAY_NAME + ") LIKE '%.mp2'"
                    + " OR LOWER(" + MediaStore.Files.FileColumns.DISPLAY_NAME + ") LIKE '%.mp1'"
                    + " OR LOWER(" + MediaStore.Files.FileColumns.DISPLAY_NAME + ") LIKE '%.mpga'"
                    + " OR LOWER(" + MediaStore.Files.FileColumns.DISPLAY_NAME + ") LIKE '%.mpa'"
                    + " OR LOWER(" + MediaStore.Files.FileColumns.DISPLAY_NAME + ") LIKE '%.m4a'"
                    + " OR LOWER(" + MediaStore.Files.FileColumns.DISPLAY_NAME + ") LIKE '%.m4b'"
                    + " OR LOWER(" + MediaStore.Files.FileColumns.DISPLAY_NAME + ") LIKE '%.flac'"
                    + " OR LOWER(" + MediaStore.Files.FileColumns.DISPLAY_NAME + ") LIKE '%.wav'"
                    + " OR LOWER(" + MediaStore.Files.FileColumns.DISPLAY_NAME + ") LIKE '%.aac'"
                    + " OR LOWER(" + MediaStore.Files.FileColumns.DISPLAY_NAME + ") LIKE '%.opus'"
                    + " OR LOWER(" + MediaStore.Files.FileColumns.DISPLAY_NAME + ") LIKE '%.ogg'"
                    + " OR LOWER(" + MediaStore.Files.FileColumns.DISPLAY_NAME + ") LIKE '%.oga'"
                    + " OR LOWER(" + MediaStore.Files.FileColumns.DISPLAY_NAME + ") LIKE '%.amr'"
                    + " OR LOWER(" + MediaStore.Files.FileColumns.DISPLAY_NAME + ") LIKE '%.wma'"
                    + " OR LOWER(" + MediaStore.Files.FileColumns.DISPLAY_NAME + ") LIKE '%.aiff'"
                    + " OR LOWER(" + MediaStore.Files.FileColumns.DISPLAY_NAME + ") LIKE '%.aif'"
                    + " OR LOWER(" + MediaStore.Files.FileColumns.DISPLAY_NAME + ") LIKE '%.mka'"
                    + " OR LOWER(" + MediaStore.Files.FileColumns.DISPLAY_NAME + ") LIKE '%.webm'"
                    + " OR LOWER(" + MediaStore.Files.FileColumns.DISPLAY_NAME + ") LIKE '%.alac'"
                    + " OR LOWER(" + MediaStore.Files.FileColumns.DISPLAY_NAME + ") LIKE '%.ape'"
                    + " OR LOWER(" + MediaStore.Files.FileColumns.DISPLAY_NAME + ") LIKE '%.wv'"
                    + " OR LOWER(" + MediaStore.Files.FileColumns.DISPLAY_NAME + ") LIKE '%.3gp'";

            try (Cursor cursor = resolver.query(filesUri, projection, selection, null,
                    MediaStore.Files.FileColumns.DATE_ADDED + " DESC")) {
                if (cursor == null) return;
                int idCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID);
                int nameCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DISPLAY_NAME);
                int mimeCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.MIME_TYPE);
                int sizeCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.SIZE);
                int dateCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATE_ADDED);
                int dataCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATA);

                while (cursor.moveToNext()) {
                    String path = dataCol >= 0 ? cursor.getString(dataCol) : null;
                    if (path != null) {
                        String norm = normalizePath(path);
                        if (knownPaths.contains(norm) || isSystemRingtoneOrCachePath(path)) {
                            continue;
                        }
                    }

                    long size = sizeCol >= 0 ? cursor.getLong(sizeCol) : 0L;
                    if (size <= 4096) continue;

                    String displayName = nameCol >= 0 ? cursor.getString(nameCol) : fileNameFromPath(path);
                    String mimeType = mimeCol >= 0 ? cursor.getString(mimeCol) : null;
                    if (!isAudioFileName(displayName) && (mimeType == null || !mimeType.startsWith("audio/"))) {
                        continue;
                    }

                    long id = cursor.getLong(idCol);
                    Uri contentUri = ContentUris.withAppendedId(filesUri, id);
                    String trackId = contentUri.toString();
                    if (outMap.containsKey(trackId)) continue;

                    if (path != null) knownPaths.add(normalizePath(path));

                    String folder = "Audio";
                    if (path != null) {
                        File p = new File(path).getParentFile();
                        if (p != null) folder = p.getName();
                    }

                    Track track = new Track(
                            trackId,
                            contentUri,
                            stripExtension(displayName),
                            "Unknown Artist",
                            "Unknown Album",
                            0L,
                            inferFormat(displayName, mimeType),
                            0,
                            0, // sample rate unknown until enriched; never invent 44100
                            mimeType != null ? mimeType : "audio/*",
                            null,
                            size,
                            folder,
                            dateCol >= 0 ? cursor.getLong(dateCol) : 0L,
                            false,
                            favorites.contains(trackId)
                    );
                    outMap.put(trackId, track);
                }
            }
        } catch (Throwable ignored) {}
    }

    private void scanExternalStorageDirectories(
            Map<String, Track> outMap,
            Set<String> knownPaths,
            Set<String> favorites) {
        List<File> roots = new ArrayList<>();
        try {
            File primary = Environment.getExternalStorageDirectory();
            if (primary != null && primary.exists() && primary.canRead()) {
                roots.add(primary);
            }
        } catch (Throwable ignored) {}

        // Also check secondary storage volumes (SD cards) via app external dirs
        try {
            File[] extDirs = appContext.getExternalFilesDirs(null);
            if (extDirs != null) {
                for (File dir : extDirs) {
                    if (dir == null) continue;
                    String abs = dir.getAbsolutePath();
                    int idx = abs.indexOf("/Android/data/");
                    if (idx > 0) {
                        File volRoot = new File(abs.substring(0, idx));
                        if (volRoot.exists() && volRoot.canRead() && !roots.contains(volRoot)) {
                            roots.add(volRoot);
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}

        List<String> unscannedPaths = new ArrayList<>();
        Set<String> visitedDirs = new HashSet<>();
        for (File root : roots) {
            walkAudioDirectory(root, 0, outMap, knownPaths, favorites, unscannedPaths, visitedDirs);
        }

        if (!unscannedPaths.isEmpty()) {
            try {
                MediaScannerConnection.scanFile(
                        appContext,
                        unscannedPaths.toArray(new String[0]),
                        null,
                        null
                );
            } catch (Throwable ignored) {}
        }
    }

    private void walkAudioDirectory(
            File dir,
            int depth,
            Map<String, Track> outMap,
            Set<String> knownPaths,
            Set<String> favorites,
            List<String> unscannedPaths,
            Set<String> visitedDirs) {
        if (dir == null || depth > 6 || !dir.isDirectory() || !dir.canRead()) return;
        try {
            // Symlink cycles / bind mounts must not make the walk revisit trees.
            if (!visitedDirs.add(dir.getCanonicalPath())) return;
        } catch (Throwable ignored) {
            return;
        }
        String name = dir.getName();
        if (name.startsWith(".")) return;
        if (depth <= 2 && ("DCIM".equalsIgnoreCase(name)
                || "Pictures".equalsIgnoreCase(name)
                || "Movies".equalsIgnoreCase(name))) {
            return;
        }
        String absDir = dir.getAbsolutePath().toLowerCase(Locale.US);
        if (absDir.contains("/android/data") || absDir.contains("/android/obb")) {
            return;
        }

        File[] children = dir.listFiles();
        if (children == null) return;

        for (File child : children) {
            if (child.isDirectory()) {
                if (!new File(child, ".nomedia").exists()) {
                    walkAudioDirectory(child, depth + 1, outMap, knownPaths, favorites, unscannedPaths, visitedDirs);
                }
            } else if (child.isFile()) {
                long size = child.length();
                if (size <= 8192) continue;
                String fileName = child.getName();
                if (!isAudioFileName(fileName)) continue;
                String absPath = child.getAbsolutePath();
                String norm = normalizePath(absPath);
                if (knownPaths.contains(norm) || isSystemRingtoneOrCachePath(absPath)) continue;

                knownPaths.add(norm);
                if (unscannedPaths.size() < 2000) {
                    unscannedPaths.add(absPath);
                }

                Uri fileUri = Uri.fromFile(child);
                String trackId = fileUri.toString();
                String folderName = dir.getName();
                String format = inferFormat(fileName, null);

                Track track = new Track(
                        trackId,
                        fileUri,
                        stripExtension(fileName),
                        "Unknown Artist",
                        "Unknown Album",
                        0L,
                        format,
                        0,
                        0, // sample rate unknown until enriched; never invent 44100
                        "audio/*",
                        null,
                        size,
                        folderName.isEmpty() ? "Storage" : folderName,
                        child.lastModified() / 1000L,
                        false,
                        favorites.contains(trackId)
                );
                outMap.put(trackId, track);
            }
        }
    }

    private void loadImportedSafTracks(
            Map<String, Track> outMap,
            Set<String> knownPaths,
            Set<String> favorites) {
        Set<String> stored = safeStringSet(KEY_SAF_URIS);
        Set<String> dead = new HashSet<>();
        for (String uriStr : stored) {
            try {
                Uri uri = Uri.parse(uriStr);
                if (outMap.containsKey(uri.toString())) continue;
                Track track = buildTrackFromUri(uri, favorites, true);
                if (track != null) {
                    outMap.put(track.getId(), track);
                } else {
                    dead.add(uriStr);
                }
            } catch (Throwable e) {
                if (BuildConfig.DEBUG) Log.w(TAG, "dropping unreadable imported uri", e);
                dead.add(uriStr);
            }
        }
        if (!dead.isEmpty()) {
            Set<String> remaining = safeStringSet(KEY_SAF_URIS);
            if (remaining.removeAll(dead)) {
                prefs.edit().putStringSet(KEY_SAF_URIS, remaining).apply();
            }
        }
    }

    private Track buildTrackFromUri(Uri uri, Set<String> favorites, boolean isSaf) {
        ContentResolver resolver = appContext.getContentResolver();
        String displayName = null;
        long size = 0;
        try (Cursor cursor = resolver.query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (nameIdx >= 0) displayName = cursor.getString(nameIdx);
                int sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE);
                if (sizeIdx >= 0) size = cursor.getLong(sizeIdx);
            }
        } catch (Throwable ignored) {}

        String title = stripExtension(displayName != null ? displayName : uri.getLastPathSegment());
        String artist = "Unknown Artist";
        String album = "Imported Audio";
        long duration = 0;
        int bitrateKbps = 0;
        int sampleRate = 0; // unknown until retriever reports it
        String mimeType = null;
        try {
            mimeType = resolver.getType(uri);
        } catch (Throwable e) {
            // SecurityException when the grant was revoked / file deleted: never crash.
            if (BuildConfig.DEBUG) Log.w(TAG, "getType failed for external uri", e);
        }
        boolean retrieverOk = false;

        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(appContext, uri);
            String mTitle = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE);
            if (mTitle != null && !mTitle.trim().isEmpty()) title = mTitle.trim();
            String mArtist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST);
            if (mArtist != null && !mArtist.trim().isEmpty()) artist = mArtist.trim();
            String mAlbum = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM);
            if (mAlbum != null && !mAlbum.trim().isEmpty()) album = mAlbum.trim();
            String mDur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (mDur != null) duration = Long.parseLong(mDur);
            String mBit = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE);
            if (mBit != null) bitrateKbps = Integer.parseInt(mBit) / 1000;
            String mSample = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE);
            if (mSample != null) sampleRate = Integer.parseInt(mSample);
            if (mimeType == null) {
                mimeType = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE);
            }
            retrieverOk = true;
        } catch (Throwable e) {
            if (BuildConfig.DEBUG) Log.w(TAG, "metadata extraction failed for external uri", e);
        } finally {
            try {
                retriever.release();
            } catch (Throwable ignored) {}
        }

        // Reject non-audio / unreadable URIs instead of persisting a dead track.
        String lastSegment = uri.getLastPathSegment();
        boolean audioByName = isAudioFileName(displayName) || isAudioFileName(lastSegment);
        boolean audioByMime = mimeType != null && (mimeType.startsWith("audio/")
                || "application/ogg".equals(mimeType)
                || "application/x-flac".equals(mimeType)
                || "application/octet-stream".equals(mimeType) && audioByName);
        if (!audioByName && !audioByMime) {
            return null;
        }
        if (!retrieverOk && !audioByMime && displayName == null) {
            return null;
        }

        if (bitrateKbps <= 0 && duration > 0 && size > 0) {
            bitrateKbps = (int) ((size * 8L) / duration);
        }

        String format = inferFormat(displayName, mimeType);
        String trackId = uri.toString();
        return new Track(
                trackId,
                uri,
                title.isEmpty() ? "Audio Track" : title,
                artist,
                album,
                duration,
                format,
                bitrateKbps,
                sampleRate,
                mimeType != null ? mimeType : "audio/*",
                null,
                size,
                "Imported",
                System.currentTimeMillis() / 1000L,
                isSaf,
                favorites.contains(trackId)
        );
    }

    public void enrichTrackDetailsAsync(Track track, MetadataCallback callback) {
        if (track == null || callback == null) return;
        boolean submitted = executeSafely(metadataExecutor, () -> {
            int bitrateKbps = track.getBitrateKbps();
            int sampleRate = track.getSampleRateHz();
            long duration = track.getDurationMs();
            String title = track.getTitle();
            String artist = track.getArtist();

            MediaMetadataRetriever retriever = new MediaMetadataRetriever();
            try {
                if ("file".equals(track.getUri().getScheme()) && track.getUri().getPath() != null) {
                    retriever.setDataSource(track.getUri().getPath());
                } else {
                    retriever.setDataSource(appContext, track.getUri());
                }
                String mBit = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE);
                if (mBit != null) {
                    int parsed = Integer.parseInt(mBit) / 1000;
                    if (parsed > 0) bitrateKbps = parsed;
                }
                String mSample = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE);
                if (mSample != null) {
                    int parsed = Integer.parseInt(mSample);
                    if (parsed > 0) sampleRate = parsed;
                }
                if (duration <= 0) {
                    String mDur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                    if (mDur != null) duration = Long.parseLong(mDur);
                }
                if ("Unknown Artist".equals(artist)) {
                    String mArtist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST);
                    if (mArtist != null && !mArtist.trim().isEmpty()) artist = mArtist.trim();
                }
                String mTitle = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE);
                if (mTitle != null && !mTitle.trim().isEmpty() && title.equals(track.getTitle())) {
                    title = mTitle.trim();
                }
            } catch (Throwable ignored) {
            } finally {
                try {
                    retriever.release();
                } catch (Throwable ignored) {}
            }

            Track updated = new Track(
                    track.getId(),
                    track.getUri(),
                    title,
                    artist,
                    track.getAlbum(),
                    duration,
                    track.getFormat(),
                    bitrateKbps,
                    sampleRate,
                    track.getMimeType(),
                    track.getAlbumArtUri(),
                    track.getSizeBytes(),
                    track.getFolderName(),
                    track.getDateAddedSec(),
                    track.isFromSaf(),
                    track.isFavorite()
            );
            mainHandler.post(() -> callback.onMetadataUpdated(updated));
        });
        if (!submitted) {
            mainHandler.post(() -> callback.onMetadataUpdated(track));
        }
    }

    /**
     * Rounds a requested art size down to a shared bucket so nearby sizes
     * (list row vs. mini-player vs. detail) reuse one cached bitmap
     * instead of caching the same cover several times at slightly
     * different resolutions. Decoding happens at the bucket size, so a
     * cached entry is never smaller than its key promises.
     */
    private int artSizeBucket(int targetSizePx) {
        int effective = optimizer.getMaxAlbumArtPx(targetSizePx);
        int[] tiers = {512, 384, 256, 192, 128, 96, 64};
        for (int tier : tiers) {
            if (effective >= tier) return tier;
        }
        return Math.max(32, effective);
    }

    private String artCacheKey(String trackId, int targetSizePx) {
        return trackId + "@" + artSizeBucket(targetSizePx);
    }

    /**
     * Synchronous cache peek for bind-time use (no decode, no posting):
     * returns the cached bitmap for this track/size bucket, or null.
     * Note LruCache.get also refreshes recency, which is desirable here.
     */
    public Bitmap peekCachedArt(Track track, int targetSizePx) {
        if (track == null || track.getId() == null) return null;
        return peekCachedArt(track.getId(), targetSizePx);
    }

    public Bitmap peekCachedArt(String trackId, int targetSizePx) {
        if (trackId == null) return null;
        Bitmap cached = artCache.get(artCacheKey(trackId, targetSizePx));
        return (cached != null && !cached.isRecycled()) ? cached : null;
    }

    public void loadAlbumArtAsync(Track track, int targetSizePx, AlbumArtCallback callback) {
        if (track == null || callback == null) return;
        final int effectiveSize = artSizeBucket(targetSizePx);
        final String cacheKey = track.getId() + "@" + effectiveSize;
        Bitmap cached = artCache.get(cacheKey);
        if (cached != null && !cached.isRecycled()) {
            // Always deliver on the main thread, cache hit or not.
            mainHandler.post(() -> callback.onArtLoaded(track.getId(), cached));
            return;
        }
        if (noArtCache.contains(track.getId()) || shutDown) {
            mainHandler.post(() -> callback.onArtLoaded(track.getId(), null));
            return;
        }
        // Merge identical in-flight requests: only the first caller
        // submits a decode; later callers just join its callback list.
        synchronized (artInFlight) {
            List<AlbumArtCallback> waiters = artInFlight.get(cacheKey);
            if (waiters != null) {
                waiters.add(callback);
                return;
            }
            waiters = new ArrayList<>();
            waiters.add(callback);
            artInFlight.put(cacheKey, waiters);
        }

        boolean submitted = executeSafely(artExecutor, () -> {
            Bitmap rechecked = artCache.get(cacheKey);
            if (rechecked != null && !rechecked.isRecycled()) {
                deliverArt(cacheKey, track.getId(), rechecked);
                return;
            }
            if (noArtCache.contains(track.getId())) {
                deliverArt(cacheKey, track.getId(), null);
                return;
            }
            Bitmap bitmap = null;

            // 1. Fast OS thumbnail on Android 10+ (avoids spinning up full MediaMetadataRetriever per row)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && "content".equals(track.getUri().getScheme())) {
                try {
                    bitmap = appContext.getContentResolver().loadThumbnail(
                            track.getUri(),
                            new Size(effectiveSize, effectiveSize),
                            null
                    );
                } catch (Throwable ignored) {}
            }

            // 2. Crisp two-pass MediaStore albumart URI decode
            if (bitmap == null && track.getAlbumArtUri() != null) {
                try {
                    BitmapFactory.Options bounds = new BitmapFactory.Options();
                    bounds.inJustDecodeBounds = true;
                    try (InputStream probe = appContext.getContentResolver().openInputStream(track.getAlbumArtUri())) {
                        if (probe != null) {
                            BitmapFactory.decodeStream(
                                    new BoundedInputStream(probe, MAX_ART_SOURCE_BYTES), null, bounds);
                        }
                    }
                    // Unknown or absurd source dimensions: never decode at
                    // inSampleSize=1 (a crafted cover could allocate GBs).
                    // Fall through to the embedded-picture path instead.
                    if (!isArtSourceSizeSane(bounds.outWidth, bounds.outHeight)) {
                        throw new IOException("album art source size rejected: "
                                + bounds.outWidth + "x" + bounds.outHeight);
                    }
                    int inSampleSize = 1;
                    int limit = Math.max(1, effectiveSize * 2);
                    while ((bounds.outHeight / inSampleSize) > limit
                            || (bounds.outWidth / inSampleSize) > limit) {
                        inSampleSize *= 2;
                    }
                    try (InputStream rawIs = appContext.getContentResolver().openInputStream(track.getAlbumArtUri());
                         InputStream is = rawIs != null
                                 ? new BoundedInputStream(rawIs, MAX_ART_SOURCE_BYTES) : null) {
                        if (is != null) {
                            BitmapFactory.Options opts = new BitmapFactory.Options();
                            opts.inSampleSize = inSampleSize;
                            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
                            opts.inDither = true;
                            opts.inScaled = false;
                            Bitmap raw = BitmapFactory.decodeStream(is, null, opts);
                            if (raw != null && (raw.getWidth() > effectiveSize * 2 || raw.getHeight() > effectiveSize * 2)) {
                                float scale = Math.min(
                                        (float) effectiveSize / raw.getWidth(),
                                        (float) effectiveSize / raw.getHeight());
                                int scaledW = Math.max(1, Math.round(raw.getWidth() * scale));
                                int scaledH = Math.max(1, Math.round(raw.getHeight() * scale));
                                bitmap = Bitmap.createScaledBitmap(raw, scaledW, scaledH, true);
                                if (bitmap != raw) {
                                    raw.recycle();
                                }
                            } else {
                                bitmap = raw;
                            }
                        }
                    }
                } catch (Throwable ignored) {}
            }

            // 3. Fallback embedded art via MediaMetadataRetriever
            if (bitmap == null) {
                MediaMetadataRetriever retriever = new MediaMetadataRetriever();
                try {
                    if ("file".equals(track.getUri().getScheme()) && track.getUri().getPath() != null) {
                        retriever.setDataSource(track.getUri().getPath());
                    } else {
                        retriever.setDataSource(appContext, track.getUri());
                    }
                    byte[] embedded = retriever.getEmbeddedPicture();
                    if (embedded != null && embedded.length > 0
                            && embedded.length <= MAX_ART_SOURCE_BYTES) {
                        bitmap = decodeSampledBitmap(embedded, effectiveSize, effectiveSize);
                    }
                } catch (Throwable ignored) {
                } finally {
                    try {
                        retriever.release();
                    } catch (Throwable ignored) {}
                }
            }

            bitmap = downscaleArtToLimit(bitmap, Math.max(1, effectiveSize * 2));
            if (bitmap != null) {
                artCache.put(cacheKey, bitmap);
                deliverArt(cacheKey, track.getId(), bitmap);
            } else {
                markNoArt(track.getId());
                deliverArt(cacheKey, track.getId(), null);
            }
        });
        if (!submitted) {
            deliverArt(cacheKey, track.getId(), null);
        }
    }

    /** Removes the in-flight entry and notifies every merged waiter. */
    private void deliverArt(String cacheKey, String trackId, Bitmap bitmap) {
        List<AlbumArtCallback> waiters;
        synchronized (artInFlight) {
            waiters = artInFlight.remove(cacheKey);
        }
        if (waiters == null) return;
        for (AlbumArtCallback waiter : waiters) {
            mainHandler.post(() -> waiter.onArtLoaded(trackId, bitmap));
        }
    }

    private String extractId3UsltLyrics(Uri uri) {
        try (InputStream is = appContext.getContentResolver().openInputStream(uri)) {
            if (is == null) return null;
            byte[] header = new byte[10];
            if (is.read(header) < 10) return null;
            if (header[0] != 'I' || header[1] != 'D' || header[2] != '3') return null;

            int version = header[3] & 0xFF;
            int flags = header[5] & 0xFF;
            int tagSize = ((header[6] & 0x7F) << 21)
                    | ((header[7] & 0x7F) << 14)
                    | ((header[8] & 0x7F) << 7)
                    | (header[9] & 0x7F);
            int toRead = Math.min(tagSize, 256 * 1024);
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int remaining = toRead;
            while (remaining > 0) {
                int r = is.read(buf, 0, Math.min(buf.length, remaining));
                if (r <= 0) break;
                baos.write(buf, 0, r);
                remaining -= r;
            }
            byte[] tagBytes = baos.toByteArray();
            if ((flags & 0x80) != 0) {
                // Undo ID3v2 unsynchronisation (0xFF 0x00 -> 0xFF)
                ByteArrayOutputStream clean = new ByteArrayOutputStream(tagBytes.length);
                for (int i = 0; i < tagBytes.length; i++) {
                    clean.write(tagBytes[i]);
                    if ((tagBytes[i] & 0xFF) == 0xFF && i + 1 < tagBytes.length && tagBytes[i + 1] == 0x00) {
                        i++;
                    }
                }
                tagBytes = clean.toByteArray();
            }
            int pos = 0;
            // Skip ID3v2.3/2.4 extended header if present
            if (version >= 3 && (flags & 0x40) != 0 && tagBytes.length >= 6) {
                int extSize = version >= 4
                        ? (((tagBytes[0] & 0x7F) << 21) | ((tagBytes[1] & 0x7F) << 14) | ((tagBytes[2] & 0x7F) << 7) | (tagBytes[3] & 0x7F))
                        : (((tagBytes[0] & 0xFF) << 24) | ((tagBytes[1] & 0xFF) << 16) | ((tagBytes[2] & 0xFF) << 8) | (tagBytes[3] & 0xFF)) + 4;
                if (extSize > 0 && extSize < tagBytes.length) {
                    pos = extSize;
                }
            }
            boolean isV22 = version == 2;
            int hdrLen = isV22 ? 6 : 10;
            while (pos + hdrLen < tagBytes.length) {
                if (tagBytes[pos] == 0) break;
                String frameId = new String(tagBytes, pos, isV22 ? 3 : 4, StandardCharsets.ISO_8859_1);
                if (frameId.trim().isEmpty()) break;
                int frameSize;
                if (isV22) {
                    frameSize = ((tagBytes[pos + 3] & 0xFF) << 16)
                            | ((tagBytes[pos + 4] & 0xFF) << 8)
                            | (tagBytes[pos + 5] & 0xFF);
                } else if (version >= 4) {
                    frameSize = ((tagBytes[pos + 4] & 0x7F) << 21)
                            | ((tagBytes[pos + 5] & 0x7F) << 14)
                            | ((tagBytes[pos + 6] & 0x7F) << 7)
                            | (tagBytes[pos + 7] & 0x7F);
                } else {
                    frameSize = ((tagBytes[pos + 4] & 0xFF) << 24)
                            | ((tagBytes[pos + 5] & 0xFF) << 16)
                            | ((tagBytes[pos + 6] & 0xFF) << 8)
                            | (tagBytes[pos + 7] & 0xFF);
                }
                if (frameSize <= 0 || pos + hdrLen + frameSize > tagBytes.length) break;
                if (("USLT".equals(frameId) || "ULT".equals(frameId)) && frameSize > 5) {
                    int encoding = tagBytes[pos + hdrLen] & 0xFF;
                    int contentStart = pos + hdrLen + 4;
                    int contentEnd = pos + hdrLen + frameSize;
                    if (encoding == 1 || encoding == 2) {
                        while (contentStart + 1 < contentEnd && !(tagBytes[contentStart] == 0 && tagBytes[contentStart + 1] == 0)) {
                            contentStart += 2;
                        }
                        contentStart = Math.min(contentEnd, contentStart + 2);
                        return new String(tagBytes, contentStart, contentEnd - contentStart,
                                encoding == 2 ? StandardCharsets.UTF_16BE : StandardCharsets.UTF_16).trim();
                    } else {
                        while (contentStart < contentEnd && tagBytes[contentStart] != 0) {
                            contentStart++;
                        }
                        contentStart = Math.min(contentEnd, contentStart + 1);
                        return new String(tagBytes, contentStart, contentEnd - contentStart,
                                encoding == 3 ? StandardCharsets.UTF_8 : StandardCharsets.ISO_8859_1).trim();
                    }
                }
                pos += hdrLen + frameSize;
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static boolean isAudioFileName(String name) {
        if (name == null) return false;
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot >= name.length() - 1) return false;
        String ext = name.substring(dot + 1).toLowerCase(Locale.US);
        return SUPPORTED_AUDIO_EXTENSIONS.contains(ext);
    }

    private static boolean isSystemRingtoneOrCachePath(String path) {
        if (path == null) return false;
        String lower = path.toLowerCase(Locale.US);
        return lower.contains("/android/data/")
                || lower.contains("/android/obb/")
                || lower.contains("/.thumbnails/")
                || lower.contains("/system/media/audio/ui/");
    }

    private static String normalizePath(String path) {
        return path.trim().toLowerCase(Locale.US);
    }

    private static String fileNameFromPath(String path) {
        if (path == null) return "Audio Track";
        int slash = path.lastIndexOf('/');
        return slash >= 0 && slash < path.length() - 1 ? path.substring(slash + 1) : path;
    }

    private static String folderFromRelativePath(String relPath) {
        if (relPath == null || relPath.trim().isEmpty()) return null;
        String trimmed = relPath.endsWith("/") ? relPath.substring(0, relPath.length() - 1) : relPath;
        int slash = trimmed.lastIndexOf('/');
        return slash >= 0 && slash < trimmed.length() - 1 ? trimmed.substring(slash + 1) : trimmed;
    }

    private static boolean isArtSourceSizeSane(int width, int height) {
        return width > 0 && height > 0
                && width <= MAX_ART_SOURCE_DIMENSION
                && height <= MAX_ART_SOURCE_DIMENSION
                && (long) width * (long) height <= MAX_ART_SOURCE_PIXELS;
    }

    /** Final guard for every art path (incl. OS thumbnails): nothing larger
     *  than the limit is cached or handed to the UI. */
    private static Bitmap downscaleArtToLimit(Bitmap bitmap, int limitPx) {
        if (bitmap == null || bitmap.isRecycled()) return null;
        int w = bitmap.getWidth();
        int h = bitmap.getHeight();
        if (w <= limitPx && h <= limitPx) return bitmap;
        float scale = Math.min((float) limitPx / w, (float) limitPx / h);
        int scaledW = Math.max(1, Math.round(w * scale));
        int scaledH = Math.max(1, Math.round(h * scale));
        Bitmap scaled = Bitmap.createScaledBitmap(bitmap, scaledW, scaledH, true);
        if (scaled != bitmap) {
            bitmap.recycle();
        }
        return scaled;
    }

    /** InputStream that fails once more than {@code maxBytes} are read. */
    private static final class BoundedInputStream extends FilterInputStream {
        private final long maxBytes;
        private long readBytes = 0L;

        BoundedInputStream(InputStream in, long maxBytes) {
            super(in);
            this.maxBytes = maxBytes;
        }

        @Override
        public int read() throws IOException {
            int b = super.read();
            if (b >= 0 && ++readBytes > maxBytes) {
                throw new IOException("album art exceeds size limit");
            }
            return b;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int n = super.read(buffer, offset, length);
            if (n > 0) {
                readBytes += n;
                if (readBytes > maxBytes) {
                    throw new IOException("album art exceeds size limit");
                }
            }
            return n;
        }
    }

    private static Bitmap decodeSampledBitmap(byte[] data, int reqWidth, int reqHeight) {
        if (data == null || data.length == 0 || data.length > MAX_ART_SOURCE_BYTES) return null;
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, options);
        if (!isArtSourceSizeSane(options.outWidth, options.outHeight)) return null;
        int inSampleSize = 1;
        int limitW = Math.max(1, reqWidth * 2);
        int limitH = Math.max(1, reqHeight * 2);
        while ((options.outHeight / inSampleSize) > limitH
                || (options.outWidth / inSampleSize) > limitW) {
            inSampleSize *= 2;
        }
        options.inJustDecodeBounds = false;
        options.inSampleSize = inSampleSize;
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        options.inDither = true;
        options.inScaled = false;
        return BitmapFactory.decodeByteArray(data, 0, data.length, options);
    }

    private static String stripExtension(String name) {
        if (name == null) return "Audio Track";
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            return name.substring(0, dot);
        }
        return name;
    }

    private static String inferFormat(String displayName, String mimeType) {
        if (displayName != null) {
            int dot = displayName.lastIndexOf('.');
            if (dot >= 0 && dot < displayName.length() - 1) {
                String ext = displayName.substring(dot + 1).toUpperCase(Locale.US);
                if ("MPGA".equals(ext) || "MPA".equals(ext) || "MPEG".equals(ext) || "MPG".equals(ext)) {
                    return "MP3";
                }
                if (ext.length() <= 5) {
                    return ext;
                }
            }
        }
        if (mimeType != null) {
            String lower = mimeType.toLowerCase(Locale.US);
            if (lower.contains("mpeg") || lower.contains("mp3") || lower.contains("mp2") || lower.contains("mp1")) return "MP3";
            if (lower.contains("flac")) return "FLAC";
            if (lower.contains("wav") || lower.contains("x-wav") || lower.contains("wave")) return "WAV";
            if (lower.contains("opus")) return "OPUS";
            if (lower.contains("ogg") || lower.contains("vorbis")) return "OGG";
            if (lower.contains("mp4") || lower.contains("m4a") || lower.contains("aac")) return "AAC";
            if (lower.contains("amr")) return "AMR";
            if (lower.contains("webm") || lower.contains("matroska")) return "MKA";
            if (lower.contains("aiff") || lower.contains("aif")) return "AIFF";
            if (lower.contains("wma") || lower.contains("ms-wma")) return "WMA";
        }
        return "AUDIO";
    }
}
