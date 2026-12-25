package com.powermusic.util;

import android.content.Context;
import android.util.Log;
import com.powermusic.BuildConfig;
import androidx.annotation.NonNull;
import com.powermusic.audio.AudioFxEngine;
import com.powermusic.data.PlaylistRepository;
import com.powermusic.model.EqPreset;
import com.powermusic.model.Playlist;
import com.powermusic.ui.theme.UiStyleMode;
import com.powermusic.ui.theme.UiStylePreferences;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Pure Android org.json backup exporter/importer for 10-band EQ, Bass/Balance/8D/Crossfade settings,
 * per-device EQ profiles, and user Playlists.
 */
public final class SettingsBackupManager {
    private static final String TAG = "SettingsBackupManager";
    public static final int MAX_BACKUP_JSON_CHARS = 8 * 1024 * 1024;
    /** Backup format version written by exportBackupJson. */
    public static final int BACKUP_VERSION = 2;
    public static final int MAX_IMPORTED_PLAYLISTS = 100;
    public static final int MAX_TRACKS_PER_PLAYLIST = 2000;
    public static final int MAX_PLAYLIST_NAME_LEN = 120;
    public static final int MAX_TRACK_ID_LEN = 512;

    private SettingsBackupManager() {}

    @NonNull
    public static String exportBackupJson(@NonNull Context context) {
        AudioFxEngine fx = AudioFxEngine.getInstance();
        fx.init(context);
        PlaylistRepository playlistsRepo = new PlaylistRepository(context);

        JSONObject root = new JSONObject();
        try {
            root.put("version", BACKUP_VERSION);
            root.put("app", "PowerMusic");
            
            root.put("uiStyle", new UiStylePreferences(context).getActiveStyle().key);

            JSONObject audio = new JSONObject();
            audio.put("eqEnabled", fx.isEqEnabled());
            audio.put("preset", fx.getCurrentPreset().getKey());
            audio.put("bassPercent", fx.getBassBoostPercent());
            audio.put("virtualizerPercent", fx.getVirtualizerPercent());
            audio.put("loudnessPercent", fx.getLoudnessPercent());
            audio.put("balancePercent", fx.getBalancePercent());
            audio.put("spatial8dEnabled", fx.isSpatial8dEnabled());
            audio.put("crossfadeSeconds", fx.getCrossfadeSeconds());
            audio.put("autoDeviceEqEnabled", fx.isAutoDeviceEqEnabled());
            audio.put("hapticBassEnabled", fx.isHapticBassEnabled());
            audio.put("edgeGlowEnabled", fx.isEdgeGlowEnabled());
            audio.put("autoBalanceEnabled", fx.isAutoBalanceEnabled());
            audio.put("nightWhisperEnabled", fx.isNightWhisperEnabled());
            audio.put("beatSyncedCrossfadeEnabled", fx.isBeatSyncedCrossfadeEnabled());
            audio.put("ambientClarityPercent", fx.getAmbientClarityPercent());
            audio.put("stemVoiceFocusPercent", fx.getStemVoiceFocusPercent());
            audio.put("stemInstrumentalPercent", fx.getStemInstrumentalPercent());
            audio.put("stemSubBassPercent", fx.getStemSubBassPercent());
            audio.put("subHarmonicPercent", fx.getSubHarmonicPercent());
            audio.put("equalLoudnessEnabled", fx.isEqualLoudnessEnabled());
            audio.put("bassMonoMakerEnabled", fx.isBassMonoMakerEnabled());
            audio.put("transientAttackPercent", fx.getTransientAttackPercent());
            audio.put("truePeakGuardMode", fx.getTruePeakGuardMode());
            audio.put("spectralNotchGuardEnabled", fx.isSpectralNotchGuardEnabled());
            audio.put("earFatigueGuardEnabled", fx.isEarFatigueGuardEnabled());

            JSONArray bandsArr = new JSONArray();
            for (float db : fx.getUiBandGainsDb()) {
                bandsArr.put(db);
            }
            audio.put("bandGainsDb", bandsArr);

            JSONArray customArr = new JSONArray();
            for (float db : fx.getSavedCustomBandGainsDb()) {
                customArr.put(db);
            }
            audio.put("customBandGainsDb", customArr);
            root.put("audioFx", audio);

            JSONArray plsArr = new JSONArray();
            for (Playlist pl : playlistsRepo.getPlaylists()) {
                JSONObject pObj = new JSONObject();
                pObj.put("id", pl.getId());
                pObj.put("name", pl.getName());
                JSONArray trackIds = new JSONArray();
                for (String tid : pl.getTrackIds()) {
                    trackIds.put(tid);
                }
                pObj.put("trackIds", trackIds);
                plsArr.put(pObj);
            }
            root.put("playlists", plsArr);
        } catch (Throwable e) {
            // Never hand back a partial backup that the UI would report as success.
            if (BuildConfig.DEBUG) Log.w(TAG, "backup export failed", e);
            return "";
        }
        String json = root.toString();
        if (json.length() > MAX_BACKUP_JSON_CHARS) {
            // A file our own importer would reject must not be reported as a
            // successful backup.
            if (BuildConfig.DEBUG) Log.w(TAG, "backup export exceeds import size limit");
            return "";
        }
        return json;
    }

