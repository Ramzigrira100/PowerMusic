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
    public static final int MAX_BACKUP_JSON_CHARS = 2 * 1024 * 1024;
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
            root.put("version", 2);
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
        return root.toString();
    }

    /** Outcome of an import: how many playlists were restored vs. rejected (limit/corrupt). */
    public static final class ImportResult {
        public final boolean success;
        public final int playlistsImported;
        public final int playlistsSkipped;

        ImportResult(boolean success, int playlistsImported, int playlistsSkipped) {
            this.success = success;
            this.playlistsImported = playlistsImported;
            this.playlistsSkipped = playlistsSkipped;
        }
    }

    private static final class ParsedPlaylist {
        final String name;
        final Set<String> trackIds;

        ParsedPlaylist(String name, Set<String> trackIds) {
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
                    parsedPlaylists.add(new ParsedPlaylist(name, ids));
                }
            }
            // ---- Apply phase ----
            AudioFxEngine fx = AudioFxEngine.getInstance();
            fx.init(context);

            JSONObject audio = root.optJSONObject("audioFx");
            if (audio != null) {
                if (audio.has("customBandGainsDb")) {
                    JSONArray custom = audio.getJSONArray("customBandGainsDb");
                    float[] arr = new float[AudioFxEngine.UI_BAND_COUNT];
                    for (int i = 0; i < Math.min(arr.length, custom.length()); i++) {
                        double raw = custom.optDouble(i, 0.0);
                        if (Double.isNaN(raw) || Double.isInfinite(raw)) {
                            arr[i] = 0f;
                        } else {
                            arr[i] = Math.max(-15f, Math.min(15f, (float) raw));
                        }
                    }
                    fx.setCustomBandGainsDirect(arr);
                }
                EqPreset preset = EqPreset.fromKey(audio.optString("preset", EqPreset.ELECTRONIC.getKey())
                        .trim().toLowerCase(java.util.Locale.US));
                fx.applyPreset(preset);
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
                fx.setEqEnabled(audio.optBoolean("eqEnabled", true));
                fx.setBassBoostPercent(clampInt(audio.optInt("bassPercent", fx.getBassBoostPercent()), 0, 200));
                fx.setVirtualizerPercent(clampInt(audio.optInt("virtualizerPercent", fx.getVirtualizerPercent()), 0, 100));
                fx.setLoudnessPercent(clampInt(audio.optInt("loudnessPercent", fx.getLoudnessPercent()), 0, 100));
                fx.setBalancePercent(clampInt(audio.optInt("balancePercent", 0), -100, 100));
                fx.setSpatial8dEnabled(audio.optBoolean("spatial8dEnabled", false));
                fx.setCrossfadeSeconds(clampInt(audio.optInt("crossfadeSeconds", 0), 0, 10));
                fx.setAutoDeviceEqEnabled(audio.optBoolean("autoDeviceEqEnabled", true));
                fx.setHapticBassEnabled(audio.optBoolean("hapticBassEnabled", false));
                fx.setEdgeGlowEnabled(audio.optBoolean("edgeGlowEnabled", true));
                fx.setAutoBalanceEnabled(audio.optBoolean("autoBalanceEnabled", true));
                fx.setNightWhisperEnabled(audio.optBoolean("nightWhisperEnabled", false));
                fx.setBeatSyncedCrossfadeEnabled(audio.optBoolean("beatSyncedCrossfadeEnabled", true));
                fx.setAmbientClarityPercent(clampInt(audio.optInt("ambientClarityPercent", 0), 0, 100));
                fx.setStemMix(
                        clampInt(audio.optInt("stemVoiceFocusPercent", 100), 0, 150),
                        clampInt(audio.optInt("stemInstrumentalPercent", 100), 0, 150),
                        clampInt(audio.optInt("stemSubBassPercent", 100), 0, 150));
                fx.setSubHarmonicPercent(clampInt(audio.optInt("subHarmonicPercent", fx.getSubHarmonicPercent()), 0, 100));
                fx.setEqualLoudnessEnabled(audio.optBoolean("equalLoudnessEnabled", fx.isEqualLoudnessEnabled()));
                fx.setBassMonoMakerEnabled(audio.optBoolean("bassMonoMakerEnabled", fx.isBassMonoMakerEnabled()));
                fx.setTransientAttackPercent(clampInt(audio.optInt("transientAttackPercent", fx.getTransientAttackPercent()), -50, 100));
                fx.setTruePeakGuardMode(AudioFxEngine.normalizeTruePeakGuardMode(
                        audio.optString("truePeakGuardMode", fx.getTruePeakGuardMode())));
                fx.setSpectralNotchGuardEnabled(audio.optBoolean("spectralNotchGuardEnabled", fx.isSpectralNotchGuardEnabled()));
                fx.setEarFatigueGuardEnabled(audio.optBoolean("earFatigueGuardEnabled", fx.isEarFatigueGuardEnabled()));
            }

            String uiStyleKey = root.optString("uiStyle", "");
            if (!uiStyleKey.isEmpty()) {
                new UiStylePreferences(context).setActiveStyle(UiStyleMode.fromKey(uiStyleKey));
            }

            PlaylistRepository repo = new PlaylistRepository(context);
            int importedPlaylists = 0;
            for (ParsedPlaylist parsed : parsedPlaylists) {
                if (repo.createPlaylistWithTracks(parsed.name, parsed.trackIds) != null) {
                    importedPlaylists++;
                } else {
                    // Limit reached or stored data corrupt: counted, never merged elsewhere.
                    skippedPlaylists++;
                }
            }
            return new ImportResult(true, importedPlaylists, skippedPlaylists);
        } catch (Throwable e) {
            if (BuildConfig.DEBUG) Log.w(TAG, "backup import failed", e);
            return new ImportResult(false, 0, 0);
        }
    }

    private static int clampInt(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }
}