    /** Outcome of an import: how many playlists were restored vs. rejected (limit/corrupt). */
    public static final class ImportResult {
        public final boolean success;
        public final int playlistsImported;
        /** Playlists not created: limit reached or unreadable entry. */
        public final int playlistsSkipped;
        /** Playlists already present (same id, or same name + track set):
         *  re-importing a backup never duplicates them. */
        public final int playlistsDuplicated;

        ImportResult(boolean success, int playlistsImported, int playlistsSkipped) {
            this(success, playlistsImported, playlistsSkipped, 0);
        }

        ImportResult(boolean success, int playlistsImported, int playlistsSkipped,
                     int playlistsDuplicated) {
            this.success = success;
            this.playlistsImported = playlistsImported;
            this.playlistsSkipped = playlistsSkipped;
            this.playlistsDuplicated = playlistsDuplicated;
        }
    }

    private static final class ParsedPlaylist {
        final String id;
        final String name;
        final Set<String> trackIds;

        ParsedPlaylist(String id, String name, Set<String> trackIds) {
            this.id = id;
            this.name = name;
            this.trackIds = trackIds;
        }
    }

    public static boolean importBackupJson(@NonNull Context context, @NonNull String jsonText) {
        return importBackupJsonDetailed(context, jsonText).success;
    }

    /**
     * Validates and parses the whole payload (including every playlist) BEFORE mutating
     * any setting, so a malformed backup cannot half-apply. Playlists that hit the
     * {@link PlaylistRepository#MAX_PLAYLISTS} limit are counted as skipped, never merged
     * into an existing playlist. Call off the UI thread: parsing/serialization is heavy.
     */
    @NonNull
    public static ImportResult importBackupJsonDetailed(@NonNull Context context, @NonNull String jsonText) {
        if (jsonText == null || jsonText.isEmpty() || jsonText.length() > MAX_BACKUP_JSON_CHARS) {
            return new ImportResult(false, 0, 0);
        }
        try {
            JSONObject root = new JSONObject(jsonText);
            String appTag = root.optString("app", "");
            if (!appTag.isEmpty() && !"PowerMusic".equals(appTag) && !"NeonWave".equals(appTag)) {
                return new ImportResult(false, 0, 0);
            }
            if (root.has("version")) {
                Object versionValue = root.get("version");
                if (!(versionValue instanceof Number)
                        || ((Number) versionValue).intValue() < 1
                        || ((Number) versionValue).intValue() > BACKUP_VERSION) {
                    // A newer/unknown format must not be half-applied and
                    // then reported as a successful restore.
                    return new ImportResult(false, 0, 0);
                }
            }
            boolean hasAudioSection = root.optJSONObject("audioFx") != null;
            boolean hasPlaylistsSection = root.optJSONArray("playlists") != null;
            boolean hasUiStyleSection = !root.optString("uiStyle", "").trim().isEmpty();
            if (!hasAudioSection && !hasPlaylistsSection && !hasUiStyleSection) {
                // Nothing recognisable to restore: not a successful import.
                return new ImportResult(false, 0, 0);
            }
            // ---- Validation phase: no mutation below this line may fail on bad input ----
            JSONObject audioCheck = root.optJSONObject("audioFx");
            if (audioCheck != null) {
                if (audioCheck.has("customBandGainsDb")
                        && !(audioCheck.get("customBandGainsDb") instanceof JSONArray)) {
                    return new ImportResult(false, 0, 0);
                }
                if (audioCheck.has("bandGainsDb")
                        && !(audioCheck.get("bandGainsDb") instanceof JSONArray)) {
                    return new ImportResult(false, 0, 0);
                }
            }
            List<ParsedPlaylist> parsedPlaylists = new ArrayList<>();
            int skippedPlaylists = 0;
            JSONArray plsCheck = root.optJSONArray("playlists");
            if (plsCheck != null) {
                int maxPlaylists = Math.min(MAX_IMPORTED_PLAYLISTS, plsCheck.length());
                skippedPlaylists += plsCheck.length() - maxPlaylists;
                for (int i = 0; i < maxPlaylists; i++) {
                    JSONObject pObj = plsCheck.optJSONObject(i);
                    if (pObj == null) { skippedPlaylists++; continue; }
                    String rawName = pObj.optString("name", "")
                            .replaceAll("[\\p{Cntrl}]", " ")
                            .trim();
                    if (rawName.isEmpty()) { skippedPlaylists++; continue; }
                    String name = rawName.length() > MAX_PLAYLIST_NAME_LEN
                            ? rawName.substring(0, MAX_PLAYLIST_NAME_LEN)
                            : rawName;
                    JSONArray trackIds = pObj.optJSONArray("trackIds");
                    if (trackIds == null) {
                        trackIds = pObj.optJSONArray("tracks");
                    }
                    Set<String> ids = new LinkedHashSet<>();
                    if (trackIds != null) {
                        int maxTracks = Math.min(MAX_TRACKS_PER_PLAYLIST, trackIds.length());
                        for (int j = 0; j < maxTracks; j++) {
                            String id = trackIds.optString(j, "")
                                    .replaceAll("[\\p{Cntrl}]", "")
                                    .trim();
                            if (!id.isEmpty() && id.length() <= MAX_TRACK_ID_LEN) {
                                ids.add(id);
                            }
                        }
                    }
                    String playlistId = pObj.optString("id", "")
                            .replaceAll("[\\p{Cntrl}]", "")
                            .trim();
                    if (playlistId.length() > 128) playlistId = "";
                    parsedPlaylists.add(new ParsedPlaylist(playlistId, name, ids));
                }
            }
            // ---- Apply phase ----
            AudioFxEngine fx = AudioFxEngine.getInstance();
            fx.init(context);

            boolean appliedAnything = false;
            JSONObject audio = root.optJSONObject("audioFx");
            if (audio != null) {
                // Missing fields keep the CURRENT value: an absent field in
                // the backup must never reset a setting to an invented
                // default.
                if (audio.has("customBandGainsDb")) {
                    JSONArray custom = audio.getJSONArray("customBandGainsDb");
                    float[] arr = fx.getSavedCustomBandGainsDb();
                    if (arr.length != AudioFxEngine.UI_BAND_COUNT) {
                        float[] resized = new float[AudioFxEngine.UI_BAND_COUNT];
                        System.arraycopy(arr, 0, resized, 0,
                                Math.min(arr.length, resized.length));
                        arr = resized;
                    }
                    for (int i = 0; i < Math.min(arr.length, custom.length()); i++) {
                        double raw = custom.optDouble(i, arr[i]);
                        if (!Double.isNaN(raw) && !Double.isInfinite(raw)) {
                            arr[i] = Math.max(-15f, Math.min(15f, (float) raw));
                        }
                    }
                    fx.setCustomBandGainsDirect(arr);
                }
                if (audio.has("preset")) {
                    // Only a known preset key is applied; an unknown/missing
                    // one must not silently switch the user to ELECTRONIC.
                    String presetKey = audio.optString("preset", "")
                            .trim().toLowerCase(java.util.Locale.US);
                    for (EqPreset candidate : EqPreset.values()) {
                        if (candidate.getKey().equals(presetKey)
                                || candidate.name().equalsIgnoreCase(presetKey)) {
                            fx.applyPreset(candidate);
                            break;
                        }
                    }
                }
                if (audio.has("bandGainsDb")) {
                    // Restore the exact exported UI curve when it differs from the preset
                    // (previously exported but silently dropped on import).
                    JSONArray bands = audio.getJSONArray("bandGainsDb");
                    float[] current = fx.getUiBandGainsDb();
                    for (int i = 0; i < Math.min(current.length, bands.length()); i++) {
                        double raw = bands.optDouble(i, current[i]);
                        float target = (Double.isNaN(raw) || Double.isInfinite(raw))
                                ? current[i]
                                : Math.max(-15f, Math.min(15f, (float) raw));
                        if (Math.abs(target - current[i]) > 0.01f) {
                            fx.setUiBandGainDb(i, target);
                        }
                    }
                }
                fx.setEqEnabled(audio.optBoolean("eqEnabled", fx.isEqEnabled()));
                fx.setBassBoostPercent(clampInt(audio.optInt("bassPercent", fx.getBassBoostPercent()), 0, 200));
                fx.setVirtualizerPercent(clampInt(audio.optInt("virtualizerPercent", fx.getVirtualizerPercent()), 0, 100));
                fx.setLoudnessPercent(clampInt(audio.optInt("loudnessPercent", fx.getLoudnessPercent()), 0, 100));
                fx.setBalancePercent(clampInt(audio.optInt("balancePercent", fx.getBalancePercent()), -100, 100));
                fx.setSpatial8dEnabled(audio.optBoolean("spatial8dEnabled", fx.isSpatial8dEnabled()));
                fx.setCrossfadeSeconds(clampInt(audio.optInt("crossfadeSeconds", fx.getCrossfadeSeconds()), 0, 10));
                fx.setAutoDeviceEqEnabled(audio.optBoolean("autoDeviceEqEnabled", fx.isAutoDeviceEqEnabled()));
                fx.setHapticBassEnabled(audio.optBoolean("hapticBassEnabled", fx.isHapticBassEnabled()));
                fx.setEdgeGlowEnabled(audio.optBoolean("edgeGlowEnabled", fx.isEdgeGlowEnabled()));
                fx.setAutoBalanceEnabled(audio.optBoolean("autoBalanceEnabled", fx.isAutoBalanceEnabled()));
                fx.setNightWhisperEnabled(audio.optBoolean("nightWhisperEnabled", fx.isNightWhisperEnabled()));
                fx.setBeatSyncedCrossfadeEnabled(audio.optBoolean("beatSyncedCrossfadeEnabled", fx.isBeatSyncedCrossfadeEnabled()));
                fx.setAmbientClarityPercent(clampInt(audio.optInt("ambientClarityPercent", fx.getAmbientClarityPercent()), 0, 100));
                fx.setStemMix(
                        clampInt(audio.optInt("stemVoiceFocusPercent", fx.getStemVoiceFocusPercent()), 0, 150),
                        clampInt(audio.optInt("stemInstrumentalPercent", fx.getStemInstrumentalPercent()), 0, 150),
                        clampInt(audio.optInt("stemSubBassPercent", fx.getStemSubBassPercent()), 0, 150));
                fx.setSubHarmonicPercent(clampInt(audio.optInt("subHarmonicPercent", fx.getSubHarmonicPercent()), 0, 100));
                fx.setEqualLoudnessEnabled(audio.optBoolean("equalLoudnessEnabled", fx.isEqualLoudnessEnabled()));
                fx.setBassMonoMakerEnabled(audio.optBoolean("bassMonoMakerEnabled", fx.isBassMonoMakerEnabled()));
                fx.setTransientAttackPercent(clampInt(audio.optInt("transientAttackPercent", fx.getTransientAttackPercent()), -50, 100));
                fx.setTruePeakGuardMode(AudioFxEngine.normalizeTruePeakGuardMode(
                        audio.optString("truePeakGuardMode", fx.getTruePeakGuardMode())));
                fx.setSpectralNotchGuardEnabled(audio.optBoolean("spectralNotchGuardEnabled", fx.isSpectralNotchGuardEnabled()));
                fx.setEarFatigueGuardEnabled(audio.optBoolean("earFatigueGuardEnabled", fx.isEarFatigueGuardEnabled()));
                appliedAnything = hasAnyKnownAudioKey(audio);
            }

            String uiStyleKey = root.optString("uiStyle", "").trim();
            if (!uiStyleKey.isEmpty()) {
                for (UiStyleMode candidate : UiStyleMode.values()) {
                    if (candidate.key.equals(uiStyleKey)) {
                        new UiStylePreferences(context).setActiveStyle(candidate);
                        appliedAnything = true;
                        break;
                    }
                }
            }

            PlaylistRepository repo = new PlaylistRepository(context);
            List<Playlist> existingPlaylists = new ArrayList<>(repo.getPlaylists());
            int importedPlaylists = 0;
            int duplicatedPlaylists = 0;
            for (ParsedPlaylist parsed : parsedPlaylists) {
                boolean duplicate = false;
                for (Playlist existing : existingPlaylists) {
                    boolean sameId = !parsed.id.isEmpty() && parsed.id.equals(existing.getId());
                    boolean sameNameAndTracks = parsed.name.equalsIgnoreCase(existing.getName())
                            && parsed.trackIds.equals(new LinkedHashSet<>(existing.getTrackIds()));
                    if (sameId || sameNameAndTracks) {
                        duplicate = true;
                        break;
                    }
                }
                if (duplicate) {
                    duplicatedPlaylists++;
                    continue;
                }
                Playlist created = repo.createPlaylistWithTracks(
                        parsed.name, parsed.trackIds,
                        parsed.id.isEmpty() ? null : parsed.id);
                if (created != null) {
                    importedPlaylists++;
                    existingPlaylists.add(created);
                } else {
                    // Limit reached or stored data corrupt: counted, never merged elsewhere.
                    skippedPlaylists++;
                }
            }
            // Success only when something was actually restored, or the
            // backup's playlists were already present. A backup whose every
            // playlist was skipped (limit/corrupt) is a failure, with the
            // counts preserved for the UI message.
            boolean success = appliedAnything || importedPlaylists > 0 || duplicatedPlaylists > 0;
            return new ImportResult(success, importedPlaylists, skippedPlaylists, duplicatedPlaylists);
        } catch (Throwable e) {
            if (BuildConfig.DEBUG) Log.w(TAG, "backup import failed", e);
            return new ImportResult(false, 0, 0);
        }
    }

    private static boolean hasAnyKnownAudioKey(JSONObject audio) {
        String[] knownKeys = {
                "customBandGainsDb", "bandGainsDb", "preset", "eqEnabled",
                "bassPercent", "virtualizerPercent", "loudnessPercent",
                "balancePercent", "spatial8dEnabled", "crossfadeSeconds",
                "autoDeviceEqEnabled", "hapticBassEnabled", "edgeGlowEnabled",
                "autoBalanceEnabled", "nightWhisperEnabled",
                "beatSyncedCrossfadeEnabled", "ambientClarityPercent",
                "stemVoiceFocusPercent", "stemInstrumentalPercent",
                "stemSubBassPercent", "subHarmonicPercent",
                "equalLoudnessEnabled", "bassMonoMakerEnabled",
                "transientAttackPercent", "truePeakGuardMode",
                "spectralNotchGuardEnabled", "earFatigueGuardEnabled"
        };
        for (String key : knownKeys) {
            if (audio.has(key)) return true;
        }
        return false;
    }

    private static int clampInt(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }
}