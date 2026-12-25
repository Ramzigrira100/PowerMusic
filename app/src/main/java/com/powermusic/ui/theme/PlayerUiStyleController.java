package com.powermusic.ui.theme;

import android.app.Activity;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.media3.common.Player;
import com.powermusic.R;
import com.powermusic.audio.AudioFxEngine;
import com.powermusic.data.AudioLibraryRepository;
import com.powermusic.model.EqPreset;
import com.powermusic.model.Track;
import com.powermusic.ui.adapter.PresetAdapter;
import com.powermusic.ui.adapter.TrackAdapter;
import com.powermusic.ui.views.AmberCurveGraphView;
import com.powermusic.ui.views.AmberRingDialView;
import com.powermusic.ui.views.HardwareVuGaugeView;
import com.powermusic.ui.views.KnurledRackKnobView;
import com.powermusic.ui.views.MagentaBigKnobView;
import com.powermusic.ui.views.ModernDigitalMeterView;
import com.powermusic.ui.views.Neon3dEmblemView;
import com.powermusic.ui.views.NeonEqualizerView;
import com.powermusic.ui.views.NeonWaveV2BassWarnBarView;
import com.powermusic.ui.views.NeonWaveV2FiveBandEqView;
import com.powermusic.ui.views.NeonWaveV2SpectrumBarsView;
import com.powermusic.ui.views.NeonWaveV2VuMeterView;
import com.powermusic.ui.views.NeonWaveV2WaveView;
import com.powermusic.ui.views.NeonWaveformView;
import com.powermusic.ui.views.RetroVinylView;
import com.powermusic.ui.views.RotaryKnobView;
import com.powermusic.ui.views.SignalWarningLampsView;
import com.powermusic.ui.views.StudioLights;
import com.powermusic.ui.views.SpeakerMetricsView;
import com.powermusic.ui.views.VerticalHardwareFaderView;
import com.powermusic.util.TimeFormatter;
import com.google.android.material.imageview.ShapeableImageView;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;

public class PlayerUiStyleController {

    public interface ActionsCallback {
        void onPlayPauseClicked();
        void onNextClicked();
        void onPrevClicked();
        void onShuffleClicked();
        void onRepeatClicked();
        void onFavoriteClicked();
        void onMoreOptionsClicked();
        void onLyricsClicked();
        void onAbLoopClicked();
        void onSeekTo(int positionMs);
        void onUserSeekingChanged(boolean seeking);
        void onTrebleKnobChanged(int treblePercent);
        void onGainKnobsChanged(float gainLDb, float gainRDb);
        void onUiStyleButtonClicked();
        void onStageVisibilityUpdated();
        void onDriveClicked();
        void onPickFilesClicked();
        void onRescanClicked();
        void onAudioLabClicked();
        void onProAnalysisClicked();
        void onNeuroBassLabClicked();
        void onDisplayStemsClicked();
        void onDiscoModeQuickClicked();
        void onStage3DClicked();
        void onPresetCycleClicked();
        void onJumpToUpNextClicked();
        void onFxStateChangedFromCustomStage();
    }

    private final Activity activity;
    private final UiStylePreferences prefs;
    private final AudioLibraryRepository repository;
    private final AudioFxEngine fxEngine;
    private final ActionsCallback callback;

    // Shared host views
    private View rootScroll;
    private ImageView skinWallpaperBg;
    private View skinWallpaperScrim;
    private UiStyleMode lastWallpaperMode;
    private Bitmap wallpaperBitmap;
    /**
     * Wallpaper JPEG decode runs here, never on the UI thread (a
     * 720x1280 decode on every style switch used to jank the switch
     * animation). Single thread serializes decodes; the generation
     * counter makes rapid A->B->A switches safe: superseded tasks skip
     * their decode entirely, and a bitmap that finishes after a newer
     * switch (or after {@link #shutdown()}) is recycled, never shown.
     * The previous wallpaper simply stays visible until the new one is
     * ready, so the appearance is unchanged apart from no freeze.
     */
    private volatile ExecutorService wallpaperExecutor;
    private final Object wallpaperExecutorLock = new Object();
    private final AtomicInteger wallpaperGeneration = new AtomicInteger(0);
    private final Handler wallpaperMainHandler = new Handler(Looper.getMainLooper());
    private View headerRackPlate;
    private View meterRackPlate;
    private View heroPlayerCard;
    private View cardEqPresets;
    private View cardAudioFrequency;
    private View cardUpNext;
    private Neon3dEmblemView headerEmblem3d;
    private TextView headerAppTitle;
    private TextView badgeBrandSubtitle;
    private View btnUiStyle;
    private ImageView iconUiStyle;
    private TextView textUiStyleLabel;
    private ImageButton btnDriveMode;
    private ImageButton btnPickFiles;
    private ImageButton btnRescan;
    private TextView sectionEqPresetsTitle;
    private TextView sectionAudioFreqTitle;
    private TextView sectionUpNextTitle;
    private ImageView iconEqPresets;
    private ImageView iconUpNext;
    private TextView btnSortTracks;
    private ImageButton btnToggleSearch;
    private TextView badgeEqMode;
    private View btnMeterPower;
    private ImageView iconMeterPower;
    private TextView textMeterPower;
    private View btnMeterSwitch;
    private ImageView iconMeterSwitch;
    private TextView textMeterSwitch;
    private View btnDiscoModeToggle;
    private ImageView iconDiscoModeToggle;
    private TextView textDiscoModeToggle;
    private ImageButton heroBtnShuffle;
    private ImageButton heroBtnPrev;
    private ImageButton heroBtnPlayPause;
    private ImageButton heroBtnNext;
    private ImageButton heroBtnRepeat;
    private ImageButton heroBtnFavorite;
    private ImageButton heroBtnMoreOptions;
    private View boxSubBassDrive;
    private TrackAdapter trackAdapter;
    private PresetAdapter presetAdapter;
    private NeonEqualizerView equalizerView;

    // 04 Amber Ember Console views
    private View amberStage;
    private RotaryKnobView amberKnobGain;
    private RotaryKnobView amberKnobComp;
    private RotaryKnobView amberKnobHpf;
    private RotaryKnobView amberKnobWidth;
    private TextView amberStatusHz;
    private TextView amberStatusDbfs;
    private TextView amberBtnDspToggle;
    private AmberRingDialView amberRingDial;
    private TextView amberTitle;
    private TextView amberArtist;
    private TextView amberMetricTp;
    private TextView amberMetricGr;
    private TextView amberMetricBti;
    private SeekBar amberSeekBar;
    private TextView amberElapsedTime;
    private TextView amberRemainingTime;
    private AmberCurveGraphView amberCurveGraph;
    private TextView amberReadoutBass;
    private TextView amberReadoutSpl;
    private VerticalHardwareFaderView amberFaderSub;
    private VerticalHardwareFaderView amberFaderAir;
    private VerticalHardwareFaderView amberFaderOut;
    private ImageButton amberBtnFavorite;
    private ImageButton amberBtnShuffle;
    private ImageButton amberBtnPrev;
    private ImageButton amberBtnPlayPause;
    private ImageButton amberBtnNext;
    private ImageButton amberBtnRepeat;
    private ImageButton amberBtnMore;

    // 05 Magenta Big-Knob Deck views
    private View magentaStage;
    private TextView magentaTitle;
    private TextView magentaArtist;
    private ImageButton magentaBtnFavorite;
    private ImageButton magentaBtnMore;
    private MagentaBigKnobView magentaBigKnob;
    private RotaryKnobView magentaKnobGain;
    private RotaryKnobView magentaKnobBass;
    private RotaryKnobView magentaKnobAir;
    private RotaryKnobView magentaKnobPan;
    private RotaryKnobView magentaKnobWidth;
    private RotaryKnobView magentaKnobTube;
    private VerticalHardwareFaderView magentaFaderLimit;
    private VerticalHardwareFaderView magentaFaderComp;
    private VerticalHardwareFaderView magentaFaderHpf;
    private TextView magentaPadSub;
    private TextView magentaPadAir;
    private TextView magentaPadMono;
    private TextView magentaPadMute;
    private HardwareVuGaugeView magentaVuGauge;
    private View magentaRockerEq;
    private TextView magentaToggleEqLeft;
    private TextView magentaToggleEqRight;
    private View magentaRockerTube;
    private TextView magentaToggleTubeLeft;
    private TextView magentaToggleTubeRight;
    private SeekBar magentaSeekBar;
    private TextView magentaCurrentTime;
    private TextView magentaTotalTime;
    private ImageButton magentaBtnShuffle;
    private ImageButton magentaBtnPrev;
    private ImageButton magentaBtnPlayPause;
    private ImageButton magentaBtnNext;
    private ImageButton magentaBtnRepeat;
    private boolean magentaMuted = false;
    private int magentaPreMuteVolumePct = 55;

    // 06 Magma Tube Rack views
    private View magmaStage;
    private FourNewStagesHelper fourStagesHelper;
    private AcousticWaveStageHelper acousticStageHelper;
    private TextView magmaTitle;
    private TextView magmaArtist;
    private ImageButton magmaBtnFavorite;
    private ImageButton magmaBtnMore;
    private KnurledRackKnobView magmaKnobSens;
    private KnurledRackKnobView magmaKnobRelief;
    private KnurledRackKnobView magmaKnobBeauty;
    private HardwareVuGaugeView magmaVuMeter;
    private KnurledRackKnobView magmaKnobBeast;
    private View magmaPeakBarL;
    private KnurledRackKnobView magmaKnobOut;
    private View magmaPeakBarR;
    private KnurledRackKnobView magmaKnobPre;
    private KnurledRackKnobView magmaKnobPost;
    private KnurledRackKnobView magmaKnobMix;
    private TextView magmaBtnTx;
    private TextView magmaBtnTypeAb;
    private SeekBar magmaSeekBar;
    private TextView magmaCurrentTime;
    private TextView magmaTotalTime;
    private ImageButton magmaBtnShuffle;
    private ImageButton magmaBtnPrev;
    private ImageButton magmaBtnPlayPause;
    private ImageButton magmaBtnNext;
    private ImageButton magmaBtnRepeat;

    // 03 Retro Vinyl views
    private View retroStage;
    private RetroVinylView retroVinylView;
    private TextView retroTitle;
    private TextView retroArtist;
    private ImageButton retroBtnFavorite;
    private ImageButton retroBtnMore;
    private SeekBar retroSeekBar;
    private TextView retroCurrentTime;
    private TextView retroTotalTime;
    private ImageButton retroBtnShuffle;
    private ImageButton retroBtnPrev;
    private ImageButton retroBtnPlayPause;
    private ImageButton retroBtnNext;
    private ImageButton retroBtnRepeat;
    private ModernDigitalMeterView retroDigitalMeter;
    private SignalWarningLampsView signalWarningLampsView;
    private RotaryKnobView retroKnobVolume;
    private RotaryKnobView retroKnobBass;
    private RotaryKnobView retroKnobTreble;

    // 02 Liquid Glass views
    private View liquidStage;
    private ShapeableImageView liquidArtPrev;
    private ShapeableImageView liquidArtCenter;
    private ShapeableImageView liquidArtNext;
    private TextView liquidTitle;
    private TextView liquidArtist;
    private ImageButton liquidBtnMore;
    private ImageButton liquidBtnFavorite;
    private SeekBar liquidSeekBar;
    private TextView liquidCurrentTime;
    private TextView liquidTotalTime;
    private ImageButton liquidBtnShuffle;
    private ImageButton liquidBtnPrev;
    private ImageButton liquidBtnPlayPause;
    private ImageButton liquidBtnNext;
    private ImageButton liquidBtnRepeat;



    // 00 NeonWave V2 Cyber Deck views
    private View neonWaveV2Stage;
    private Neon3dEmblemView nwv2Emblem3d;
    private TextView nwv2HeaderTitle;
    private View nwv2BtnProAnalysis;
    private View nwv2BtnNeuroBassLab;
    private View nwv2BtnDrive;
    private View nwv2BtnPickFiles;
    private View nwv2BtnRescan;
    private View nwv2BtnAudioLab;
    private View nwv2BtnDisplayStems;
    private View nwv2BtnCyber;
    private View nwv2BtnDiscoMode;
    private TextView nwv2TextDisco;
    private ShapeableImageView nwv2AlbumArt;
    private TextView nwv2Title;
    private TextView nwv2Artist;
    private TextView nwv2FormatBadge;
    private TextView nwv2LyricsChip;
    private TextView nwv2WaveModeBadge;
    private TextView nwv2BtnAbLoop;
    private ImageButton nwv2BtnFavorite;
    private ImageButton nwv2BtnMore;
    private NeonWaveformView nwv2Waveform;
    private SeekBar nwv2SeekBar;
    private TextView nwv2CurrentTime;
    private TextView nwv2TotalTime;
    private ImageButton nwv2BtnShuffle;
    private ImageButton nwv2BtnPrev;
    private ImageButton nwv2BtnPlayPause;
    private ImageButton nwv2BtnNext;
    private ImageButton nwv2BtnRepeat;
    private TextView nwv2VuSessionInfo;
    private NeonWaveV2VuMeterView nwv2VuL;
    private NeonWaveV2VuMeterView nwv2VuR;
    private NeonWaveV2VuMeterView nwv2VuMaster;
    private NeonWaveV2VuMeterView nwv2VuBass;
    private RotaryKnobView nwv2KnobGainL;
    private RotaryKnobView nwv2KnobBass;
    private RotaryKnobView nwv2KnobClarity;
    private RotaryKnobView nwv2KnobPan;
    private RotaryKnobView nwv2KnobWidth;
    private RotaryKnobView nwv2KnobLoud;
    private RotaryKnobView nwv2KnobMasterVol;
    private RotaryKnobView nwv2KnobMasterLimiter;
    private RotaryKnobView nwv2KnobMasterComp;
    private RotaryKnobView nwv2KnobBassSub;
    private RotaryKnobView nwv2KnobBassPunch;
    private RotaryKnobView nwv2KnobBassDrive;
    private NeonWaveV2SpectrumBarsView nwv2SpectrumBars;
    private NeonWaveV2BassWarnBarView nwv2BassWarnSpectrum;
    private TextView nwv2BadgeDspLive;
    private NeonWaveV2WaveView nwv2DspWave;
    private TextView nwv2BtnSnapAb;
    private TextView nwv2BtnQuickMode;
    private TextView nwv2BtnBpmStudio;
    private TextView nwv2BtnStage3d;
    private View nwv2SmartAudioCard;
    private View nwv2SmartActivePill;
    private View nwv2SmartActiveDot;
    private TextView nwv2SmartActiveText;
    private NeonWaveV2FiveBandEqView nwv2FiveBandEq;
    private NeonWaveV2BassWarnBarView nwv2BassWarnSmart;
    private View nwv2BtnCompRatio;
    private TextView nwv2TextCompRatio;
    private ImageButton nwv2BtnJumpUpNext;
    private TextView nwv2BtnPresetCycle;
    private NeonWaveV2BassWarnBarView nwv2BassLedStrip;
    private NeonEqualizerView nwv2EqualizerView;
    private NeonWaveV2BassWarnBarView nwv2BassWarnEq;
    private NeonWaveV2WaveView nwv2LayersWave;
    private SpeakerMetricsView nwv2SpeakerMetricsView;
    private final float[] nwv2SpeakerResponseCurve = new float[48];
    private int lastSyncedSysVolPct = -1;
    // BIG KNOB drag state: last percent emitted by the knob (for zero-
    // crossing detection), when the last drag ended (600 ms telemetry
    // guard), and the single pending release re-sync.
    private int magentaKnobPrevPercent = -1;
    private long magentaKnobDragEndedAtMs = 0L;
    private Runnable magentaKnobReleaseSync;
    // Amber SPL estimate cache (volume dB + calibration), refreshed ~2 Hz.
    private long amberSplCacheAtMs = 0L;
    private float amberSplVolumeDb = Float.NaN;
    private float amberSplCalibDb = 0f;
    private boolean amberSplMuted = false;
    private int lastSessionSampleRate = -1;
    private int lastSessionBitDepth = -1;
    private int lastDisplayedBpm = -1;

    // Warning lamps home (global slot under the stage frame) for reparenting
    // into the active stage; hero themes keep the global slot.
    private ViewGroup lampsHomeParent;
    private int lampsHomeIndex = -1;
    private ViewGroup.LayoutParams lampsHomeParams;
    // Limiter telemetry (output-delay aligned by MainActivity) for honest
    // GR / ceiling / requested-effective-held Gain readout.
    private float liveLimiterGrDb = 0f;
    private float liveLimiterCeilingDb = -1f;
    private float liveGainRequestedDb = 0f;
    private float liveGainEffectiveDb = 0f;
    private float liveGainHeldBackDb = 0f;
    private String lastVuSessionText = null;
    private long lastVuSessionKey = Long.MIN_VALUE;
    // Last unified bass telemetry (for one-shot device-change refresh)
    private int lastBassPercent = 0;
    private float lastBassDb = -48f;
    private float lastVolumeScale = 1f;

    private UiStyleMode currentMode = UiStyleMode.NEON_WAVE_V2;
    private boolean showEqDeck = true;
    private NeonPalette activePalette = NeonPalette.DEFAULT;
    private String currentTrackId = null;
    private boolean isPlayingState = false;
    private boolean lastSignalActive = false;
    private float lastTruePeakDbtp = -60f;
    private float lastRmsDbfsShort = -60f;
    private float lastBassTypeIndex = 0f;
    private long lastAmberOledUpdateMs = 0L;
    // Amber OLED readout cache keys (displayed-value quantization, so
    // String.format/setText only run when the shown digits change).
    private int lastAmberHzKey = Integer.MIN_VALUE;
    private int lastAmberDbfsKey = Integer.MIN_VALUE;
    private int lastAmberTpKey = Integer.MIN_VALUE;
    private int lastAmberGrKey = Integer.MIN_VALUE;
    private int lastAmberBtiKey = Integer.MIN_VALUE;
    private int lastAmberBassKey = Integer.MIN_VALUE;
    private int lastAmberSplKey = Integer.MIN_VALUE;
    private long lastProgressRemSec = -1L;

    private long lastProgressDurMs = -1L;
    private long lastProgressDurSec = -1L;
    private long lastProgressPosSec = -1L;
    private int lastRepeatIconRes = 0;

    public PlayerUiStyleController(
            Activity activity,
            UiStylePreferences prefs,
            AudioLibraryRepository repository,
            AudioFxEngine fxEngine,
            ActionsCallback callback) {
        this.activity = activity;
        this.prefs = prefs;
        this.repository = repository;
        this.fxEngine = fxEngine;
        this.callback = callback;
        this.currentMode = prefs.getActiveStyle();
        this.showEqDeck = prefs.isShowEqInCustomStyles();
    }

    public void bindViews(TrackAdapter trackAdapter, PresetAdapter presetAdapter, NeonEqualizerView equalizerView) {
        this.trackAdapter = trackAdapter;
        this.presetAdapter = presetAdapter;
        this.equalizerView = equalizerView;

        rootScroll = activity.findViewById(R.id.root_scroll);
        skinWallpaperBg = activity.findViewById(R.id.skin_wallpaper_bg);
        skinWallpaperScrim = activity.findViewById(R.id.skin_wallpaper_scrim);
        headerRackPlate = activity.findViewById(R.id.header_rack_plate);
        meterRackPlate = activity.findViewById(R.id.meter_rack_plate);
        heroPlayerCard = activity.findViewById(R.id.hero_player_card);
        cardEqPresets = activity.findViewById(R.id.card_eq_presets);
        cardAudioFrequency = activity.findViewById(R.id.card_audio_frequency);
        cardUpNext = activity.findViewById(R.id.card_up_next);
        headerEmblem3d = activity.findViewById(R.id.header_emblem_3d);
        headerAppTitle = activity.findViewById(R.id.header_app_title);
        badgeBrandSubtitle = activity.findViewById(R.id.badge_brand_subtitle);
        btnUiStyle = activity.findViewById(R.id.btn_ui_style);
        iconUiStyle = activity.findViewById(R.id.icon_ui_style);
        textUiStyleLabel = activity.findViewById(R.id.text_ui_style_label);
        btnDriveMode = activity.findViewById(R.id.btn_drive_mode);
        btnPickFiles = activity.findViewById(R.id.btn_pick_files);
        btnRescan = activity.findViewById(R.id.btn_rescan);
        sectionEqPresetsTitle = activity.findViewById(R.id.section_eq_presets_title);
        sectionAudioFreqTitle = activity.findViewById(R.id.section_audio_freq_title);
        sectionUpNextTitle = activity.findViewById(R.id.section_up_next_title);
        iconEqPresets = activity.findViewById(R.id.icon_eq_presets);
        iconUpNext = activity.findViewById(R.id.icon_up_next);
        btnSortTracks = activity.findViewById(R.id.btn_sort_tracks);
        btnToggleSearch = activity.findViewById(R.id.btn_toggle_search);
        badgeEqMode = activity.findViewById(R.id.badge_eq_mode);
        btnMeterPower = activity.findViewById(R.id.btn_meter_power);
        iconMeterPower = activity.findViewById(R.id.icon_meter_power);
        textMeterPower = activity.findViewById(R.id.text_meter_power);
        btnMeterSwitch = activity.findViewById(R.id.btn_meter_switch);
        iconMeterSwitch = activity.findViewById(R.id.icon_meter_switch);
        textMeterSwitch = activity.findViewById(R.id.text_meter_switch);
        btnDiscoModeToggle = activity.findViewById(R.id.btn_disco_mode_toggle);
        iconDiscoModeToggle = activity.findViewById(R.id.icon_disco_mode_toggle);
        textDiscoModeToggle = activity.findViewById(R.id.text_disco_mode_toggle);
        heroBtnShuffle = activity.findViewById(R.id.btn_shuffle);
        heroBtnPrev = activity.findViewById(R.id.btn_prev);
        heroBtnPlayPause = activity.findViewById(R.id.btn_play_pause);
        heroBtnNext = activity.findViewById(R.id.btn_next);
        heroBtnRepeat = activity.findViewById(R.id.btn_repeat);
        heroBtnFavorite = activity.findViewById(R.id.btn_favorite);
        heroBtnMoreOptions = activity.findViewById(R.id.btn_more_options);
        boxSubBassDrive = activity.findViewById(R.id.box_sub_bass_drive);
        signalWarningLampsView = activity.findViewById(R.id.signal_warning_lamps_view);
        if (signalWarningLampsView != null
                && signalWarningLampsView.getParent() instanceof ViewGroup) {
            lampsHomeParent = (ViewGroup) signalWarningLampsView.getParent();
            lampsHomeIndex = lampsHomeParent.indexOfChild(signalWarningLampsView);
            lampsHomeParams = signalWarningLampsView.getLayoutParams();
        }

        if (btnUiStyle != null) {
            btnUiStyle.setOnClickListener(v -> callback.onUiStyleButtonClicked());
        }

        bindNeonWaveV2Views();
        bindAmberEmberViews();
        bindMagentaBigKnobViews();
        bindMagmaTubeRackViews();
        bindRetroVinylViews();
        bindLiquidGlassViews();
    }

    private void bindNeonWaveV2Views() {
        neonWaveV2Stage = activity.findViewById(R.id.neon_wave_v2_stage);
        nwv2Emblem3d = activity.findViewById(R.id.nwv2_emblem_3d);
        nwv2HeaderTitle = activity.findViewById(R.id.nwv2_header_title);
        nwv2BtnProAnalysis = activity.findViewById(R.id.nwv2_btn_pro_analysis);
        nwv2BtnNeuroBassLab = activity.findViewById(R.id.nwv2_btn_neurobass_lab);
        nwv2BtnDrive = activity.findViewById(R.id.nwv2_btn_drive);
        nwv2BtnPickFiles = activity.findViewById(R.id.nwv2_btn_pick_files);
        nwv2BtnRescan = activity.findViewById(R.id.nwv2_btn_rescan);
        nwv2BtnAudioLab = activity.findViewById(R.id.nwv2_btn_audio_lab);
        nwv2BtnDisplayStems = activity.findViewById(R.id.nwv2_btn_display_stems);
        nwv2BtnCyber = activity.findViewById(R.id.nwv2_btn_cyber);
        nwv2BtnDiscoMode = activity.findViewById(R.id.nwv2_btn_disco_mode);
        nwv2TextDisco = activity.findViewById(R.id.nwv2_text_disco);

        nwv2AlbumArt = activity.findViewById(R.id.nwv2_album_art);
        nwv2Title = activity.findViewById(R.id.nwv2_track_title);
        if (nwv2Title != null) nwv2Title.setSelected(true);
        nwv2Artist = activity.findViewById(R.id.nwv2_track_artist);
        nwv2FormatBadge = activity.findViewById(R.id.nwv2_format_badge);
        nwv2LyricsChip = activity.findViewById(R.id.nwv2_lyrics_chip);
        nwv2WaveModeBadge = activity.findViewById(R.id.nwv2_wave_mode_badge);
        nwv2BtnAbLoop = activity.findViewById(R.id.nwv2_btn_ab_loop);
        nwv2BtnFavorite = activity.findViewById(R.id.nwv2_btn_favorite);
        nwv2BtnMore = activity.findViewById(R.id.nwv2_btn_more);
        nwv2Waveform = activity.findViewById(R.id.nwv2_waveform_view);
        nwv2SeekBar = activity.findViewById(R.id.nwv2_seek_bar);
        nwv2CurrentTime = activity.findViewById(R.id.nwv2_current_time);
        nwv2TotalTime = activity.findViewById(R.id.nwv2_total_time);

        nwv2BtnShuffle = activity.findViewById(R.id.nwv2_btn_shuffle);
        nwv2BtnPrev = activity.findViewById(R.id.nwv2_btn_prev);
        nwv2BtnPlayPause = activity.findViewById(R.id.nwv2_btn_play_pause);
        nwv2BtnNext = activity.findViewById(R.id.nwv2_btn_next);
        nwv2BtnRepeat = activity.findViewById(R.id.nwv2_btn_repeat);

        nwv2VuSessionInfo = activity.findViewById(R.id.nwv2_vu_session_info);
        nwv2VuL = activity.findViewById(R.id.nwv2_vu_l);
        nwv2VuR = activity.findViewById(R.id.nwv2_vu_r);
        nwv2VuMaster = activity.findViewById(R.id.nwv2_vu_master);
        nwv2VuBass = activity.findViewById(R.id.nwv2_vu_bass);

        nwv2KnobGainL = activity.findViewById(R.id.nwv2_knob_gain_l);
        nwv2KnobBass = activity.findViewById(R.id.nwv2_knob_bass);
        nwv2KnobClarity = activity.findViewById(R.id.nwv2_knob_clarity);
        nwv2KnobPan = activity.findViewById(R.id.nwv2_knob_pan);
        nwv2KnobWidth = activity.findViewById(R.id.nwv2_knob_width);
        nwv2KnobLoud = activity.findViewById(R.id.nwv2_knob_loud);
        nwv2KnobMasterVol = activity.findViewById(R.id.nwv2_knob_master_vol);
        nwv2KnobMasterLimiter = activity.findViewById(R.id.nwv2_knob_master_limiter);
        nwv2KnobMasterComp = activity.findViewById(R.id.nwv2_knob_master_comp);
        nwv2KnobBassSub = activity.findViewById(R.id.nwv2_knob_bass_sub);
        nwv2KnobBassPunch = activity.findViewById(R.id.nwv2_knob_bass_punch);
        nwv2KnobBassDrive = activity.findViewById(R.id.nwv2_knob_bass_drive);

        nwv2SpectrumBars = activity.findViewById(R.id.nwv2_spectrum_bars);
        nwv2BassWarnSpectrum = activity.findViewById(R.id.nwv2_bass_warn_spectrum);

        nwv2BadgeDspLive = activity.findViewById(R.id.nwv2_badge_dsp_live);
        nwv2DspWave = activity.findViewById(R.id.nwv2_dsp_wave);
        nwv2BtnSnapAb = activity.findViewById(R.id.nwv2_btn_snap_ab);
        nwv2BtnQuickMode = activity.findViewById(R.id.nwv2_btn_quick_mode);
        nwv2BtnBpmStudio = activity.findViewById(R.id.nwv2_btn_bpm_studio);
        nwv2BtnStage3d = activity.findViewById(R.id.nwv2_btn_stage_3d);

        nwv2SmartAudioCard = activity.findViewById(R.id.nwv2_smart_audio_card);
        nwv2SmartActivePill = activity.findViewById(R.id.nwv2_smart_active_pill);
        nwv2SmartActiveDot = activity.findViewById(R.id.nwv2_smart_active_dot);
        nwv2SmartActiveText = activity.findViewById(R.id.nwv2_smart_active_text);
        nwv2FiveBandEq = activity.findViewById(R.id.nwv2_five_band_eq);
        nwv2BassWarnSmart = activity.findViewById(R.id.nwv2_bass_warn_smart);
        nwv2BtnCompRatio = activity.findViewById(R.id.nwv2_btn_comp_ratio);
        nwv2TextCompRatio = activity.findViewById(R.id.nwv2_text_comp_ratio);

        nwv2BtnJumpUpNext = activity.findViewById(R.id.nwv2_btn_jump_up_next);
        nwv2BtnPresetCycle = activity.findViewById(R.id.nwv2_btn_preset_cycle);
        nwv2BassLedStrip = activity.findViewById(R.id.nwv2_bass_led_strip);
        nwv2EqualizerView = activity.findViewById(R.id.nwv2_equalizer_view);
        nwv2BassWarnEq = activity.findViewById(R.id.nwv2_bass_warn_eq);
        nwv2LayersWave = activity.findViewById(R.id.nwv2_layers_wave);
        nwv2SpeakerMetricsView = activity.findViewById(R.id.nwv2_speaker_metrics_view);
        if (nwv2SpeakerMetricsView != null) {
            nwv2SpeakerMetricsView.setThemeSkin(UiStyleMode.NEON_WAVE_V2);
        }

        if (nwv2BtnProAnalysis != null) nwv2BtnProAnalysis.setOnClickListener(v -> callback.onProAnalysisClicked());
        if (nwv2BtnNeuroBassLab != null) nwv2BtnNeuroBassLab.setOnClickListener(v -> callback.onNeuroBassLabClicked());
        if (nwv2BtnDrive != null) nwv2BtnDrive.setOnClickListener(v -> callback.onDriveClicked());
        if (nwv2BtnPickFiles != null) nwv2BtnPickFiles.setOnClickListener(v -> callback.onPickFilesClicked());
        if (nwv2BtnRescan != null) nwv2BtnRescan.setOnClickListener(v -> callback.onRescanClicked());
        if (nwv2BtnAudioLab != null) nwv2BtnAudioLab.setOnClickListener(v -> callback.onAudioLabClicked());
        if (nwv2BtnDisplayStems != null) nwv2BtnDisplayStems.setOnClickListener(v -> callback.onDisplayStemsClicked());
        if (nwv2BtnCyber != null) nwv2BtnCyber.setOnClickListener(v -> callback.onUiStyleButtonClicked());
        if (nwv2BtnDiscoMode != null) nwv2BtnDiscoMode.setOnClickListener(v -> callback.onDiscoModeQuickClicked());
        if (nwv2LyricsChip != null) nwv2LyricsChip.setOnClickListener(v -> callback.onLyricsClicked());
        if (nwv2BtnAbLoop != null) nwv2BtnAbLoop.setOnClickListener(v -> callback.onAbLoopClicked());
        if (nwv2AlbumArt != null) nwv2AlbumArt.setOnClickListener(v -> callback.onStage3DClicked());

        if (nwv2Waveform != null) {
            nwv2Waveform.setThemeSkin(UiStyleMode.NEON_WAVE_V2);
            nwv2Waveform.setPaletteColors(0xFF35E0FF, 0xFFFF4FD8, 0xFF9B6BFF);
            nwv2Waveform.setVisualMode(NeonWaveformView.VisualMode.SPECTRUM_WAVE);
            nwv2Waveform.setOnClickListener(v -> {
                NeonWaveformView.VisualMode mode = nwv2Waveform.cycleVisualMode();
                if (nwv2WaveModeBadge != null) {
                    nwv2WaveModeBadge.setText(mode.name().replace('_', ' '));
                }
            });
        }

        wireCommonButtons(
                nwv2BtnPlayPause, nwv2BtnNext, nwv2BtnPrev,
                nwv2BtnShuffle, nwv2BtnRepeat, nwv2BtnFavorite, nwv2BtnMore);
        wireSeekBar(nwv2SeekBar, nwv2CurrentTime);

        if (nwv2VuL != null) {
            nwv2VuL.setAccentColor(0xFF35E0FF);
            nwv2VuL.setShowPeakBadge(true);
        }
        if (nwv2VuR != null) {
            nwv2VuR.setAccentColor(0xFFFF4FD8);
            nwv2VuR.setShowPeakBadge(true);
        }
        if (nwv2VuMaster != null) {
            nwv2VuMaster.setAccentColor(0xFFFACC15);
            nwv2VuMaster.setShowPeakBadge(true);
        }
        if (nwv2VuBass != null) {
            nwv2VuBass.setAccentColor(0xFFFF7A2F);
            nwv2VuBass.setShowPeakBadge(true);
        }
        if (nwv2BassWarnSpectrum != null) {
            nwv2BassWarnSpectrum.setBarMode(NeonWaveV2BassWarnBarView.MODE_DEVICE_PILL, false, true);
        }
        if (nwv2BassWarnSmart != null) {
            nwv2BassWarnSmart.setBarMode(NeonWaveV2BassWarnBarView.MODE_DEVICE_PILL, true, false);
        }
        if (nwv2BassLedStrip != null) {
            nwv2BassLedStrip.setBarMode(NeonWaveV2BassWarnBarView.MODE_LED_STRIP, false, true);
        }
        if (nwv2BassWarnEq != null) {
            nwv2BassWarnEq.setBarMode(NeonWaveV2BassWarnBarView.MODE_DEVICE_PILL, false, false);
        }

        // Card 1: VU METER L knobs
        if (nwv2KnobGainL != null) {
            nwv2KnobGainL.setNeonWaveStyle(true, 0xFF35E0FF);
            nwv2KnobGainL.setDynamicGlowByValue(true);
            nwv2KnobGainL.setKnobLabel("GAIN");
            nwv2KnobGainL.setOnKnobChangedListener((percent, fromUser) -> {
                if (fromUser && fxEngine != null) {
                    float db = gainPercentToDb(percent);
                    fxEngine.setGainLDb(db);
                    fxEngine.setGainRDb(db);
                    nwv2KnobGainL.setValueTextOverride(formatGainDb(db));
                    callback.onGainKnobsChanged(fxEngine.getGainLDb(), fxEngine.getGainRDb());
                }
            });
        }
        if (nwv2KnobBass != null) {
            nwv2KnobBass.setNeonWaveStyle(true, 0xFFFF4FD8);
            nwv2KnobBass.setDynamicGlowByValue(true);
            nwv2KnobBass.setKnobLabel("BASS");
            nwv2KnobBass.setOnKnobChangedListener((percent, fromUser) -> {
                if (fromUser && fxEngine != null) {
                    fxEngine.setBassBoostPercent(percent * 2);
                    nwv2KnobBass.setValueTextOverride(fxEngine.getBassBoostPercent() + "%");
                    if (!fxEngine.isEqEnabled()) fxEngine.setEqEnabled(true);
                    if (nwv2KnobBassSub != null) nwv2KnobBassSub.setPercent(percent);
                    callback.onFxStateChangedFromCustomStage();
                }
            });
        }
        if (nwv2KnobClarity != null) {
            nwv2KnobClarity.setNeonWaveStyle(true, 0xFF9B6BFF);
            nwv2KnobClarity.setDynamicGlowByValue(true);
            nwv2KnobClarity.setKnobLabel("CLARITY");
            nwv2KnobClarity.setOnKnobChangedListener((percent, fromUser) -> {
                if (fromUser && fxEngine != null) {
                    fxEngine.setTrebleClarityDb((percent / 100f) * 12f);
                    callback.onFxStateChangedFromCustomStage();
                }
            });
        }

        // Card 2: VU METER R knobs
        if (nwv2KnobPan != null) {
            nwv2KnobPan.setNeonWaveStyle(true, 0xFF35E0FF);
            nwv2KnobPan.setDynamicGlowByValue(true);
            nwv2KnobPan.setKnobLabel("PAN");
            nwv2KnobPan.setOnKnobChangedListener((percent, fromUser) -> {
                if (fromUser && fxEngine != null) {
                    int bal = Math.round((percent - 50) * 2f);
                    fxEngine.setBalancePercent(bal);
                    callback.onFxStateChangedFromCustomStage();
                }
            });
        }
        if (nwv2KnobWidth != null) {
            nwv2KnobWidth.setNeonWaveStyle(true, 0xFFFF4FD8);
            nwv2KnobWidth.setDynamicGlowByValue(true);
            nwv2KnobWidth.setKnobLabel("WIDTH");
            nwv2KnobWidth.setOnKnobChangedListener((percent, fromUser) -> {
                if (fromUser && fxEngine != null) {
                    fxEngine.setStereoWidthPercent(percent * 2);
                    callback.onFxStateChangedFromCustomStage();
                }
            });
        }
        if (nwv2KnobLoud != null) {
            nwv2KnobLoud.setNeonWaveStyle(true, 0xFF4CFF8A);
            nwv2KnobLoud.setDynamicGlowByValue(true);
            nwv2KnobLoud.setKnobLabel("LOUD");
            nwv2KnobLoud.setOnKnobChangedListener((percent, fromUser) -> {
                if (fromUser && fxEngine != null) {
                    fxEngine.setLoudnessPercent(percent);
                    callback.onFxStateChangedFromCustomStage();
                }
            });
        }

        // Card 3: VU MASTER knobs (VOLUME, LIMITER, COMP)
        if (nwv2KnobMasterVol != null) {
            nwv2KnobMasterVol.setNeonWaveStyle(true, 0xFFFACC15);
            nwv2KnobMasterVol.setDynamicGlowByValue(true);
            nwv2KnobMasterVol.setKnobLabel("VOLUME");
            nwv2KnobMasterVol.setOnKnobChangedListener((percent, fromUser) -> {
                if (fromUser) {
                    lastSyncedSysVolPct = percent;
                    applySystemVolumePercent(percent);
                    scheduleVolumeResync(nwv2KnobMasterVol,
                            nwv2KnobMasterVol::isDragging, nwv2KnobMasterVol::setPercent);
                }
            });
        }
        if (nwv2KnobMasterLimiter != null) {
            nwv2KnobMasterLimiter.setNeonWaveStyle(true, 0xFFFACC15);
            nwv2KnobMasterLimiter.setDynamicGlowByValue(true);
            nwv2KnobMasterLimiter.setKnobLabel("LIMITER");
            nwv2KnobMasterLimiter.setOnKnobChangedListener((percent, fromUser) -> {
                if (fromUser && fxEngine != null) {
                    fxEngine.setLimiterCeilingDb(-(percent / 100f) * 12f);
                    callback.onFxStateChangedFromCustomStage();
                }
            });
        }
        if (nwv2KnobMasterComp != null) {
            nwv2KnobMasterComp.setNeonWaveStyle(true, 0xFFFACC15);
            nwv2KnobMasterComp.setDynamicGlowByValue(true);
            nwv2KnobMasterComp.setKnobLabel("COMP");
            nwv2KnobMasterComp.setOnKnobChangedListener((percent, fromUser) -> {
                if (fromUser && fxEngine != null) {
                    float ratio = 1.0f + (percent / 100f) * 7.0f;
                    fxEngine.setCompressorParams(ratio, fxEngine.getCompressorThresholdDb());
                    callback.onFxStateChangedFromCustomStage();
                }
            });
        }

        // Card 4: VU BASS knobs (SUB, PUNCH, DRIVE)
        if (nwv2KnobBassSub != null) {
            nwv2KnobBassSub.setNeonWaveStyle(true, 0xFFFF7A2F);
            nwv2KnobBassSub.setDynamicGlowByValue(true);
            nwv2KnobBassSub.setKnobLabel("SUB");
            nwv2KnobBassSub.setOnKnobChangedListener((percent, fromUser) -> {
                if (fromUser && fxEngine != null) {
                    fxEngine.setBassBoostPercent(percent * 2);
                    if (!fxEngine.isEqEnabled()) fxEngine.setEqEnabled(true);
                    if (nwv2KnobBass != null) nwv2KnobBass.setPercent(percent);
                    callback.onFxStateChangedFromCustomStage();
                }
            });
        }
        if (nwv2KnobBassPunch != null) {
            nwv2KnobBassPunch.setNeonWaveStyle(true, 0xFFFF7A2F);
            nwv2KnobBassPunch.setDynamicGlowByValue(true);
            nwv2KnobBassPunch.setKnobLabel("PUNCH");
            nwv2KnobBassPunch.setOnKnobChangedListener((percent, fromUser) -> {
                if (fromUser && fxEngine != null) {
                    fxEngine.setPurificationBassBoostDb((percent / 100f) * 12f);
                    callback.onFxStateChangedFromCustomStage();
                }
            });
        }
        if (nwv2KnobBassDrive != null) {
            nwv2KnobBassDrive.setNeonWaveStyle(true, 0xFFFF7A2F);
            nwv2KnobBassDrive.setDynamicGlowByValue(true);
            nwv2KnobBassDrive.setKnobLabel("DRIVE");
            nwv2KnobBassDrive.setOnKnobChangedListener((percent, fromUser) -> {
                if (fromUser && fxEngine != null) {
                    fxEngine.setTubeDrivePercent(percent);
                    fxEngine.setTubeEnabled(percent > 0);
                    callback.onFxStateChangedFromCustomStage();
                }
            });
        }
        if (nwv2BtnQuickMode != null) {
            nwv2BtnQuickMode.setOnClickListener(v -> {
                if (fxEngine != null) {
                    int cur = fxEngine.getActiveQuickMode();
                    int next;
                    if (cur == AudioFxEngine.QUICK_NONE) next = AudioFxEngine.QUICK_CLEAN_4K;
                    else if (cur == AudioFxEngine.QUICK_CLEAN_4K) next = AudioFxEngine.QUICK_BASS_PRO;
                    else if (cur == AudioFxEngine.QUICK_BASS_PRO) next = AudioFxEngine.QUICK_CLUB;
                    else next = AudioFxEngine.QUICK_NONE;
                    fxEngine.applyQuickMode(next);
                    callback.onFxStateChangedFromCustomStage();
                }
            });
        }
        if (nwv2SmartActivePill != null) {
            nwv2SmartActivePill.setOnClickListener(v -> {
                if (fxEngine != null) {
                    fxEngine.setEqEnabled(!fxEngine.isEqEnabled());
                    callback.onFxStateChangedFromCustomStage();
                }
            });
        }

        if (nwv2DspWave != null) nwv2DspWave.setWaveMode(NeonWaveV2WaveView.MODE_DSP_TRACE);
        if (nwv2LayersWave != null) nwv2LayersWave.setWaveMode(NeonWaveV2WaveView.MODE_LAYERS_DUAL);

        if (nwv2BadgeDspLive != null) {
            nwv2BadgeDspLive.setOnClickListener(v -> {
                if (fxEngine != null) {
                    fxEngine.setMasterBypass(!fxEngine.isMasterBypass());
                    callback.onFxStateChangedFromCustomStage();
                }
            });
        }
        if (nwv2BtnSnapAb != null) {
            nwv2BtnSnapAb.setOnClickListener(v -> {
                if (fxEngine != null) {
                    int nextSlot = fxEngine.getActiveSnapshotSlot() == 0 ? 1 : 0;
                    fxEngine.switchToSnapshot(nextSlot);
                    callback.onFxStateChangedFromCustomStage();
                }
            });
            nwv2BtnSnapAb.setOnLongClickListener(v -> {
                if (fxEngine != null) {
                    fxEngine.saveSnapshot(fxEngine.getActiveSnapshotSlot());
                    android.widget.Toast.makeText(
                            activity,
                            activity.getString(R.string.toast_snapshot_saved,
                                    fxEngine.getActiveSnapshotSlot() == 0 ? "A" : "B"),
                            android.widget.Toast.LENGTH_SHORT).show();
                }
                return true;
            });
        }
        if (nwv2BtnBpmStudio != null) nwv2BtnBpmStudio.setOnClickListener(v -> callback.onMoreOptionsClicked());
        if (nwv2BtnStage3d != null) nwv2BtnStage3d.setOnClickListener(v -> callback.onStage3DClicked());

        if (nwv2FiveBandEq != null) {
            nwv2FiveBandEq.setOnFiveBandChangedListener((groupIndex, gainDb) -> {
                if (fxEngine != null) {
                    fxEngine.setFiveBandFaderDb(groupIndex, gainDb);
                    if (!fxEngine.isEqEnabled()) fxEngine.setEqEnabled(true);
                    callback.onFxStateChangedFromCustomStage();
                }
            });
        }
        if (nwv2BtnCompRatio != null) {
            nwv2BtnCompRatio.setOnClickListener(v -> {
                if (fxEngine != null) {
                    float cur = fxEngine.getCompressorRatio();
                    float[] ratios = {1.5f, 2.4f, 3.5f, 5.0f, 7.0f};
                    float next = ratios[0];
                    for (int i = 0; i < ratios.length; i++) {
                        if (cur < ratios[i] - 0.2f) {
                            next = ratios[i];
                            break;
                        }
                        if (i == ratios.length - 1) next = ratios[0];
                    }
                    fxEngine.setCompressorParams(next, fxEngine.getCompressorThresholdDb());
                    callback.onFxStateChangedFromCustomStage();
                }
            });
        }
        if (nwv2BtnJumpUpNext != null) {
            nwv2BtnJumpUpNext.setOnClickListener(v -> callback.onJumpToUpNextClicked());
        }
        if (nwv2BtnPresetCycle != null) {
            nwv2BtnPresetCycle.setOnClickListener(v -> callback.onPresetCycleClicked());
        }
        if (nwv2EqualizerView != null) {
            nwv2EqualizerView.setThemeSkin(UiStyleMode.NEON_WAVE_V2);
            nwv2EqualizerView.setPaletteColors(0xFF35E0FF, 0xFF9B6BFF, 0xFFFF4FD8);
            nwv2EqualizerView.setOnBandChangedListener((bandIndex, gainDb) -> {
                if (fxEngine != null) {
                    fxEngine.setUiBandGainDb(bandIndex, gainDb);
                    if (!fxEngine.isEqEnabled()) fxEngine.setEqEnabled(true);
                    callback.onFxStateChangedFromCustomStage();
                }
            });
        }

        syncNeonWaveV2FromEngine();
    }

    private void bindAmberEmberViews() {
        float d = activity.getResources().getDisplayMetrics().density;
        amberStage = activity.findViewById(R.id.amber_ember_stage);
        amberKnobGain = activity.findViewById(R.id.amber_knob_gain);
        amberKnobComp = activity.findViewById(R.id.amber_knob_comp);
        amberKnobHpf = activity.findViewById(R.id.amber_knob_hpf);
        amberKnobWidth = activity.findViewById(R.id.amber_knob_width);
        amberStatusHz = activity.findViewById(R.id.amber_status_hz);
        amberStatusDbfs = activity.findViewById(R.id.amber_status_dbfs);
        amberBtnDspToggle = activity.findViewById(R.id.amber_btn_dsp_toggle);
        amberRingDial = activity.findViewById(R.id.amber_ring_dial);
        amberTitle = activity.findViewById(R.id.amber_track_title);
        if (amberTitle != null) amberTitle.setSelected(true);
        amberArtist = activity.findViewById(R.id.amber_track_artist);
        amberMetricTp = activity.findViewById(R.id.amber_metric_tp);
        amberMetricGr = activity.findViewById(R.id.amber_metric_gr);
        amberMetricBti = activity.findViewById(R.id.amber_metric_bti);
        amberSeekBar = activity.findViewById(R.id.amber_seek_bar);
        amberElapsedTime = activity.findViewById(R.id.amber_elapsed_time);
        amberRemainingTime = activity.findViewById(R.id.amber_remaining_time);
        amberCurveGraph = activity.findViewById(R.id.amber_curve_graph);
        amberReadoutBass = activity.findViewById(R.id.amber_readout_bass);
        amberReadoutSpl = activity.findViewById(R.id.amber_readout_spl);
        amberFaderSub = activity.findViewById(R.id.amber_fader_sub);
        amberFaderAir = activity.findViewById(R.id.amber_fader_air);
        amberFaderOut = activity.findViewById(R.id.amber_fader_out);
        amberBtnFavorite = activity.findViewById(R.id.amber_btn_favorite);
        amberBtnShuffle = activity.findViewById(R.id.amber_btn_shuffle);
        amberBtnPrev = activity.findViewById(R.id.amber_btn_prev);
        amberBtnPlayPause = activity.findViewById(R.id.amber_btn_play_pause);
        amberBtnNext = activity.findViewById(R.id.amber_btn_next);
        amberBtnRepeat = activity.findViewById(R.id.amber_btn_repeat);
        amberBtnMore = activity.findViewById(R.id.amber_btn_more);

        if (amberStage != null) {
            amberStage.setBackground(HardwareFaceplateDrawables.createAmberChassisPlate(d));
        }
        if (amberRingDial != null) {
            amberRingDial.setOnClickListener(v -> callback.onPlayPauseClicked());
        }
        if (amberBtnDspToggle != null) {
            amberBtnDspToggle.setOnClickListener(v -> {
                if (fxEngine != null) {
                    fxEngine.setMasterBypass(!fxEngine.isMasterBypass());
                    syncAmberEmberFromEngine();
                    callback.onFxStateChangedFromCustomStage();
                }
            });
        }

        if (amberKnobGain != null) {
            amberKnobGain.setNeonWaveStyle(true, 0xFFFF6A1A);
            amberKnobGain.setKnobLabel("GAIN");
            amberKnobGain.setOnKnobChangedListener((percent, fromUser) -> {
                if (fromUser && fxEngine != null) {
                    float db = gainPercentToDb(percent);
                    fxEngine.setGainLDb(db);
                    fxEngine.setGainRDb(db);
                    amberKnobGain.setValueTextOverride(formatGainDb(db));
                    callback.onGainKnobsChanged(fxEngine.getGainLDb(), fxEngine.getGainRDb());
                }
            });
        }
        if (amberKnobComp != null) {
            amberKnobComp.setNeonWaveStyle(true, 0xFFFFB02E);
            amberKnobComp.setKnobLabel("COMP");
            amberKnobComp.setOnKnobChangedListener((percent, fromUser) -> {
                if (fromUser && fxEngine != null) {
                    float ratio = 1.0f + (percent / 100f) * 7.0f;
                    fxEngine.setCompressorParams(ratio, fxEngine.getCompressorThresholdDb());
                    amberKnobComp.setValueTextOverride(String.format(Locale.US, "%.1f:1", ratio));
                    callback.onFxStateChangedFromCustomStage();
                }
            });
        }
        if (amberKnobHpf != null) {
            amberKnobHpf.setNeonWaveStyle(true, 0xFFFF6A1A);
            amberKnobHpf.setKnobLabel("HPF");
            amberKnobHpf.setOnKnobChangedListener((percent, fromUser) -> {
                if (fromUser && fxEngine != null) {
                    int hz = Math.round(20f + (percent / 100f) * 230f);
                    fxEngine.setHpfHz(hz);
                    amberKnobHpf.setValueTextOverride(hz + "Hz");
                    callback.onFxStateChangedFromCustomStage();
                }
            });
        }
        if (amberKnobWidth != null) {
            amberKnobWidth.setNeonWaveStyle(true, 0xFFFFB02E);
            amberKnobWidth.setKnobLabel("WIDTH");
            amberKnobWidth.setOnKnobChangedListener((percent, fromUser) -> {
                if (fromUser && fxEngine != null) {
                    int wPct = percent * 2;
                    fxEngine.setStereoWidthPercent(wPct);
                    amberKnobWidth.setValueTextOverride(wPct + "%");
                    callback.onFxStateChangedFromCustomStage();
                }
            });
        }

        if (amberFaderSub != null) {
            amberFaderSub.setStyleMode(VerticalHardwareFaderView.STYLE_AMBER_GLOW, 0xFFFF6A1A);
            amberFaderSub.setLabel("SUB");
            amberFaderSub.setOnFaderChangedListener((percent, fromUser) -> {
                if (fromUser && fxEngine != null) {
                    fxEngine.setSubHarmonicPercent(percent);
                    callback.onFxStateChangedFromCustomStage();
                }
            });
        }
        if (amberFaderAir != null) {
            amberFaderAir.setStyleMode(VerticalHardwareFaderView.STYLE_AMBER_GLOW, 0xFFFFB02E);
            amberFaderAir.setLabel("AIR");
            amberFaderAir.setOnFaderChangedListener((percent, fromUser) -> {
                if (fromUser && fxEngine != null) {
                    fxEngine.setAmbientClarityPercent(percent);
                    callback.onFxStateChangedFromCustomStage();
                }
            });
        }
        if (amberFaderOut != null) {
            amberFaderOut.setStyleMode(VerticalHardwareFaderView.STYLE_AMBER_GLOW, 0xFFFF8833);
            amberFaderOut.setLabel("OUT");
            amberFaderOut.setOnFaderChangedListener((percent, fromUser) -> {
                if (fromUser) {
                    lastSyncedSysVolPct = percent;
                    applySystemVolumePercent(percent);
                    scheduleVolumeResync(amberFaderOut,
                            amberFaderOut::isDragging, amberFaderOut::setPercent);
                }
            });
        }

        wireCommonButtons(
                amberBtnPlayPause, amberBtnNext, amberBtnPrev,
                amberBtnShuffle, amberBtnRepeat, amberBtnFavorite, amberBtnMore);
        wireSeekBar(amberSeekBar, amberElapsedTime);
        syncAmberEmberFromEngine();
    }

    private void bindMagentaBigKnobViews() {
        float d = activity.getResources().getDisplayMetrics().density;
        magentaStage = activity.findViewById(R.id.magenta_deck_stage);
        magentaTitle = activity.findViewById(R.id.magenta_track_title);
        if (magentaTitle != null) magentaTitle.setSelected(true);
        magentaArtist = activity.findViewById(R.id.magenta_track_artist);
        magentaBtnFavorite = activity.findViewById(R.id.magenta_btn_favorite);
        magentaBtnMore = activity.findViewById(R.id.magenta_btn_more);
        magentaBigKnob = activity.findViewById(R.id.magenta_big_knob);
        magentaKnobGain = activity.findViewById(R.id.magenta_knob_gain);
        magentaKnobBass = activity.findViewById(R.id.magenta_knob_bass);
        magentaKnobAir = activity.findViewById(R.id.magenta_knob_air);
        magentaKnobPan = activity.findViewById(R.id.magenta_knob_pan);
        magentaKnobWidth = activity.findViewById(R.id.magenta_knob_width);
        magentaKnobTube = activity.findViewById(R.id.magenta_knob_tube);
        magentaFaderLimit = activity.findViewById(R.id.magenta_fader_limit);
        magentaFaderComp = activity.findViewById(R.id.magenta_fader_comp);
        magentaFaderHpf = activity.findViewById(R.id.magenta_fader_hpf);
        magentaPadSub = activity.findViewById(R.id.magenta_pad_sub);
        magentaPadAir = activity.findViewById(R.id.magenta_pad_air);
        magentaPadMono = activity.findViewById(R.id.magenta_pad_mono);
        magentaPadMute = activity.findViewById(R.id.magenta_pad_mute);
        magentaVuGauge = activity.findViewById(R.id.magenta_vu_gauge);
        magentaRockerEq = activity.findViewById(R.id.magenta_rocker_eq);
        magentaToggleEqLeft = activity.findViewById(R.id.magenta_toggle_eq_left);
        magentaToggleEqRight = activity.findViewById(R.id.magenta_toggle_eq_right);
        magentaRockerTube = activity.findViewById(R.id.magenta_rocker_tube);
        magentaToggleTubeLeft = activity.findViewById(R.id.magenta_toggle_tube_left);
        magentaToggleTubeRight = activity.findViewById(R.id.magenta_toggle_tube_right);
        magentaSeekBar = activity.findViewById(R.id.magenta_seek_bar);
        magentaCurrentTime = activity.findViewById(R.id.magenta_current_time);
        magentaTotalTime = activity.findViewById(R.id.magenta_total_time);
        magentaBtnShuffle = activity.findViewById(R.id.magenta_btn_shuffle);
        magentaBtnPrev = activity.findViewById(R.id.magenta_btn_prev);
        magentaBtnPlayPause = activity.findViewById(R.id.magenta_btn_play_pause);
        magentaBtnNext = activity.findViewById(R.id.magenta_btn_next);
        magentaBtnRepeat = activity.findViewById(R.id.magenta_btn_repeat);

        if (magentaStage != null) {
            magentaStage.setBackground(HardwareFaceplateDrawables.createWovenGraphitePlate(d));
        }
        if (magentaVuGauge != null) {
            magentaVuGauge.setStyleMode(HardwareVuGaugeView.STYLE_MAGENTA);
        }
        if (magentaBigKnob != null) {
            magentaBigKnob.setOnVolumeChangedListener(
                    new MagentaBigKnobView.OnVolumeChangedListener() {
                        @Override
                        public void onVolumeChanged(int percent, boolean fromUser) {
                            if (!fromUser) return;
                            boolean wasMuted = magentaMuted;
                            if (magentaMuted && percent > 0) magentaMuted = false;
                            // No lastSyncedSysVolPct write and no resync
                            // scheduling during the drag: telemetry must not
                            // fight the user's hand (see the 600 ms guard in
                            // updateGlobalSignalTelemetry).
                            applySystemVolumePercent(percent);
                            // Pads/rockers only depend on mute/zero state,
                            // so refresh them only on a zero crossing.
                            boolean zeroCrossed = (magentaKnobPrevPercent == 0) != (percent == 0)
                                    || magentaKnobPrevPercent < 0;
                            magentaKnobPrevPercent = percent;
                            if (zeroCrossed || wasMuted != magentaMuted) {
                                updateMagentaPadsAndRockers();
                            }
                        }

                        @Override
                        public void onDragEnded(int percent) {
                            magentaKnobDragEndedAtMs = SystemClock.uptimeMillis();
                            magentaKnobPrevPercent = percent;
                            // Exactly one release re-sync to the real
                            // quantized system step; a new drag-end replaces
                            // any still-pending one.
                            if (magentaKnobReleaseSync != null) {
                                magentaBigKnob.removeCallbacks(magentaKnobReleaseSync);
                            }
                            magentaKnobReleaseSync = () -> {
                                magentaKnobReleaseSync = null;
                                if (magentaBigKnob.isDragging()) return;
                                int realPct = readSystemVolumePercent();
                                lastSyncedSysVolPct = realPct;
                                boolean zeroCrossed =
                                        (magentaKnobPrevPercent == 0) != (realPct == 0);
                                magentaKnobPrevPercent = realPct;
                                magentaBigKnob.setPercent(realPct);
                                if (zeroCrossed) updateMagentaPadsAndRockers();
                            };
                            magentaBigKnob.postDelayed(magentaKnobReleaseSync, 350L);
                        }
                    });
        }

        if (magentaKnobGain != null) {
            magentaKnobGain.setNeonWaveStyle(true, 0xFFE62EE6);
            magentaKnobGain.setKnobLabel("GAIN");
            magentaKnobGain.setOnKnobChangedListener((percent, fromUser) -> {
                if (fromUser && fxEngine != null) {
                    float db = gainPercentToDb(percent);
                    fxEngine.setGainLDb(db);
                    fxEngine.setGainRDb(db);
                    magentaKnobGain.setValueTextOverride(formatGainDb(db));
                    callback.onGainKnobsChanged(fxEngine.getGainLDb(), fxEngine.getGainRDb());
                }
            });
        }
        if (magentaKnobBass != null) {
            magentaKnobBass.setNeonWaveStyle(true, 0xFFFF66F4);
            magentaKnobBass.setKnobLabel("BASS");
            magentaKnobBass.setOnKnobChangedListener((percent, fromUser) -> {
                if (fromUser && fxEngine != null) {
                    fxEngine.setBassBoostPercent(percent * 2);
                    if (!fxEngine.isEqEnabled()) fxEngine.setEqEnabled(true);
                    magentaKnobBass.setValueTextOverride(fxEngine.getBassBoostPercent() + "%");
                    callback.onFxStateChangedFromCustomStage();
                }
            });
        }
        if (magentaKnobAir != null) {
            magentaKnobAir.setNeonWaveStyle(true, 0xFFE62EE6);
            magentaKnobAir.setKnobLabel("AIR");
            magentaKnobAir.setOnKnobChangedListener((percent, fromUser) -> {
                if (fromUser && fxEngine != null) {
                    fxEngine.setTrebleClarityDb((percent / 100f) * 12f);
                    callback.onFxStateChangedFromCustomStage();
                }
            });
        }
        if (magentaKnobPan != null) {
            magentaKnobPan.setNeonWaveStyle(true, 0xFFFF66F4);
            magentaKnobPan.setKnobLabel("PAN");
            magentaKnobPan.setOnKnobChangedListener((percent, fromUser) -> {
                if (fromUser && fxEngine != null) {
                    fxEngine.setBalancePercent(Math.round((percent - 50) * 2f));
                    callback.onFxStateChangedFromCustomStage();
                }
            });
        }
        if (magentaKnobWidth != null) {
            magentaKnobWidth.setNeonWaveStyle(true, 0xFFE62EE6);
            magentaKnobWidth.setKnobLabel("WIDTH");
            magentaKnobWidth.setOnKnobChangedListener((percent, fromUser) -> {
                if (fromUser && fxEngine != null) {
                    fxEngine.setStereoWidthPercent(percent * 2);
                    callback.onFxStateChangedFromCustomStage();
                }
            });
        }
        if (magentaKnobTube != null) {
            magentaKnobTube.setNeonWaveStyle(true, 0xFFFF66F4);
            magentaKnobTube.setKnobLabel("TUBE");
            magentaKnobTube.setOnKnobChangedListener((percent, fromUser) -> {
                if (fromUser && fxEngine != null) {
                    fxEngine.setTubeDrivePercent(percent);
                    fxEngine.setTubeEnabled(percent > 0);
                    updateMagentaPadsAndRockers();
                    callback.onFxStateChangedFromCustomStage();
                }
            });
        }

        if (magentaFaderLimit != null) {
            magentaFaderLimit.setStyleMode(VerticalHardwareFaderView.STYLE_MAGENTA_RAIL, 0xFFE62EE6);
            magentaFaderLimit.setLabel("LIMIT");
            magentaFaderLimit.setOnFaderChangedListener((percent, fromUser) -> {
                if (fromUser && fxEngine != null) {
                    fxEngine.setLimiterCeilingDb(-(percent / 100f) * 12f);
                    callback.onFxStateChangedFromCustomStage();
                }
            });
        }
        if (magentaFaderComp != null) {
            magentaFaderComp.setStyleMode(VerticalHardwareFaderView.STYLE_MAGENTA_RAIL, 0xFFFF66F4);
            magentaFaderComp.setLabel("COMP");
            magentaFaderComp.setOnFaderChangedListener((percent, fromUser) -> {
                if (fromUser && fxEngine != null) {
                    float ratio = 1.0f + (percent / 100f) * 7.0f;
                    fxEngine.setCompressorParams(ratio, fxEngine.getCompressorThresholdDb());
                    callback.onFxStateChangedFromCustomStage();
                }
            });
        }
        if (magentaFaderHpf != null) {
            magentaFaderHpf.setStyleMode(VerticalHardwareFaderView.STYLE_MAGENTA_RAIL, 0xFFE62EE6);
            magentaFaderHpf.setLabel("HPF");
            magentaFaderHpf.setOnFaderChangedListener((percent, fromUser) -> {
                if (fromUser && fxEngine != null) {
                    int hz = Math.round(20f + (percent / 100f) * 230f);
                    fxEngine.setHpfHz(hz);
                    magentaFaderHpf.setValueOverride(hz + "Hz");
                    callback.onFxStateChangedFromCustomStage();
                }
            });
        }

        if (magentaPadSub != null) {
            magentaPadSub.setOnClickListener(v -> {
                if (fxEngine != null) {
                    fxEngine.setSubHarmonicPercent(fxEngine.getSubHarmonicPercent() > 10 ? 0 : 65);
                    updateMagentaPadsAndRockers();
                    callback.onFxStateChangedFromCustomStage();
                }
            });
        }
        if (magentaPadAir != null) {
            magentaPadAir.setOnClickListener(v -> {
                if (fxEngine != null) {
                    fxEngine.setAmbientClarityPercent(fxEngine.getAmbientClarityPercent() > 10 ? 0 : 65);
                    updateMagentaPadsAndRockers();
                    callback.onFxStateChangedFromCustomStage();
                }
            });
        }
        if (magentaPadMono != null) {
            magentaPadMono.setOnClickListener(v -> {
                if (fxEngine != null) {
                    fxEngine.setBassMonoMakerEnabled(!fxEngine.isBassMonoMakerEnabled());
                    updateMagentaPadsAndRockers();
                    callback.onFxStateChangedFromCustomStage();
                }
            });
        }
        if (magentaPadMute != null) {
            magentaPadMute.setOnClickListener(v -> {
                if (!magentaMuted) {
                    int cur = readSystemVolumePercent();
                    if (cur > 0) magentaPreMuteVolumePct = cur;
                    magentaMuted = true;
                    applySystemVolumePercent(0);
                    magentaKnobPrevPercent = 0;
                    if (magentaBigKnob != null) magentaBigKnob.setPercent(0);
                } else {
                    magentaMuted = false;
                    int restore = Math.max(15, magentaPreMuteVolumePct);
                    applySystemVolumePercent(restore);
                    magentaKnobPrevPercent = restore;
                    if (magentaBigKnob != null) magentaBigKnob.setPercent(restore);
                }
                updateMagentaPadsAndRockers();
            });
        }
        if (magentaRockerEq != null) {
            magentaRockerEq.setOnClickListener(v -> {
                if (fxEngine != null) {
                    fxEngine.setEqEnabled(!fxEngine.isEqEnabled());
                    updateMagentaPadsAndRockers();
                    callback.onFxStateChangedFromCustomStage();
                }
            });
        }
        if (magentaRockerTube != null) {
            magentaRockerTube.setOnClickListener(v -> {
                if (fxEngine != null) {
                    fxEngine.setTubeEnabled(!fxEngine.isTubeEnabled());
                    updateMagentaPadsAndRockers();
                    callback.onFxStateChangedFromCustomStage();
                }
            });
        }

        wireCommonButtons(
                magentaBtnPlayPause, magentaBtnNext, magentaBtnPrev,
                magentaBtnShuffle, magentaBtnRepeat, magentaBtnFavorite, magentaBtnMore);
        wireSeekBar(magentaSeekBar, magentaCurrentTime);
        syncMagentaDeckFromEngine();
    }

    private void bindMagmaTubeRackViews() {
        float d = activity.getResources().getDisplayMetrics().density;
        magmaStage = activity.findViewById(R.id.magma_rack_stage);
        magmaTitle = activity.findViewById(R.id.magma_track_title);
        if (magmaTitle != null) magmaTitle.setSelected(true);
        magmaArtist = activity.findViewById(R.id.magma_track_artist);
        magmaBtnFavorite = activity.findViewById(R.id.magma_btn_favorite);
        magmaBtnMore = activity.findViewById(R.id.magma_btn_more);
        magmaKnobSens = activity.findViewById(R.id.magma_knob_sens);
        magmaKnobRelief = activity.findViewById(R.id.magma_knob_relief);
        magmaKnobBeauty = activity.findViewById(R.id.magma_knob_beauty);
        magmaVuMeter = activity.findViewById(R.id.magma_vu_meter);
        magmaKnobBeast = activity.findViewById(R.id.magma_knob_beast);
        magmaPeakBarL = activity.findViewById(R.id.magma_peak_bar_l);
        magmaKnobOut = activity.findViewById(R.id.magma_knob_out);
        magmaPeakBarR = activity.findViewById(R.id.magma_peak_bar_r);
        magmaKnobPre = activity.findViewById(R.id.magma_knob_pre);
        magmaKnobPost = activity.findViewById(R.id.magma_knob_post);
        magmaKnobMix = activity.findViewById(R.id.magma_knob_mix);
        magmaBtnTx = activity.findViewById(R.id.magma_btn_tx);
        magmaBtnTypeAb = activity.findViewById(R.id.magma_btn_type_ab);
        magmaSeekBar = activity.findViewById(R.id.magma_seek_bar);
        magmaCurrentTime = activity.findViewById(R.id.magma_current_time);
        magmaTotalTime = activity.findViewById(R.id.magma_total_time);
        magmaBtnShuffle = activity.findViewById(R.id.magma_btn_shuffle);
        magmaBtnPrev = activity.findViewById(R.id.magma_btn_prev);
        magmaBtnPlayPause = activity.findViewById(R.id.magma_btn_play_pause);
        magmaBtnNext = activity.findViewById(R.id.magma_btn_next);
        magmaBtnRepeat = activity.findViewById(R.id.magma_btn_repeat);

        if (magmaStage != null) {
            magmaStage.setBackground(HardwareFaceplateDrawables.createBrushedMagmaSteelPlate(d));
        }
        if (magmaVuMeter != null) {
            magmaVuMeter.setStyleMode(HardwareVuGaugeView.STYLE_AMBER_TUBE);
        }

        if (magmaKnobSens != null) {
            magmaKnobSens.setKnobLabel("SENSITIVITY");
            magmaKnobSens.setOnKnobChangedListener((percent, fromUser) -> {
                if (fromUser && fxEngine != null) {
                    float threshDb = -30f + (percent / 100f) * 30f;
                    fxEngine.setCompressorParams(fxEngine.getCompressorRatio(), threshDb);
                    magmaKnobSens.setValueTextOverride(String.format(Locale.US, "%.0fdB", threshDb));
                    callback.onFxStateChangedFromCustomStage();
                }
            });
        }
        if (magmaKnobRelief != null) {
            magmaKnobRelief.setKnobLabel("BASS RELIEF");
            magmaKnobRelief.setOnKnobChangedListener((percent, fromUser) -> {
                if (fromUser && fxEngine != null) {
                    int hz = Math.round(20f + (percent / 100f) * 230f);
                    fxEngine.setHpfHz(hz);
                    magmaKnobRelief.setValueTextOverride(hz + "Hz");
                    callback.onFxStateChangedFromCustomStage();
                }
            });
        }
        if (magmaKnobBeauty != null) {
            magmaKnobBeauty.setLargeStyle(true);
            magmaKnobBeauty.setKnobLabel("BEAUTY");
            magmaKnobBeauty.setOnKnobChangedListener((percent, fromUser) -> {
                if (fromUser && fxEngine != null) {
                    fxEngine.setTapeWarmthPercent(percent);
                    magmaKnobBeauty.setValueTextOverride(percent + "%");
                    callback.onFxStateChangedFromCustomStage();
                }
            });
        }
        if (magmaKnobBeast != null) {
            magmaKnobBeast.setLargeStyle(true);
            magmaKnobBeast.setKnobLabel("BEAST");
            magmaKnobBeast.setOnKnobChangedListener((percent, fromUser) -> {
                if (fromUser && fxEngine != null) {
                    fxEngine.setTubeDrivePercent(percent);
                    fxEngine.setTubeEnabled(percent > 0);
                    magmaKnobBeast.setValueTextOverride(percent + "%");
                    callback.onFxStateChangedFromCustomStage();
                }
            });
        }
        if (magmaKnobPre != null) {
            magmaKnobPre.setKnobLabel("PRE");
            magmaKnobPre.setOnKnobChangedListener((percent, fromUser) -> {
                if (fromUser && fxEngine != null) {
                    float db = gainPercentToDb(percent);
                    fxEngine.setGainLDb(db);
                    fxEngine.setGainRDb(db);
                    magmaKnobPre.setValueTextOverride(formatGainDb(db));
                    callback.onGainKnobsChanged(fxEngine.getGainLDb(), fxEngine.getGainRDb());
                }
            });
        }
        if (magmaKnobPost != null) {
            magmaKnobPost.setKnobLabel("POST");
            magmaKnobPost.setOnKnobChangedListener((percent, fromUser) -> {
                if (fromUser && fxEngine != null) {
                    float db = (percent / 100f) * 12f;
                    fxEngine.setTrebleClarityDb(db);
                    magmaKnobPost.setValueTextOverride(String.format(Locale.US, "+%.1f", db));
                    callback.onFxStateChangedFromCustomStage();
                }
            });
        }
        if (magmaKnobMix != null) {
            magmaKnobMix.setKnobLabel("MIX");
            magmaKnobMix.setOnKnobChangedListener((percent, fromUser) -> {
                if (fromUser && fxEngine != null) {
                    fxEngine.setReverbEnabled(percent > 0);
                    fxEngine.setReverbParams(
                            fxEngine.getReverbRoomPercent(),
                            fxEngine.getReverbDampPercent(),
                            percent);
                    magmaKnobMix.setValueTextOverride(percent + "%");
                    callback.onFxStateChangedFromCustomStage();
                }
            });
        }
        if (magmaKnobOut != null) {
            magmaKnobOut.setKnobLabel("OUT");
            magmaKnobOut.setOnKnobChangedListener((percent, fromUser) -> {
                if (fromUser) {
                    lastSyncedSysVolPct = percent;
                    applySystemVolumePercent(percent);
                    magmaKnobOut.setValueTextOverride(percent + "%");
                    scheduleVolumeResync(magmaKnobOut, magmaKnobOut::isDragging,
                            pct -> {
                                magmaKnobOut.setPercent(pct);
                                magmaKnobOut.setValueTextOverride(pct + "%");
                            });
                }
            });
        }
        if (magmaBtnTx != null) {
            magmaBtnTx.setOnClickListener(v -> {
                if (fxEngine != null) {
                    fxEngine.setHeadphoneCrossfeedEnabled(!fxEngine.isHeadphoneCrossfeedEnabled());
                    updateMagmaSwitches();
                    callback.onFxStateChangedFromCustomStage();
                }
            });
        }
        if (magmaBtnTypeAb != null) {
            magmaBtnTypeAb.setOnClickListener(v -> {
                if (fxEngine != null) {
                    int nextSlot = fxEngine.getActiveSnapshotSlot() == 0 ? 1 : 0;
                    fxEngine.switchToSnapshot(nextSlot);
                    syncMagmaRackFromEngine();
                    callback.onFxStateChangedFromCustomStage();
                }
            });
            magmaBtnTypeAb.setOnLongClickListener(v -> {
                if (fxEngine != null) {
                    fxEngine.saveSnapshot(fxEngine.getActiveSnapshotSlot());
                    android.widget.Toast.makeText(
                            activity,
                            activity.getString(R.string.toast_snapshot_saved,
                                    fxEngine.getActiveSnapshotSlot() == 0 ? "A" : "B"),
                            android.widget.Toast.LENGTH_SHORT).show();
                }
                return true;
            });
        }

        wireCommonButtons(
                magmaBtnPlayPause, magmaBtnNext, magmaBtnPrev,
                magmaBtnShuffle, magmaBtnRepeat, magmaBtnFavorite, magmaBtnMore);
        wireSeekBar(magmaSeekBar, magmaCurrentTime);
        syncMagmaRackFromEngine();
        fourStagesHelper = new FourNewStagesHelper(activity, fxEngine, callback);
        fourStagesHelper.bind();
        acousticStageHelper = new AcousticWaveStageHelper(activity, fxEngine, callback);
        acousticStageHelper.bind();
    }

    private void bindRetroVinylViews() {
        retroStage = activity.findViewById(R.id.retro_vinyl_stage);
        retroVinylView = activity.findViewById(R.id.retro_vinyl_view);
        retroTitle = activity.findViewById(R.id.retro_track_title);
        if (retroTitle != null) retroTitle.setSelected(true);
        retroArtist = activity.findViewById(R.id.retro_track_artist);
        retroBtnFavorite = activity.findViewById(R.id.retro_btn_favorite);
        retroBtnMore = activity.findViewById(R.id.retro_btn_more);
        retroSeekBar = activity.findViewById(R.id.retro_seek_bar);
        retroCurrentTime = activity.findViewById(R.id.retro_current_time);
        retroTotalTime = activity.findViewById(R.id.retro_total_time);
        retroBtnShuffle = activity.findViewById(R.id.retro_btn_shuffle);
        retroBtnPrev = activity.findViewById(R.id.retro_btn_prev);
        retroBtnPlayPause = activity.findViewById(R.id.retro_btn_play_pause);
        retroBtnNext = activity.findViewById(R.id.retro_btn_next);
        retroBtnRepeat = activity.findViewById(R.id.retro_btn_repeat);
        retroDigitalMeter = activity.findViewById(R.id.retro_digital_meter);
        retroKnobVolume = activity.findViewById(R.id.retro_knob_volume);
        retroKnobBass = activity.findViewById(R.id.retro_knob_bass);
        retroKnobTreble = activity.findViewById(R.id.retro_knob_treble);

        if (retroVinylView != null) {
            retroVinylView.setOnClickListener(v -> callback.onPlayPauseClicked());
        }

        wireCommonButtons(
                retroBtnPlayPause, retroBtnNext, retroBtnPrev,
                retroBtnShuffle, retroBtnRepeat, retroBtnFavorite, retroBtnMore);
        wireSeekBar(retroSeekBar, retroCurrentTime);

        if (retroKnobVolume != null) {
            retroKnobVolume.setKnobLabel("VOLUME");
            retroKnobVolume.setPercent(readSystemVolumePercent());
            retroKnobVolume.setOnKnobChangedListener((percent, fromUser) -> {
                if (fromUser) {
                    lastSyncedSysVolPct = percent;
                    applySystemVolumePercent(percent);
                    scheduleVolumeResync(retroKnobVolume,
                            retroKnobVolume::isDragging, retroKnobVolume::setPercent);
                }
            });
        }
        if (retroKnobBass != null) {
            retroKnobBass.setKnobLabel("BASS");
            retroKnobBass.setPercent(Math.max(0, Math.min(100, fxEngine.getBassBoostPercent() / 2)));
            retroKnobBass.setValueTextOverride(fxEngine.getBassBoostPercent() + "%");
            retroKnobBass.setOnKnobChangedListener((percent, fromUser) -> {
                if (fromUser) {
                    fxEngine.setBassBoostPercent(percent * 2);
                    retroKnobBass.setValueTextOverride(fxEngine.getBassBoostPercent() + "%");
                }
            });
        }
        if (retroKnobTreble != null) {
            retroKnobTreble.setKnobLabel("TREBLE");
            retroKnobTreble.setPercent(readTreblePercentFromEq());
            retroKnobTreble.setOnKnobChangedListener((percent, fromUser) -> {
                if (fromUser) callback.onTrebleKnobChanged(percent);
            });
        }
    }

    private void bindLiquidGlassViews() {
        liquidStage = activity.findViewById(R.id.liquid_glass_stage);
        liquidArtPrev = activity.findViewById(R.id.liquid_art_prev);
        liquidArtCenter = activity.findViewById(R.id.liquid_art_center);
        liquidArtNext = activity.findViewById(R.id.liquid_art_next);
        liquidTitle = activity.findViewById(R.id.liquid_track_title);
        if (liquidTitle != null) liquidTitle.setSelected(true);
        liquidArtist = activity.findViewById(R.id.liquid_track_artist);
        liquidBtnMore = activity.findViewById(R.id.liquid_btn_more);
        liquidBtnFavorite = activity.findViewById(R.id.liquid_btn_favorite);
        liquidSeekBar = activity.findViewById(R.id.liquid_seek_bar);
        liquidCurrentTime = activity.findViewById(R.id.liquid_current_time);
        liquidTotalTime = activity.findViewById(R.id.liquid_total_time);
        liquidBtnShuffle = activity.findViewById(R.id.liquid_btn_shuffle);
        liquidBtnPrev = activity.findViewById(R.id.liquid_btn_prev);
        liquidBtnPlayPause = activity.findViewById(R.id.liquid_btn_play_pause);
        liquidBtnNext = activity.findViewById(R.id.liquid_btn_next);
        liquidBtnRepeat = activity.findViewById(R.id.liquid_btn_repeat);

        if (liquidArtPrev != null) liquidArtPrev.setOnClickListener(v -> callback.onPrevClicked());
        if (liquidArtNext != null) liquidArtNext.setOnClickListener(v -> callback.onNextClicked());
        if (liquidArtCenter != null) liquidArtCenter.setOnClickListener(v -> callback.onPlayPauseClicked());

        wireCommonButtons(
                liquidBtnPlayPause, liquidBtnNext, liquidBtnPrev,
                liquidBtnShuffle, liquidBtnRepeat, liquidBtnFavorite, liquidBtnMore);
        wireSeekBar(liquidSeekBar, liquidCurrentTime);
    }



    private void wireCommonButtons(
            @Nullable View playPause,
            @Nullable View next,
            @Nullable View prev,
            @Nullable View shuffle,
            @Nullable View repeat,
            @Nullable View favorite,
            @Nullable View more) {
        if (playPause != null) playPause.setOnClickListener(v -> callback.onPlayPauseClicked());
        if (next != null) next.setOnClickListener(v -> callback.onNextClicked());
        if (prev != null) prev.setOnClickListener(v -> callback.onPrevClicked());
        if (shuffle != null) shuffle.setOnClickListener(v -> callback.onShuffleClicked());
        if (repeat != null) repeat.setOnClickListener(v -> callback.onRepeatClicked());
        if (favorite != null) favorite.setOnClickListener(v -> callback.onFavoriteClicked());
        if (more != null) more.setOnClickListener(v -> callback.onMoreOptionsClicked());
    }

    private void wireSeekBar(@Nullable SeekBar seekBar, @Nullable TextView timeLabel) {
        if (seekBar == null) return;
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (fromUser && timeLabel != null) {
                    timeLabel.setText(TimeFormatter.formatDuration(progress));
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
                callback.onUserSeekingChanged(true);
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                callback.onUserSeekingChanged(false);
                callback.onSeekTo(sb.getProgress());
            }
        });
    }

    public UiStyleMode getCurrentMode() {
        return currentMode;
    }

    public boolean isShowEqDeck() {
        return showEqDeck;
    }

    public void setShowEqDeck(boolean show) {
        this.showEqDeck = show;
        prefs.setShowEqInCustomStyles(show);
        updateStageVisibility();
    }

    public void applyMode(UiStyleMode mode, boolean persist) {
        this.currentMode = mode != null ? mode : UiStyleMode.NEON_WAVE_V2;
        if (persist) {
            prefs.setActiveStyle(this.currentMode);
        }
        lastProgressDurMs = -1L;
        lastProgressDurSec = -1L;
        lastProgressPosSec = -1L;
        lastProgressRemSec = -1L;
        updateStageVisibility();
        applyChromeStyling();
        syncRetroKnobsFromSystemAndFx();
        syncHardwareStageKnobs();
        syncNeonWaveV2FromEngine();
        applyPanelOpacity();
    }

    /**
     * Applies the saved panel opacity to card/panel backgrounds under
     * the scroll root so the skin wallpaper shows through. Only
     * non-clickable containers with a background are faded: text,
     * buttons, chips, seek bars and custom meter views stay solid.
     * Safe to call after any background replacement.
     */
    public void applyPanelOpacity() {
        applyPanelOpacityToRoot(rootScroll, prefs.getPanelOpacityPercent());
    }

    public static void applyPanelOpacityToRoot(@Nullable View root, int percent) {
        if (root == null) return;
        int alpha = Math.round(Math.max(20, Math.min(100, percent)) * 255f / 100f);
        applyPanelAlphaRecursive(root, alpha, true);
    }

    private static void applyPanelAlphaRecursive(View view, int alpha, boolean isRoot) {
        if (!isRoot && view instanceof ViewGroup && !view.isClickable()
                && view.getBackground() != null) {
            Drawable bg = view.getBackground().mutate();
            if (bg != view.getBackground()) view.setBackground(bg);
            bg.setAlpha(alpha);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                applyPanelAlphaRecursive(group.getChildAt(i), alpha, false);
            }
        }
    }

    private void updateStageVisibility() {
        boolean isNeonV2 = currentMode == UiStyleMode.NEON_WAVE_V2;
        if (headerRackPlate != null) {
            headerRackPlate.setVisibility(isNeonV2 ? View.GONE : View.VISIBLE);
        }
        if (meterRackPlate != null) {
            meterRackPlate.setVisibility(isNeonV2 ? View.GONE : View.VISIBLE);
        }
        if (neonWaveV2Stage != null) {
            neonWaveV2Stage.setVisibility(isNeonV2 ? View.VISIBLE : View.GONE);
        }
        if (heroPlayerCard != null) {
            heroPlayerCard.setVisibility(currentMode.usesHeroPlayerStage() ? View.VISIBLE : View.GONE);
        }
        if (amberStage != null) {
            amberStage.setVisibility(currentMode == UiStyleMode.AMBER_EMBER ? View.VISIBLE : View.GONE);
        }
        if (magentaStage != null) {
            magentaStage.setVisibility(currentMode == UiStyleMode.MAGENTA_BIG_KNOB ? View.VISIBLE : View.GONE);
        }
        if (magmaStage != null) {
            magmaStage.setVisibility(currentMode == UiStyleMode.MAGMA_TUBE_RACK ? View.VISIBLE : View.GONE);
        }
        if (retroStage != null) {
            retroStage.setVisibility(currentMode == UiStyleMode.RETRO_VINYL ? View.VISIBLE : View.GONE);
        }
        if (liquidStage != null) {
            liquidStage.setVisibility(currentMode == UiStyleMode.LIQUID_GLASS ? View.VISIBLE : View.GONE);
        }
        if (fourStagesHelper != null) fourStagesHelper.updateVisibility(currentMode);
        if (acousticStageHelper != null) acousticStageHelper.updateVisibility(currentMode);

        boolean eqVisible = !isNeonV2 && (currentMode.usesHeroPlayerStage() || showEqDeck);
        if (cardEqPresets != null) cardEqPresets.setVisibility(eqVisible ? View.VISIBLE : View.GONE);
        if (cardAudioFrequency != null) cardAudioFrequency.setVisibility(eqVisible ? View.VISIBLE : View.GONE);

        if (rootScroll != null) {
            rootScroll.setPadding(
                    rootScroll.getPaddingLeft(),
                    rootScroll.getPaddingTop(),
                    rootScroll.getPaddingRight(),
                    0
            );
        }
        placeWarningLampsInActiveStage();
        callback.onStageVisibilityUpdated();
    }

    /**
     * One SignalWarningLampsView for every main playback theme: reparented
     * into the active stage (NeonWave V2 / Amber Ember / Magenta Deck /
     * Magma Rack / Retro / Liquid) so آمن/متوسط/خطر is visible without
     * scrolling past the stage; hero themes keep the global slot directly
     * under the hero card.
     */
    private void placeWarningLampsInActiveStage() {
        if (signalWarningLampsView == null || lampsHomeParent == null) return;
        View stage = null;
        int insertIndex = 1;
        switch (currentMode) {
            case NEON_WAVE_V2: stage = neonWaveV2Stage; insertIndex = 1; break;
            case AMBER_EMBER: stage = amberStage; insertIndex = 1; break;
            case MAGENTA_BIG_KNOB: stage = magentaStage; insertIndex = 1; break;
            case MAGMA_TUBE_RACK: stage = magmaStage; insertIndex = 1; break;
            case PULSAR_STUDIO: stage = fourStagesHelper != null ? fourStagesHelper.pulsarStage : null; insertIndex = 1; break;
            case ALA101_CONSOLE: stage = fourStagesHelper != null ? fourStagesHelper.alaStage : null; insertIndex = 1; break;
            case DATAMIND_GRANULAR: stage = fourStagesHelper != null ? fourStagesHelper.datamindStage : null; insertIndex = 1; break;
            case STANIC_BEAST: stage = fourStagesHelper != null ? fourStagesHelper.stanicStage : null; insertIndex = 1; break;
            case ACOUSTIC_WAVE: stage = acousticStageHelper != null ? acousticStageHelper.stage : null; insertIndex = 1; break;
            case RETRO_VINYL: stage = retroStage; insertIndex = 1; break;
            case LIQUID_GLASS: stage = liquidStage; insertIndex = 1; break;
            default: break;
        }
        ViewGroup target = (stage instanceof ViewGroup) ? (ViewGroup) stage : lampsHomeParent;
        if (signalWarningLampsView.getParent() == target) return;
        ViewGroup oldParent = (ViewGroup) signalWarningLampsView.getParent();
        if (oldParent != null) oldParent.removeView(signalWarningLampsView);
        float d = activity.getResources().getDisplayMetrics().density;
        if (target == lampsHomeParent) {
            int idx = Math.max(0, Math.min(lampsHomeIndex, target.getChildCount()));
            target.addView(signalWarningLampsView, idx, lampsHomeParams);
        } else {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Math.round(96f * d));
            lp.topMargin = Math.round(6f * d);
            lp.bottomMargin = Math.round(6f * d);
            int idx = Math.max(0, Math.min(insertIndex, target.getChildCount()));
            target.addView(signalWarningLampsView, idx, lp);
        }
        signalWarningLampsView.setVisibility(View.VISIBLE);
    }

    /** Unified manual Gain mapping: -12..+18 dB (saved dB values keep meaning). */
    static float gainPercentToDb(int percent) {
        float p = Math.max(0, Math.min(100, percent));
        return AudioFxEngine.MANUAL_GAIN_MIN_DB
                + p * (AudioFxEngine.MANUAL_GAIN_MAX_DB - AudioFxEngine.MANUAL_GAIN_MIN_DB) / 100f;
    }

    static int gainDbToPercent(float db) {
        float span = AudioFxEngine.MANUAL_GAIN_MAX_DB - AudioFxEngine.MANUAL_GAIN_MIN_DB;
        float pct = (db - AudioFxEngine.MANUAL_GAIN_MIN_DB) / span * 100f;
        return Math.max(0, Math.min(100, Math.round(pct)));
    }

    static String formatGainDb(float db) {
        return String.format(Locale.US, "%+.1fdB", db);
    }

    public void applyChromeStyling() {
        float density = activity.getResources().getDisplayMetrics().density;

        // Status bar light/dark icon polarity
        WindowInsetsControllerCompat insetsController =
                new WindowInsetsControllerCompat(activity.getWindow(), activity.getWindow().getDecorView());
        insetsController.setAppearanceLightStatusBars(!currentMode.isDarkCanvas);
        insetsController.setAppearanceLightNavigationBars(!currentMode.isDarkCanvas);

        if (textUiStyleLabel != null) {
            textUiStyleLabel.setText(activity.getString(R.string.btn_ui_style_label)
                    + " • " + activity.getString(currentMode.shortBadgeRes));
        }

        if (trackAdapter != null) trackAdapter.setUiStyleMode(currentMode);
        if (presetAdapter != null) presetAdapter.setUiStyleMode(currentMode);

        if (currentMode == UiStyleMode.RETRO_VINYL) {
            if (headerAppTitle != null) {
                headerAppTitle.setText(R.string.app_name);
                headerAppTitle.getPaint().setShader(null);
                headerAppTitle.setTextColor(0xFF2D1B10);
                headerAppTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
                headerAppTitle.invalidate();
            }
            if (badgeBrandSubtitle != null) {
                badgeBrandSubtitle.setText(R.string.brand_subtitle);
                badgeBrandSubtitle.setBackgroundResource(R.drawable.bg_retro_sub_card);
                badgeBrandSubtitle.setTextColor(0xFF96380A);
            }
            if (btnUiStyle != null) btnUiStyle.setBackgroundResource(R.drawable.bg_retro_sub_card);
            if (iconUiStyle != null) iconUiStyle.setColorFilter(0xFFC25216);
            if (textUiStyleLabel != null) textUiStyleLabel.setTextColor(0xFF2D1B10);
            if (btnDriveMode != null) btnDriveMode.setColorFilter(0xFF96380A);
            if (btnPickFiles != null) btnPickFiles.setColorFilter(0xFF96380A);
            if (btnRescan != null) btnRescan.setColorFilter(0xFF6B492D);

            styleSharedSubCard(cardEqPresets, R.drawable.bg_retro_sub_card);
            styleSharedSubCard(cardAudioFrequency, R.drawable.bg_retro_sub_card);
            styleSharedSubCard(cardUpNext, R.drawable.bg_retro_sub_card);

            if (sectionEqPresetsTitle != null) sectionEqPresetsTitle.setTextColor(0xFF2D1B10);
            if (sectionAudioFreqTitle != null) sectionAudioFreqTitle.setTextColor(0xFF2D1B10);
            if (sectionUpNextTitle != null) {
                sectionUpNextTitle.setText(R.string.section_vinyl_playlist);
                sectionUpNextTitle.setTextColor(0xFF2D1B10);
            }
            if (iconEqPresets != null) iconEqPresets.setColorFilter(0xFF8B4E24);
            if (iconUpNext != null) iconUpNext.setColorFilter(0xFF8B4E24);
            if (btnSortTracks != null) {
                btnSortTracks.setBackgroundResource(R.drawable.bg_retro_sub_card);
                btnSortTracks.setTextColor(0xFF6B492D);
            }
            if (btnToggleSearch != null) btnToggleSearch.setColorFilter(0xFF6B492D);
            if (badgeEqMode != null) badgeEqMode.setTextColor(0xFFC25216);
            if (btnMeterPower != null) btnMeterPower.setBackgroundResource(R.drawable.bg_retro_sub_card);
            if (btnMeterSwitch != null) btnMeterSwitch.setBackgroundResource(R.drawable.bg_retro_sub_card);
            if (btnDiscoModeToggle != null) btnDiscoModeToggle.setBackgroundResource(R.drawable.bg_retro_sub_card);
            if (textMeterPower != null) textMeterPower.setTextColor(0xFF2D1B10);
            if (textMeterSwitch != null) textMeterSwitch.setTextColor(0xFF2D1B10);
            if (textDiscoModeToggle != null) textDiscoModeToggle.setTextColor(0xFF2D1B10);
            if (equalizerView != null) equalizerView.setPaletteColors(0xFFC25216, 0xFFD99B4E, 0xFF8B4E24);
            if (headerEmblem3d != null) headerEmblem3d.setPaletteColors(0xFFD97706, 0xFFC25216, 0xFFF59E0B, true);
            if (signalWarningLampsView != null) signalWarningLampsView.setSkinMode(SignalWarningLampsView.SKIN_LIGHT_RETRO);
        } else if (currentMode == UiStyleMode.LIQUID_GLASS) {
            if (headerAppTitle != null) {
                headerAppTitle.setText(R.string.app_name);
                headerAppTitle.getPaint().setShader(null);
                headerAppTitle.setTextColor(0xFF1E1B4B);
                headerAppTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
                headerAppTitle.invalidate();
            }
            if (badgeBrandSubtitle != null) {
                badgeBrandSubtitle.setText(R.string.brand_subtitle);
                badgeBrandSubtitle.setBackgroundResource(R.drawable.bg_liquid_glass_card);
                badgeBrandSubtitle.setTextColor(0xFF6D28D9);
            }
            if (btnUiStyle != null) btnUiStyle.setBackgroundResource(R.drawable.bg_liquid_glass_card);
            if (iconUiStyle != null) iconUiStyle.setColorFilter(0xFF6D28D9);
            if (textUiStyleLabel != null) textUiStyleLabel.setTextColor(0xFF1E1B4B);
            if (btnDriveMode != null) btnDriveMode.setColorFilter(0xFF6D28D9);
            if (btnPickFiles != null) btnPickFiles.setColorFilter(0xFF6D28D9);
            if (btnRescan != null) btnRescan.setColorFilter(0xFF4338CA);

            styleSharedSubCard(cardEqPresets, R.drawable.bg_liquid_glass_card);
            styleSharedSubCard(cardAudioFrequency, R.drawable.bg_liquid_glass_card);
            styleSharedSubCard(cardUpNext, R.drawable.bg_liquid_glass_card);

            if (sectionEqPresetsTitle != null) sectionEqPresetsTitle.setTextColor(0xFF1E1B4B);
            if (sectionAudioFreqTitle != null) sectionAudioFreqTitle.setTextColor(0xFF1E1B4B);
            if (sectionUpNextTitle != null) {
                sectionUpNextTitle.setText(R.string.section_up_next);
                sectionUpNextTitle.setTextColor(0xFF1E1B4B);
            }
            if (iconEqPresets != null) iconEqPresets.setColorFilter(0xFF6D28D9);
            if (iconUpNext != null) iconUpNext.setColorFilter(0xFF6D28D9);
            if (btnSortTracks != null) {
                btnSortTracks.setBackgroundResource(R.drawable.bg_liquid_glass_card);
                btnSortTracks.setTextColor(0xFF4338CA);
            }
            if (btnToggleSearch != null) btnToggleSearch.setColorFilter(0xFF4338CA);
            if (badgeEqMode != null) badgeEqMode.setTextColor(0xFF6D28D9);
            if (btnMeterPower != null) btnMeterPower.setBackgroundResource(R.drawable.bg_liquid_glass_card);
            if (btnMeterSwitch != null) btnMeterSwitch.setBackgroundResource(R.drawable.bg_liquid_glass_card);
            if (btnDiscoModeToggle != null) btnDiscoModeToggle.setBackgroundResource(R.drawable.bg_liquid_glass_card);
            if (textMeterPower != null) textMeterPower.setTextColor(0xFF1E1B4B);
            if (textMeterSwitch != null) textMeterSwitch.setTextColor(0xFF1E1B4B);
            if (textDiscoModeToggle != null) textDiscoModeToggle.setTextColor(0xFF1E1B4B);
            if (equalizerView != null) equalizerView.setPaletteColors(0xFF38BDF8, 0xFF8B5CF6, 0xFFEC4899);
            if (headerEmblem3d != null) headerEmblem3d.setPaletteColors(0xFF38BDF8, 0xFF8B5CF6, 0xFFEC4899, true);
            if (signalWarningLampsView != null) signalWarningLampsView.setSkinMode(SignalWarningLampsView.SKIN_LIGHT_GLASS);
        } else {
            // Dark cosmic & 4K Pro Theme Skins
            NeonPalette effectivePalette = currentMode.isProThemeSkin()
                    ? currentMode.getSignaturePalette()
                    : activePalette;
            int headerTitleColor;
            int secondaryColor;
            if (currentMode == UiStyleMode.AMBER_EMBER) {
                headerTitleColor = 0xFFFFE5D0;
                secondaryColor = 0xFFFF9240;
            } else if (currentMode == UiStyleMode.MAGENTA_BIG_KNOB) {
                headerTitleColor = 0xFFFAF3FA;
                secondaryColor = 0xFFFF66F4;
            } else if (currentMode == UiStyleMode.MAGMA_TUBE_RACK) {
                headerTitleColor = 0xFFF1F4F8;
                secondaryColor = 0xFFFFB347;
            } else if (currentMode == UiStyleMode.DARK_MINIMAL) {
                headerTitleColor = 0xFFFFFFFF;
                secondaryColor = 0xFF94A3B8;
            } else {
                headerTitleColor = ContextCompat.getColor(activity, R.color.text_primary);
                secondaryColor = ContextCompat.getColor(activity, R.color.text_secondary);
            }

            if (headerAppTitle != null) {
                if (currentMode == UiStyleMode.POWER_3D || currentMode == UiStyleMode.NEON_WAVE_V2) {
                    headerAppTitle.setText("NeonWave");
                    headerAppTitle.setTextColor(0xFFFFFFFF);
                    headerAppTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f);
                    applyHeaderNeonGradient(headerAppTitle);
                } else {
                    headerAppTitle.setText(R.string.app_name);
                    headerAppTitle.getPaint().setShader(null);
                    headerAppTitle.setTextColor(headerTitleColor);
                    headerAppTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
                    headerAppTitle.invalidate();
                }
            }
            if (currentMode == UiStyleMode.NEON_WAVE_V2 && nwv2HeaderTitle != null) {
                applyHeaderNeonGradient(nwv2HeaderTitle);
            }
            if (headerEmblem3d != null) {
                headerEmblem3d.setPaletteColors(
                        effectivePalette.primaryNeon, effectivePalette.secondaryNeon, effectivePalette.tertiaryGlow, false);
            }
            if (nwv2Emblem3d != null) {
                nwv2Emblem3d.setPaletteColors(0xFF00F5FF, 0xFF8B5CF6, 0xFFFF4FD8, false);
            }
            if (currentMode.is3dGlassStyle()) {
                if (badgeBrandSubtitle != null) {
                    if (currentMode == UiStyleMode.POWER_3D) {
                        badgeBrandSubtitle.setText("ALL-FORMAT AUDIO ENGINE");
                        badgeBrandSubtitle.setBackground(null);
                        badgeBrandSubtitle.setTextColor(0xFF9AA4B2);
                    } else {
                        badgeBrandSubtitle.setText(R.string.brand_subtitle);
                        badgeBrandSubtitle.setBackgroundResource(R.drawable.bg_neon_3d_pill);
                    }
                }
                if (btnUiStyle != null) btnUiStyle.setBackgroundResource(R.drawable.bg_neon_3d_pill);
                if (iconUiStyle != null) iconUiStyle.setColorFilter(
                        currentMode == UiStyleMode.POWER_3D ? effectivePalette.primaryNeon : effectivePalette.secondaryNeon);
                if (textUiStyleLabel != null) textUiStyleLabel.setTextColor(0xFFF8FAFC);

                apply3DCircleBg(btnDriveMode, currentMode == UiStyleMode.POWER_3D ? 0xFF9B6BFF : effectivePalette.secondaryNeon);
                apply3DCircleBg(btnPickFiles, currentMode == UiStyleMode.POWER_3D ? 0xFF35E0FF : effectivePalette.secondaryNeon);
                apply3DCircleBg(btnRescan, currentMode == UiStyleMode.POWER_3D ? 0xFF9AA4B2 : 0xFFCBD5E1);
                apply3DCircleBg(btnToggleSearch, 0xFFCBD5E1);
                apply3DCircleBg(heroBtnShuffle, null);
                apply3DCircleBg(heroBtnPrev, null);
                apply3DCircleBg(heroBtnNext, null);
                apply3DCircleBg(heroBtnRepeat, null);
                apply3DCircleBg(heroBtnFavorite, null);
                apply3DCircleBg(heroBtnMoreOptions, null);

                if (heroBtnPlayPause != null) {
                    heroBtnPlayPause.setBackgroundResource(R.drawable.bg_neon_3d_play_dome);
                    heroBtnPlayPause.setTag(heroBtnPlayPause.getBackground());
                }
                if (boxSubBassDrive != null) boxSubBassDrive.setBackgroundResource(R.drawable.bg_neon_3d_well);
                if (btnMeterPower != null) btnMeterPower.setBackgroundResource(R.drawable.bg_neon_3d_pill);
                if (btnMeterSwitch != null) btnMeterSwitch.setBackgroundResource(R.drawable.bg_neon_3d_pill);
                if (btnDiscoModeToggle != null) btnDiscoModeToggle.setBackgroundResource(R.drawable.bg_neon_3d_pill);
                if (textMeterPower != null) textMeterPower.setTextColor(0xFFF8FAFC);
                if (textMeterSwitch != null) textMeterSwitch.setTextColor(0xFFF8FAFC);
                if (textDiscoModeToggle != null) textDiscoModeToggle.setTextColor(0xFFF8FAFC);
            } else {
                if (badgeBrandSubtitle != null) {
                    badgeBrandSubtitle.setText(R.string.brand_subtitle);
                    badgeBrandSubtitle.setBackgroundResource(R.drawable.bg_pill_badge);
                }
                if (btnUiStyle != null) btnUiStyle.setBackgroundResource(R.drawable.bg_pill_badge);
                if (iconUiStyle != null) iconUiStyle.setColorFilter(effectivePalette.secondaryNeon);
                if (textUiStyleLabel != null) textUiStyleLabel.setTextColor(headerTitleColor);
                if (btnDriveMode != null) btnDriveMode.setColorFilter(effectivePalette.primaryNeon);
                if (btnPickFiles != null) btnPickFiles.setColorFilter(effectivePalette.secondaryNeon);
                if (btnRescan != null) btnRescan.setColorFilter(secondaryColor);
                if (boxSubBassDrive != null) boxSubBassDrive.setBackgroundResource(R.drawable.bg_pill_badge);
                if (heroBtnPlayPause != null) heroBtnPlayPause.setTag(null);
                if (btnMeterPower != null) btnMeterPower.setBackgroundResource(R.drawable.bg_pill_badge);
                if (btnMeterSwitch != null) btnMeterSwitch.setBackgroundResource(R.drawable.bg_pill_badge);
                if (btnDiscoModeToggle != null) btnDiscoModeToggle.setBackgroundResource(R.drawable.bg_pill_badge);
                if (textMeterPower != null) textMeterPower.setTextColor(headerTitleColor);
                if (textMeterSwitch != null) textMeterSwitch.setTextColor(headerTitleColor);
                if (textDiscoModeToggle != null) textDiscoModeToggle.setTextColor(headerTitleColor);
            }

            if (cardEqPresets != null) cardEqPresets.setTag(null);
            if (cardAudioFrequency != null) cardAudioFrequency.setTag(null);
            if (cardUpNext != null) cardUpNext.setTag(null);

            if (sectionEqPresetsTitle != null) sectionEqPresetsTitle.setTextColor(headerTitleColor);
            if (sectionAudioFreqTitle != null) sectionAudioFreqTitle.setTextColor(headerTitleColor);
            if (sectionUpNextTitle != null) {
                sectionUpNextTitle.setText(R.string.section_up_next);
                sectionUpNextTitle.setTextColor(headerTitleColor);
            }
            if (iconEqPresets != null) iconEqPresets.setColorFilter(effectivePalette.primaryNeon);
            if (iconUpNext != null) iconUpNext.setColorFilter(effectivePalette.secondaryNeon);
            if (btnSortTracks != null) {
                if (currentMode.is3dGlassStyle()) {
                    btnSortTracks.setBackgroundResource(R.drawable.bg_neon_3d_pill);
                } else {
                    btnSortTracks.setBackgroundResource(R.drawable.bg_pill_badge);
                }
                btnSortTracks.setTextColor(secondaryColor);
            }
            if (btnToggleSearch != null) btnToggleSearch.setColorFilter(secondaryColor);

            if (signalWarningLampsView != null) {
                signalWarningLampsView.setSkinMode(currentMode == UiStyleMode.MAGMA_TUBE_RACK
                        ? SignalWarningLampsView.SKIN_STEEL
                        : SignalWarningLampsView.SKIN_DARK);
            }

            applyDarkPalette(effectivePalette, density);
        }
        applySkinWallpaper(currentMode);
    }

    private void applySkinWallpaper(@Nullable UiStyleMode mode) {
        UiStyleMode safe = mode != null ? mode : UiStyleMode.NEON_WAVE_V2;
        if (rootScroll != null) {
            rootScroll.setTag(R.id.root_scroll, null);
            rootScroll.setBackgroundColor(Color.TRANSPARENT);
        }
        if (skinWallpaperBg == null && skinWallpaperScrim == null) return;
        if (safe == lastWallpaperMode) return;
        lastWallpaperMode = safe;

        int wallRes;
        int[] scrimColors;
        switch (safe) {
            case POWER_3D:
                wallRes = R.drawable.bg_wall_power_3d;
                scrimColors = new int[]{0x3305060C, 0x52070814, 0x7A05060C};
                break;
            case PULSAR_STUDIO:
                wallRes = R.drawable.bg_wall_amber_stage;
                scrimColors = new int[]{0x3D120B04, 0x5C140D06, 0x850C0804};
                break;
            case ALA101_CONSOLE:
                wallRes = R.drawable.bg_wall_ala101_dj;
                scrimColors = new int[]{0x38051018, 0x5808141E, 0x80060D14};
                break;
            case AMBER_EMBER:
                wallRes = R.drawable.bg_wall_amber_stage;
                scrimColors = new int[]{0x3A140904, 0x58120A05, 0x800B0603};
                break;
            case MAGENTA_BIG_KNOB:
                wallRes = R.drawable.bg_wall_magenta_guitar;
                scrimColors = new int[]{0x38140614, 0x58140814, 0x800D050D};
                break;
            case MAGMA_TUBE_RACK:
                wallRes = R.drawable.bg_wall_amber_stage;
                scrimColors = new int[]{0x40120806, 0x5E100908, 0x850A0606};
                break;
            case DATAMIND_GRANULAR:
                wallRes = R.drawable.bg_wall_datamind_violet;
                scrimColors = new int[]{0x360A0614, 0x560B0716, 0x7E07050F};
                break;
            case STANIC_BEAST:
                wallRes = R.drawable.bg_wall_stanic_emerald;
                scrimColors = new int[]{0x3604120C, 0x5605100C, 0x7E040A08};
                break;
            case ACOUSTIC_WAVE:
                wallRes = R.drawable.bg_wall_neon_wave_v2;
                scrimColors = new int[]{0x3C050618, 0x5A0A0826, 0x8404050E};
                break;
            case DARK_MINIMAL:
                wallRes = R.drawable.bg_wall_oled_calm;
                scrimColors = new int[]{0x4704050B, 0x6604060D, 0x8C020307};
                break;
            case RETRO_VINYL:
                wallRes = R.drawable.bg_wall_retro_violin;
                scrimColors = new int[]{0x8CF7ECE0, 0xA8F3E4D4, 0xBEEEDBC8};
                break;
            case LIQUID_GLASS:
                wallRes = R.drawable.bg_wall_liquid_piano;
                scrimColors = new int[]{0x82EAF4FF, 0x9EE3F0FF, 0xB4DAEBFF};
                break;
            case NEON_WAVE_V2:
            default:
                wallRes = R.drawable.bg_wall_neon_wave_v2;
                scrimColors = new int[]{0x3805060B, 0x54060812, 0x7A05060B};
                break;
        }
        if (skinWallpaperBg != null) {
            setWallpaperImage(wallRes);
        }
        if (skinWallpaperScrim != null) {
            GradientDrawable scrim = new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM, scrimColors);
            scrim.setDither(true);
            skinWallpaperScrim.setBackground(scrim);
        }
    }

    /**
     * Decodes the wallpaper at display size instead of full size, on a
     * background thread. The bg_wall_* images live in drawable-nodpi,
     * so the decoder no longer density-scales a 720x1280 JPEG up to
     * e.g. 2160x3840 (~33 MB) on xxhdpi screens; inSampleSize
     * additionally caps the bitmap near the real display size on
     * smaller screens. Sampling math is unchanged from the old
     * UI-thread decode; only the thread and the stale-result guard
     * are new.
     */
    private void setWallpaperImage(int wallRes) {
        final int generation = wallpaperGeneration.incrementAndGet();
        // Capture everything the worker needs on the UI thread; decode
        // against the application resources so the task itself never
        // touches the activity.
        final Resources resources = activity.getApplicationContext().getResources();
        final int targetW = Math.max(1, resources.getDisplayMetrics().widthPixels);
        final int targetH = Math.max(1, resources.getDisplayMetrics().heightPixels);
        try {
            ensureWallpaperExecutor().execute(() -> {
                // Superseded before we even started: skip the decode.
                if (wallpaperGeneration.get() != generation) return;
                Bitmap decoded = null;
                try {
                    BitmapFactory.Options bounds = new BitmapFactory.Options();
                    bounds.inJustDecodeBounds = true;
                    BitmapFactory.decodeResource(resources, wallRes, bounds);
                    int sample = 1;
                    while (bounds.outWidth / (sample * 2) >= targetW
                            && bounds.outHeight / (sample * 2) >= targetH) {
                        sample *= 2;
                    }
                    BitmapFactory.Options opts = new BitmapFactory.Options();
                    opts.inSampleSize = sample;
                    opts.inScaled = false;
                    decoded = BitmapFactory.decodeResource(resources, wallRes, opts);
                } catch (Throwable ignored) {
                    decoded = null; // fall through to the plain resource path
                }
                final Bitmap result = decoded;
                wallpaperMainHandler.post(() -> applyWallpaperResult(generation, wallRes, result));
            });
        } catch (RejectedExecutionException e) {
            // Executor shut down concurrently (host destroying): keep
            // the current wallpaper rather than decoding on the UI
            // thread during teardown. CAS so a newer request that
            // already superseded this one is not invalidated.
            wallpaperGeneration.compareAndSet(generation, generation + 1);
        }
    }

    /** UI thread only. Applies a finished decode iff it is still the newest request. */
    private void applyWallpaperResult(int generation, int wallRes, @Nullable Bitmap decoded) {
        if (wallpaperGeneration.get() != generation || skinWallpaperBg == null) {
            // A newer switch (or shutdown) won: never show or leak it.
            if (decoded != null && !decoded.isRecycled()) decoded.recycle();
            return;
        }
        if (decoded == null) {
            skinWallpaperBg.setImageResource(wallRes);
            return;
        }
        Bitmap previous = wallpaperBitmap;
        wallpaperBitmap = decoded;
        skinWallpaperBg.setImageBitmap(decoded);
        if (previous != null && previous != decoded && !previous.isRecycled()) {
            previous.recycle();
        }
    }

    private ExecutorService ensureWallpaperExecutor() {
        ExecutorService executor = wallpaperExecutor;
        if (executor != null && !executor.isShutdown()) return executor;
        synchronized (wallpaperExecutorLock) {
            executor = wallpaperExecutor;
            if (executor == null || executor.isShutdown()) {
                executor = Executors.newSingleThreadExecutor(runnable -> {
                    Thread thread = new Thread(runnable, "skin-wallpaper-decode");
                    thread.setDaemon(true);
                    return thread;
                });
                wallpaperExecutor = executor;
            }
            return executor;
        }
    }

    /**
     * Drops any pending wallpaper decode and stops its thread. Call
     * from the host activity's onDestroy. The currently displayed
     * bitmap is deliberately not recycled here (the view may still
     * draw it during teardown); it is reclaimed with the activity.
     * Safe to call repeatedly; a later style switch recreates the
     * executor, so reuse cannot break.
     */
    public void shutdown() {
        wallpaperGeneration.incrementAndGet();
        synchronized (wallpaperExecutorLock) {
            ExecutorService executor = wallpaperExecutor;
            wallpaperExecutor = null;
            if (executor != null) executor.shutdownNow();
        }
    }

    private void applyHeaderNeonGradient(@Nullable TextView tv) {
        if (tv == null) return;
        Runnable apply = () -> {
            if (currentMode != UiStyleMode.POWER_3D && currentMode != UiStyleMode.NEON_WAVE_V2) return;
            float w = tv.getWidth();
            if (w <= 0f) {
                w = tv.getPaint().measureText(tv.getText().toString());
            }
            if (w <= 0f) w = 260f;
            Shader shader = new LinearGradient(
                    0f, 0f, w, 0f,
                    new int[]{0xFF35E0FF, 0xFF9B6BFF, 0xFFFF4FD8},
                    null,
                    Shader.TileMode.CLAMP);
            tv.getPaint().setShader(shader);
            tv.invalidate();
        };
        if (tv.getWidth() > 0) {
            apply.run();
        } else {
            apply.run();
            tv.post(apply);
        }
    }

    private void apply3DCircleBg(@Nullable ImageButton btn, @Nullable Integer tintColor) {
        if (btn == null) return;
        btn.setBackgroundResource(R.drawable.bg_neon_3d_btn_circle);
        if (tintColor != null) {
            btn.setColorFilter(tintColor);
        }
    }



    private void styleSharedSubCard(@Nullable View card, int drawableRes) {
        if (card == null) return;
        card.setTag(null);
        card.setBackgroundResource(drawableRes);
    }

    public void applyDarkPalette(NeonPalette palette, float density) {
        NeonPalette resolved = currentMode.isProThemeSkin()
                ? currentMode.getSignaturePalette()
                : (palette != null ? palette : NeonPalette.DEFAULT);
        this.activePalette = resolved;
        if (!currentMode.isDarkCanvas) return;

        DynamicThemeRenderer.applyCosmicCanvas(rootScroll, activePalette, density, currentMode);
        if (rootScroll != null) {
            rootScroll.setTag(R.id.root_scroll, null);
            rootScroll.setBackgroundColor(Color.TRANSPARENT);
        }
        DynamicThemeRenderer.applyHeroCard(heroPlayerCard, activePalette, density, currentMode);
        DynamicThemeRenderer.applySubCard(cardEqPresets, activePalette, density, currentMode);
        DynamicThemeRenderer.applySubCard(cardAudioFrequency, activePalette, density, currentMode);
        DynamicThemeRenderer.applySubCard(cardUpNext, activePalette, density, currentMode);
        if (currentMode == UiStyleMode.POWER_3D) {
            if (badgeBrandSubtitle != null) badgeBrandSubtitle.setTextColor(0xFF9AA4B2);
            if (btnPickFiles != null) btnPickFiles.setColorFilter(0xFF35E0FF);
        } else {
            DynamicThemeRenderer.applySubtitlePill(activity, badgeBrandSubtitle, activePalette);
            if (btnPickFiles != null) btnPickFiles.setColorFilter(activePalette.secondaryNeon);
        }
        DynamicThemeRenderer.applyAccentTextColor(badgeEqMode, activePalette.secondaryNeon);
        if (iconUiStyle != null) {
            iconUiStyle.setColorFilter(currentMode == UiStyleMode.POWER_3D
                    ? activePalette.primaryNeon
                    : activePalette.secondaryNeon);
        }
        if (equalizerView != null) {
            equalizerView.setPaletteColors(
                    activePalette.secondaryNeon, activePalette.tertiaryGlow, activePalette.primaryNeon);
        }
        if (headerEmblem3d != null) {
            headerEmblem3d.setPaletteColors(
                    activePalette.primaryNeon, activePalette.secondaryNeon, activePalette.tertiaryGlow, false);
        }
        if (nwv2Emblem3d != null) {
            nwv2Emblem3d.setPaletteColors(
                    activePalette.primaryNeon, activePalette.secondaryNeon, activePalette.tertiaryGlow, false);
        }
    }

    public int getAccentTextColorForTabs() {
        if (currentMode == UiStyleMode.RETRO_VINYL) return 0xFFC25216;
        if (currentMode == UiStyleMode.LIQUID_GLASS) return 0xFF6D28D9;
        if (currentMode.isProThemeSkin()) return currentMode.getSignaturePalette().secondaryNeon;
        return activePalette.secondaryNeon;
    }

    public int getSecondaryTextColorForTabs() {
        if (currentMode == UiStyleMode.RETRO_VINYL) return 0xFF7A5638;
        if (currentMode == UiStyleMode.LIQUID_GLASS) return 0xFF4F46E5;
        if (currentMode == UiStyleMode.DARK_MINIMAL) return 0xFF94A3B8;
        return ContextCompat.getColor(activity, R.color.text_secondary);
    }

    public void bindTrack(Track track, List<Track> displayedTracks) {
        if (track == null) return;
        this.currentTrackId = track.getId();

        if (nwv2Title != null) nwv2Title.setText(track.getTitle());
        if (nwv2Artist != null) nwv2Artist.setText(track.getArtist());
        if (nwv2FormatBadge != null) {
            String fmt = track.getFormat();
            nwv2FormatBadge.setText(fmt != null && !fmt.isEmpty() ? fmt : track.getQualityBadgeText());
        }
        if (amberTitle != null) amberTitle.setText(track.getTitle());
        if (amberArtist != null) amberArtist.setText(track.getArtist());
        if (magentaTitle != null) magentaTitle.setText(track.getTitle());
        if (magentaArtist != null) magentaArtist.setText(track.getArtist());
        if (magmaTitle != null) magmaTitle.setText(track.getTitle());
        if (magmaArtist != null) magmaArtist.setText(track.getArtist());
        if (retroTitle != null) retroTitle.setText(track.getTitle());
        if (retroArtist != null) retroArtist.setText(track.getArtist());
        if (liquidTitle != null) liquidTitle.setText(track.getTitle());
        if (liquidArtist != null) liquidArtist.setText(track.getArtist());

        if (track.getDurationMs() > 0) {
            String totalStr = TimeFormatter.formatDuration(track.getDurationMs());
            int max = (int) track.getDurationMs();
            setSeekMaxAndTotal(nwv2SeekBar, nwv2TotalTime, max, totalStr);
            setSeekMaxAndTotal(amberSeekBar, null, max, totalStr);
            if (amberRemainingTime != null) amberRemainingTime.setText("-" + totalStr);
            setSeekMaxAndTotal(magentaSeekBar, magentaTotalTime, max, totalStr);
            setSeekMaxAndTotal(magmaSeekBar, magmaTotalTime, max, totalStr);
            setSeekMaxAndTotal(retroSeekBar, retroTotalTime, max, totalStr);
            setSeekMaxAndTotal(liquidSeekBar, liquidTotalTime, max, totalStr);
            lastProgressDurMs = track.getDurationMs();
            lastProgressDurSec = track.getDurationMs() / 1000L;
        }
        lastProgressPosSec = -1L;
        lastProgressRemSec = -1L;

        if (fourStagesHelper != null) fourStagesHelper.bindTrack(track);
        if (acousticStageHelper != null) acousticStageHelper.bindTrack(track);
        updateFavoriteUi(track.isFavorite());
        setDefaultArt();
        loadNeighborArtForLiquidStack(track, displayedTracks);
    }

    public void onActiveAlbumBitmapLoaded(String trackId, @Nullable Bitmap bitmap) {
        if (currentTrackId == null || !currentTrackId.equals(trackId)) return;
        if (bitmap != null && !bitmap.isRecycled()) {
            if (nwv2AlbumArt != null) nwv2AlbumArt.setImageBitmap(bitmap);
            if (liquidArtCenter != null) liquidArtCenter.setImageBitmap(bitmap);
            if (retroVinylView != null) retroVinylView.setAlbumBitmap(bitmap);
        } else {
            setDefaultArt();
        }
    }

    private void setDefaultArt() {
        if (nwv2AlbumArt != null) nwv2AlbumArt.setImageResource(R.drawable.img_default_album_art);
        if (liquidArtCenter != null) liquidArtCenter.setImageResource(R.drawable.img_default_album_art);
        if (retroVinylView != null) retroVinylView.setAlbumBitmap(null);
    }

    private void loadNeighborArtForLiquidStack(Track current, List<Track> list) {
        if (liquidArtPrev == null || liquidArtNext == null) return;
        liquidArtPrev.setImageResource(R.drawable.img_default_album_art);
        liquidArtNext.setImageResource(R.drawable.img_default_album_art);
        if (list == null || list.size() < 2) return;

        int idx = -1;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).getId().equals(current.getId())) {
                idx = i;
                break;
            }
        }
        if (idx < 0) return;

        Track prevTrack = list.get((idx - 1 + list.size()) % list.size());
        Track nextTrack = list.get((idx + 1) % list.size());
        int artPx = Math.round(116 * activity.getResources().getDisplayMetrics().density);
        String expectedId = current.getId();

        repository.loadAlbumArtAsync(prevTrack, artPx, (tid, bmp) -> {
            if (expectedId.equals(currentTrackId) && bmp != null && !bmp.isRecycled()) {
                liquidArtPrev.setImageBitmap(bmp);
            }
        });
        repository.loadAlbumArtAsync(nextTrack, artPx, (tid, bmp) -> {
            if (expectedId.equals(currentTrackId) && bmp != null && !bmp.isRecycled()) {
                liquidArtNext.setImageBitmap(bmp);
            }
        });
    }

    public void updatePlayingState(boolean playing) {
        this.isPlayingState = playing;
        int iconRes = playing ? R.drawable.ic_pause : R.drawable.ic_play;
        if (nwv2BtnPlayPause != null) nwv2BtnPlayPause.setImageResource(iconRes);
        if (amberBtnPlayPause != null) amberBtnPlayPause.setImageResource(iconRes);
        if (magentaBtnPlayPause != null) magentaBtnPlayPause.setImageResource(iconRes);
        if (magmaBtnPlayPause != null) magmaBtnPlayPause.setImageResource(iconRes);
        if (retroBtnPlayPause != null) retroBtnPlayPause.setImageResource(iconRes);
        if (liquidBtnPlayPause != null) liquidBtnPlayPause.setImageResource(iconRes);

        if (nwv2Waveform != null) nwv2Waveform.setPlaying(playing);
        if (nwv2VuL != null) nwv2VuL.setPlaying(playing);
        if (nwv2VuR != null) nwv2VuR.setPlaying(playing);
        if (nwv2VuMaster != null) nwv2VuMaster.setPlaying(playing);
        if (nwv2VuBass != null) nwv2VuBass.setPlaying(playing);
        if (nwv2SpectrumBars != null) nwv2SpectrumBars.setPlaying(playing);
        if (nwv2DspWave != null) nwv2DspWave.setPlaying(playing);
        if (nwv2FiveBandEq != null) nwv2FiveBandEq.setPlaying(playing);
        if (nwv2BassWarnSpectrum != null) nwv2BassWarnSpectrum.setPlaying(playing);
        if (nwv2BassWarnSmart != null) nwv2BassWarnSmart.setPlaying(playing);
        if (nwv2BassLedStrip != null) nwv2BassLedStrip.setPlaying(playing);
        if (nwv2BassWarnEq != null) nwv2BassWarnEq.setPlaying(playing);
        if (nwv2LayersWave != null) nwv2LayersWave.setPlaying(playing);
        if (nwv2SpeakerMetricsView != null) nwv2SpeakerMetricsView.setPlaying(playing);

        if (amberRingDial != null) amberRingDial.setPlaying(playing);
        if (amberCurveGraph != null) amberCurveGraph.setPlaying(playing);
        if (magentaBigKnob != null) magentaBigKnob.setPlaying(playing);
        if (magentaVuGauge != null) magentaVuGauge.setPlaying(playing);
        if (magmaVuMeter != null) magmaVuMeter.setPlaying(playing);
        if (retroVinylView != null) retroVinylView.setPlaying(playing);
        if (retroDigitalMeter != null) retroDigitalMeter.setPlaying(playing);
        if (signalWarningLampsView != null) signalWarningLampsView.setPlaying(playing);
        if (headerEmblem3d != null) headerEmblem3d.setPlaying(playing);
        if (nwv2Emblem3d != null) nwv2Emblem3d.setPlaying(playing);
        if (!playing) {
            clearAmberIdleReadouts();
            if (magmaPeakBarL != null) magmaPeakBarL.setAlpha(0.28f);
            if (magmaPeakBarR != null) magmaPeakBarR.setAlpha(0.28f);
        }
        if (fourStagesHelper != null) fourStagesHelper.updatePlaying(playing);
        if (acousticStageHelper != null) acousticStageHelper.updatePlaying(playing);
    }

    public void setTargetVisualFps(int fps) {
        if (nwv2Waveform != null) nwv2Waveform.setTargetFps(fps);
        if (nwv2SpeakerMetricsView != null) nwv2SpeakerMetricsView.setTargetFps(fps);
        if (retroVinylView != null) retroVinylView.setTargetFps(fps);
        if (retroDigitalMeter != null) retroDigitalMeter.setTargetFps(fps);
    }

    public void setExternallyDriven60fps(boolean external) {
        if (nwv2Waveform != null) nwv2Waveform.setExternallyDriven60fps(external);
        if (nwv2VuL != null) nwv2VuL.setExternallyDriven60fps(external);
        if (nwv2VuR != null) nwv2VuR.setExternallyDriven60fps(external);
        if (nwv2VuMaster != null) nwv2VuMaster.setExternallyDriven60fps(external);
        if (nwv2VuBass != null) nwv2VuBass.setExternallyDriven60fps(external);
        if (nwv2BassWarnSpectrum != null) nwv2BassWarnSpectrum.setExternallyDriven60fps(external);
        if (nwv2BassWarnSmart != null) nwv2BassWarnSmart.setExternallyDriven60fps(external);
        if (nwv2BassLedStrip != null) nwv2BassLedStrip.setExternallyDriven60fps(external);
        if (nwv2BassWarnEq != null) nwv2BassWarnEq.setExternallyDriven60fps(external);
        if (nwv2SpeakerMetricsView != null) nwv2SpeakerMetricsView.setExternallyDriven60fps(external);
        if (amberRingDial != null) amberRingDial.setExternallyDriven60fps(external);
        if (amberCurveGraph != null) amberCurveGraph.setExternallyDriven60fps(external);
        if (magentaVuGauge != null) magentaVuGauge.setExternallyDriven60fps(external);
        if (magmaVuMeter != null) magmaVuMeter.setExternallyDriven60fps(external);
        if (retroVinylView != null) retroVinylView.setExternallyDriven60fps(external);
        if (retroDigitalMeter != null) retroDigitalMeter.setExternallyDriven60fps(external);
        if (signalWarningLampsView != null) signalWarningLampsView.setExternallyDriven60fps(external);
        if (nwv2SpectrumBars != null) nwv2SpectrumBars.setExternallyDriven60fps(external);
        if (nwv2FiveBandEq != null) nwv2FiveBandEq.setExternallyDriven60fps(external);
        if (nwv2DspWave != null) nwv2DspWave.setExternallyDriven60fps(external);
        if (nwv2LayersWave != null) nwv2LayersWave.setExternallyDriven60fps(external);
    }

    public void stepUnifiedRenderFrame(long nowMs) {
        if (signalWarningLampsView != null) {
            signalWarningLampsView.stepUnifiedRenderFrame();
        }
        if (currentMode == UiStyleMode.NEON_WAVE_V2) {
            if (nwv2Waveform != null) nwv2Waveform.stepUnifiedRenderFrame();
            if (nwv2VuL != null) nwv2VuL.stepUnifiedRenderFrame();
            if (nwv2VuR != null) nwv2VuR.stepUnifiedRenderFrame();
            if (nwv2VuMaster != null) nwv2VuMaster.stepUnifiedRenderFrame();
            if (nwv2VuBass != null) nwv2VuBass.stepUnifiedRenderFrame();
            if (nwv2BassWarnSpectrum != null) nwv2BassWarnSpectrum.stepUnifiedRenderFrame();
            if (nwv2BassWarnSmart != null) nwv2BassWarnSmart.stepUnifiedRenderFrame();
            if (nwv2BassLedStrip != null) nwv2BassLedStrip.stepUnifiedRenderFrame();
            if (nwv2BassWarnEq != null) nwv2BassWarnEq.stepUnifiedRenderFrame();
            if (nwv2SpectrumBars != null) nwv2SpectrumBars.stepUnifiedRenderFrame();
            if (nwv2FiveBandEq != null) nwv2FiveBandEq.stepUnifiedRenderFrame();
            if (nwv2DspWave != null) nwv2DspWave.stepUnifiedRenderFrame();
            if (nwv2LayersWave != null) nwv2LayersWave.stepUnifiedRenderFrame();
            if (nwv2SpeakerMetricsView != null && nwv2SpeakerMetricsView.getVisibility() == View.VISIBLE) {
                if (fxEngine != null) {
                    nwv2SpeakerMetricsView.setLiveSplDbfs50ms(fxEngine.getLatestSplDbfs50ms());
                }
                nwv2SpeakerMetricsView.stepUnifiedRenderFrame(nowMs);
            }
        } else if (currentMode == UiStyleMode.AMBER_EMBER) {
            if (amberRingDial != null) amberRingDial.stepUnifiedRenderFrame();
            if (amberCurveGraph != null) amberCurveGraph.stepUnifiedRenderFrame();
            if (nowMs - lastAmberOledUpdateMs >= 100L) {
                lastAmberOledUpdateMs = nowMs;
                refreshAmberOledTelemetry();
            }
        } else if (currentMode == UiStyleMode.MAGENTA_BIG_KNOB) {
            if (magentaVuGauge != null) magentaVuGauge.stepUnifiedRenderFrame();
        } else if (currentMode == UiStyleMode.MAGMA_TUBE_RACK) {
            if (magmaVuMeter != null) magmaVuMeter.stepUnifiedRenderFrame();
        } else if (currentMode == UiStyleMode.RETRO_VINYL) {
            if (retroVinylView != null) retroVinylView.stepUnifiedRenderFrame();
            if (retroDigitalMeter != null) retroDigitalMeter.stepUnifiedRenderFrame();
        }
    }

    public void updateSpectrum(float[] bars, float energy, float bassEnergy) {
        if (nwv2Waveform != null && currentMode == UiStyleMode.NEON_WAVE_V2) {
            nwv2Waveform.updateStereoWaveform(bars, energy, bassEnergy);
        }
        if (currentMode == UiStyleMode.AMBER_EMBER) {
            if (amberRingDial != null) amberRingDial.setBassEnergy(bassEnergy);
            if (amberCurveGraph != null) {
                amberCurveGraph.updateSpectrum(bars);
                if (fxEngine != null) amberCurveGraph.setEqBandsDb(fxEngine.getUiBandGainsDb());
            }
        } else if (currentMode == UiStyleMode.MAGENTA_BIG_KNOB) {
            if (magentaBigKnob != null) magentaBigKnob.setBassEnergy(bassEnergy);
        }
        if (fourStagesHelper != null) fourStagesHelper.updateSpectrum(currentMode, bars, energy, bassEnergy);
        if (acousticStageHelper != null) acousticStageHelper.updateSpectrum(currentMode, bars, energy, bassEnergy);
    }

    /**
     * Warning lamps fed from the single unified measurement source
     * (AudioSpectrumTapProcessor.SpectrumFrame, output-delay aligned):
     * left pill = true-peak hold dBTP, right pill = short RMS dBFS,
     * green آمن / yellow متوسط / red خطر, CLIP from real clipDetected only.
     */
    public void updateWarningLamps(float truePeakHoldDbtp, float rmsDbfsShort,
                                   boolean clipDetected, boolean signalActive,
                                   int bassType, float bassTypeIndex) {
        this.lastTruePeakDbtp = truePeakHoldDbtp;
        this.lastRmsDbfsShort = rmsDbfsShort;
        this.lastSignalActive = signalActive;
        this.lastBassTypeIndex = bassTypeIndex;
        if (signalWarningLampsView != null) {
            signalWarningLampsView.updateTruePeakLevels(
                    truePeakHoldDbtp, rmsDbfsShort, clipDetected, signalActive);
            signalWarningLampsView.updateBassType(
                    bassType, bassTypeIndex, bassType > 0);
        }
    }

    /** Limiter/Gain telemetry aligned to the audible output by MainActivity. */
    public void updateLimiterTelemetry(float grDb, float ceilingDb,
                                       float gainRequestedDb, float gainEffectiveDb,
                                       float gainHeldBackDb) {
        liveLimiterGrDb = grDb;
        liveLimiterCeilingDb = ceilingDb;
        liveGainRequestedDb = gainRequestedDb;
        liveGainEffectiveDb = gainEffectiveDb;
        liveGainHeldBackDb = gainHeldBackDb;
    }

    public void updateGlobalSignalTelemetry(
            float energy,
            float leftLevel,
            float rightLevel,
            float bassEnergy,
            float bassDb,
            float masterVuDb,
            boolean clipActive) {
        // Retro meter: each channel from its own VU travel; the numeric
        // readout is the true stereo-RMS VU (rmsDbfsShort + 18), never
        // max(L,R) copied as a fake master.
        if (retroDigitalMeter != null && currentMode == UiStyleMode.RETRO_VINYL) {
            retroDigitalMeter.setMetricsEstimated(
                    fxEngine != null && fxEngine.isLatestMetricsEstimated());
            retroDigitalMeter.updateDigitalTelemetry(
                    leftLevel, rightLevel, bassEnergy, masterVuDb, bassDb, clipActive);
        }
        if (currentMode == UiStyleMode.MAGENTA_BIG_KNOB) {
            if (magentaVuGauge != null) {
                magentaVuGauge.updateVuDb(masterVuDb, lastSignalActive && isPlayingState);
            }
            if (fxEngine != null && magentaBigKnob != null
                    && !magentaBigKnob.isDragging()
                    && SystemClock.uptimeMillis() - magentaKnobDragEndedAtMs >= 600L) {
                // 600 ms post-drag guard: the single release re-sync owns
                // the knob right after a drag; telemetry (and the
                // lastSyncedSysVolPct write) must not override it.
                int volPct = readSystemVolumePercent(); // authoritative; cached scale can lag
                if (Math.abs(volPct - lastSyncedSysVolPct) >= 3) {
                    lastSyncedSysVolPct = volPct;
                    magentaKnobPrevPercent = volPct;
                    magentaBigKnob.setPercent(volPct);
                }
            }
        } else if (currentMode == UiStyleMode.MAGMA_TUBE_RACK) {
            boolean active = lastSignalActive && isPlayingState;
            if (magmaVuMeter != null) {
                magmaVuMeter.updateVuDb(masterVuDb, active);
            }
            float normL = active ? Math.max(0.28f, Math.min(1f, leftLevel * 1.15f)) : 0.25f;
            float normR = active ? Math.max(0.28f, Math.min(1f, rightLevel * 1.15f)) : 0.25f;
            if (clipActive) { normL = 1f; normR = 1f; }
            if (magmaPeakBarL != null) magmaPeakBarL.setAlpha(normL);
            if (magmaPeakBarR != null) magmaPeakBarR.setAlpha(normR);
            if (fxEngine != null && magmaKnobOut != null) {
                int volPct = readSystemVolumePercent(); // authoritative; cached scale can lag
                if (Math.abs(volPct - lastSyncedSysVolPct) >= 3) {
                    lastSyncedSysVolPct = volPct;
                    magmaKnobOut.setPercent(volPct);
                    magmaKnobOut.setValueTextOverride(volPct + "%");
                }
            }
        }
        if (headerEmblem3d != null && currentMode != UiStyleMode.NEON_WAVE_V2) {
            headerEmblem3d.setBassEnergy(bassEnergy);
        }
        if (fourStagesHelper != null) {
            fourStagesHelper.updateTelemetry(
                    currentMode, energy, bassEnergy, masterVuDb,
                    lastRmsDbfsShort, lastSignalActive, liveLimiterGrDb);
        }
        if (acousticStageHelper != null) {
            acousticStageHelper.updateStereoTelemetry(
                    currentMode, leftLevel, rightLevel, energy, bassEnergy, lastSignalActive);
        }
    }

    public void updateNeonWaveV2FullTelemetry(
            @Nullable float[] bars,
            float energy,
            float leftLevel,
            float rightLevel,
            float bassEnergy,
            int bassPercent,
            float bassDb,
            float volumeScale,
            boolean realClip,
            @Nullable String deviceKey,
            float compReductionDb,
            float leftVuDb,
            float rightVuDb,
            float masterVuDb,
            float leftVuPeakHoldDb,
            float rightVuPeakHoldDb,
            boolean signalActive) {
        if (currentMode != UiStyleMode.NEON_WAVE_V2) return;
        lastBassPercent = bassPercent;
        lastBassDb = bassDb;
        lastVolumeScale = volumeScale;

        // VU ballistics/calibration already unified in the tap; signalActive
        // is the real digital signal (pre-volume), not the volume knob.
        if (nwv2Emblem3d != null) nwv2Emblem3d.setBassEnergy(bassEnergy);
        boolean metricsEst = fxEngine != null && fxEngine.isLatestMetricsEstimated();
        if (nwv2VuL != null) { nwv2VuL.setMetricsEstimated(metricsEst); nwv2VuL.updateVuMetrics(leftVuDb, leftVuPeakHoldDb, realClip, signalActive); }
        if (nwv2VuR != null) { nwv2VuR.setMetricsEstimated(metricsEst); nwv2VuR.updateVuMetrics(rightVuDb, rightVuPeakHoldDb, realClip, signalActive); }
        if (nwv2VuMaster != null) { nwv2VuMaster.setMetricsEstimated(metricsEst); nwv2VuMaster.updateVuMetrics(masterVuDb, realClip, signalActive); }
        if (nwv2VuBass != null) { nwv2VuBass.setMetricsEstimated(metricsEst); nwv2VuBass.updateVuMetrics(bassDb, realClip, signalActive); }
        if (nwv2BassWarnSpectrum != null) nwv2BassWarnSpectrum.setMetricsEstimated(metricsEst);
        if (nwv2BassWarnSmart != null) nwv2BassWarnSmart.setMetricsEstimated(metricsEst);
        if (nwv2BassLedStrip != null) nwv2BassLedStrip.setMetricsEstimated(metricsEst);
        if (nwv2BassWarnEq != null) nwv2BassWarnEq.setMetricsEstimated(metricsEst);

        if (nwv2VuSessionInfo != null && fxEngine != null) {
            int sr = fxEngine.getLatestSampleRateHz();
            int bd = fxEngine.getLatestBitDepth();
            // Rebuild only when a displayed tenth actually changes (no
            // per-frame String.format allocation at 60 fps).
            long key = sr * 100000000L + bd * 1000000L
                    + (fxEngine.isLatestMetricsEstimated() ? 1L << 40 : 0L)
                    + Math.round(liveLimiterGrDb * 10f) * 10000L
                    + Math.round((liveLimiterCeilingDb + 30f) * 10f) * 100L
                    + Math.round((liveGainRequestedDb + 30f) * 10f);
            key = key * 10000L + Math.round((liveGainEffectiveDb + 30f) * 10f) * 100L
                    + Math.round(liveGainHeldBackDb * 10f);
            if (key != lastVuSessionKey) {
                lastVuSessionKey = key;
                // sr/bd are the decoded PCM format at the tap, not the
                // source file's stored rate/depth: label PCM, "--" unknown.
                String khz = sr <= 0 ? "--kHz"
                        : (sr % 1000 == 0)
                        ? String.format(Locale.US, "%dkHz", sr / 1000)
                        : String.format(Locale.US, "%.1fkHz", sr / 1000f);
                String bdStr = bd > 0 ? bd + "bit" : "--bit";
                // GR Σ = summed protection reduction (sub + broadband),
                // not limiter-only and not the output level drop.
                lastVuSessionText = String.format(Locale.US,
                        fxEngine.isLatestMetricsEstimated()
                                ? "NEONWAVE • PCM %s / %s • GR Σ %.1fdB • CEIL %.1fdBTP • GAIN %+.1f→%+.1fdB (held %.1f) • VU/BASS EST"
                                : "NEONWAVE • PCM %s / %s • GR Σ %.1fdB • CEIL %.1fdBTP • GAIN %+.1f→%+.1fdB (held %.1f)",
                        khz, bdStr, liveLimiterGrDb, liveLimiterCeilingDb,
                        liveGainRequestedDb, liveGainEffectiveDb, liveGainHeldBackDb);
                nwv2VuSessionInfo.setText(lastVuSessionText);
            }
        }

        int volPct = Math.max(0, Math.min(100, Math.round(volumeScale * 100f)));
        if (nwv2KnobMasterVol != null && Math.abs(volPct - lastSyncedSysVolPct) >= 3) {
            lastSyncedSysVolPct = volPct;
            nwv2KnobMasterVol.setPercent(volPct);
        }

        if (nwv2SpectrumBars != null) nwv2SpectrumBars.updateSpectrum(bars, energy);
        if (nwv2DspWave != null) nwv2DspWave.updateTelemetry(energy, bassEnergy);

        if (nwv2FiveBandEq != null) nwv2FiveBandEq.updateLiveSpectrumBars(bars);
        if (nwv2BassWarnSpectrum != null) {
            nwv2BassWarnSpectrum.updateBassTelemetry(bassPercent, bassDb, volumeScale, realClip, deviceKey);
        }
        if (nwv2BassWarnSmart != null) {
            nwv2BassWarnSmart.updateBassTelemetry(bassPercent, bassDb, volumeScale, realClip, deviceKey);
        }
        if (nwv2BassLedStrip != null) {
            nwv2BassLedStrip.updateBassTelemetry(bassPercent, bassDb, volumeScale, realClip, deviceKey);
        }
        if (nwv2BassWarnEq != null) {
            nwv2BassWarnEq.updateBassTelemetry(bassPercent, bassDb, volumeScale, realClip, deviceKey);
        }
        if (nwv2LayersWave != null) nwv2LayersWave.updateTelemetry(energy, bassEnergy);
        if (nwv2SpeakerMetricsView != null && fxEngine != null
                && nwv2SpeakerMetricsView.getVisibility() == View.VISIBLE
                && nwv2SpeakerMetricsView.isShown()) {
            fxEngine.computeSpeakerFrequencyResponseCurve(nwv2SpeakerResponseCurve);
            nwv2SpeakerMetricsView.setHearingDosePercentEst(fxEngine.getHearingDosePercent());
            nwv2SpeakerMetricsView.setLiveSplDbfs50ms(fxEngine.getLatestSplDbfs50ms());
            nwv2SpeakerMetricsView.updateMetrics(
                    fxEngine.getLiveSubBassPeakDb(),
                    fxEngine.getAutoGainRms(),
                    leftVuDb,
                    rightVuDb,
                    volumeScale,
                    deviceKey,
                    bars,
                    nwv2SpeakerResponseCurve);
        }
    }

    public void updateNeonWaveV2SpeakerMetrics(@Nullable float[] bars, @Nullable float[] responseCurve) {
        if (nwv2SpeakerMetricsView == null || fxEngine == null) return;
        float[] curve = responseCurve;
        if (curve == null) {
            fxEngine.computeSpeakerFrequencyResponseCurve(nwv2SpeakerResponseCurve);
            curve = nwv2SpeakerResponseCurve;
        }
        nwv2SpeakerMetricsView.setHearingDosePercentEst(fxEngine.getHearingDosePercent());
        nwv2SpeakerMetricsView.setLiveSplDbfs50ms(fxEngine.getLatestSplDbfs50ms());
        nwv2SpeakerMetricsView.updateMetrics(
                fxEngine.getLiveSubBassPeakDb(),
                fxEngine.getAutoGainRms(),
                fxEngine.getLatestLeftAvgDb(),
                fxEngine.getLatestRightAvgDb(),
                fxEngine.getLatestOutputVolumeScale(),
                fxEngine.getLiveHardwareOutputKey(),
                bars,
                curve);
    }

    public void updateNeonWaveV2OutputDevice(@Nullable String deviceKey,
                                             @Nullable String bluetoothBadgeText) {
        if (nwv2BassWarnSpectrum != null) nwv2BassWarnSpectrum.setBluetoothBadgeText(bluetoothBadgeText);
        if (nwv2BassWarnSmart != null) nwv2BassWarnSmart.setBluetoothBadgeText(bluetoothBadgeText);
        if (nwv2BassLedStrip != null) nwv2BassLedStrip.setBluetoothBadgeText(bluetoothBadgeText);
        if (nwv2BassWarnEq != null) nwv2BassWarnEq.setBluetoothBadgeText(bluetoothBadgeText);
        updateNeonWaveV2OutputDevice(deviceKey);
    }

    public void updateNeonWaveV2OutputDevice(@Nullable String deviceKey) {
        if (deviceKey == null || fxEngine == null) return;
        int pct = lastBassPercent;
        float db = lastBassDb;
        float vol = lastVolumeScale;
        boolean clip = fxEngine.isLatestRealClip();
        if (nwv2BassWarnSpectrum != null) nwv2BassWarnSpectrum.updateBassTelemetry(pct, db, vol, clip, deviceKey);
        if (nwv2BassWarnSmart != null) nwv2BassWarnSmart.updateBassTelemetry(pct, db, vol, clip, deviceKey);
        if (nwv2BassLedStrip != null) nwv2BassLedStrip.updateBassTelemetry(pct, db, vol, clip, deviceKey);
        if (nwv2BassWarnEq != null) nwv2BassWarnEq.updateBassTelemetry(pct, db, vol, clip, deviceKey);
    }

    public void updateNeonWaveV2Bpm(float bpm) {
        if (nwv2BtnBpmStudio != null) {
            int rounded = bpm > 10f ? Math.max(50, Math.min(220, Math.round(bpm))) : 0;
            if (rounded != lastDisplayedBpm) {
                lastDisplayedBpm = rounded;
                nwv2BtnBpmStudio.setText(rounded > 0 ? (rounded + " BPM") : "-- BPM");
            }
        }
    }

    public void updateNeonWaveV2DiscoBadge(boolean isDiscoClub) {
        if (nwv2BtnDiscoMode != null) {
            StudioLights.applyLitButton(nwv2BtnDiscoMode, isDiscoClub, 0xFFFF4FD8, 14f, 0xFF2B041D);
        }
        if (nwv2TextDisco != null) {
            nwv2TextDisco.setTextColor(isDiscoClub ? 0xFFFF4FD8 : 0xFFFFFFFF);
        }
    }

    public void syncNeonWaveV2FromEngine() {
        if (fxEngine == null) return;
        if (nwv2KnobGainL != null) {
            nwv2KnobGainL.setPercent(gainDbToPercent(fxEngine.getGainLDb()));
            nwv2KnobGainL.setValueTextOverride(formatGainDb(fxEngine.getGainLDb()));
        }
        int bassPct = Math.max(0, Math.min(100, fxEngine.getBassBoostPercent() / 2));
        if (nwv2KnobBass != null) {
            nwv2KnobBass.setPercent(bassPct);
            nwv2KnobBass.setValueTextOverride(fxEngine.getBassBoostPercent() + "%");
        }
        if (nwv2KnobBassSub != null) nwv2KnobBassSub.setPercent(bassPct);
        if (nwv2KnobClarity != null) {
            nwv2KnobClarity.setPercent(Math.max(0, Math.min(100, Math.round((fxEngine.getTrebleClarityDb() / 12f) * 100f))));
        }
        if (nwv2KnobPan != null) {
            nwv2KnobPan.setPercent(Math.max(0, Math.min(100, Math.round(50f + fxEngine.getBalancePercent() * 0.5f))));
        }
        if (nwv2KnobWidth != null) {
            nwv2KnobWidth.setPercent(Math.max(0, Math.min(100, fxEngine.getStereoWidthPercent() / 2)));
        }
        if (nwv2KnobLoud != null) {
            nwv2KnobLoud.setPercent(Math.max(0, Math.min(100, fxEngine.getLoudnessPercent())));
        }
        if (nwv2KnobMasterVol != null) {
            int vol = readSystemVolumePercent();
            lastSyncedSysVolPct = vol;
            nwv2KnobMasterVol.setPercent(vol);
        }
        if (nwv2KnobMasterLimiter != null) {
            int limPct = Math.max(0, Math.min(100, Math.round((-fxEngine.getLimiterCeilingDb() / 12f) * 100f)));
            nwv2KnobMasterLimiter.setPercent(limPct);
        }
        if (nwv2KnobMasterComp != null) {
            int compPct = Math.max(0, Math.min(100, Math.round(((fxEngine.getCompressorRatio() - 1f) / 7f) * 100f)));
            nwv2KnobMasterComp.setPercent(compPct);
        }
        if (nwv2KnobBassPunch != null) {
            int punchPct = Math.max(0, Math.min(100, Math.round((fxEngine.getPurificationBassBoostDb() / 12f) * 100f)));
            nwv2KnobBassPunch.setPercent(punchPct);
        }
        if (nwv2KnobBassDrive != null) {
            nwv2KnobBassDrive.setPercent(fxEngine.isTubeEnabled() ? Math.max(0, Math.min(100, fxEngine.getTubeDrivePercent())) : 0);
        }

        // Knob pilot lamps follow the real DSP state, never decoration.
        if (nwv2KnobGainL != null) nwv2KnobGainL.setLampActive(!fxEngine.isMasterBypass());
        if (nwv2KnobBass != null) nwv2KnobBass.setLampActive(fxEngine.isEqEnabled());
        if (nwv2KnobBassSub != null) nwv2KnobBassSub.setLampActive(fxEngine.isEqEnabled());
        if (nwv2KnobClarity != null) nwv2KnobClarity.setLampActive(fxEngine.isEqEnabled());
        if (nwv2KnobPan != null) nwv2KnobPan.setLampActive(fxEngine.getBalancePercent() != 0);
        if (nwv2KnobWidth != null) nwv2KnobWidth.setLampActive(fxEngine.getStereoWidthPercent() != 100);
        if (nwv2KnobLoud != null) nwv2KnobLoud.setLampActive(fxEngine.getLoudnessPercent() > 0);
        if (nwv2KnobMasterVol != null) nwv2KnobMasterVol.setLampActive(readSystemVolumePercent() > 0);
        if (nwv2KnobMasterLimiter != null) nwv2KnobMasterLimiter.setLampActive(true);
        if (nwv2KnobMasterComp != null) nwv2KnobMasterComp.setLampActive(fxEngine.getCompressorRatio() > 1.01f);
        if (nwv2KnobBassPunch != null) nwv2KnobBassPunch.setLampActive(fxEngine.getPurificationBassBoostDb() > 0f);
        if (nwv2KnobBassDrive != null) nwv2KnobBassDrive.setLampActive(fxEngine.isTubeEnabled());

        int qm = fxEngine.getActiveQuickMode();
        if (nwv2BtnQuickMode != null) {
            if (qm == AudioFxEngine.QUICK_CLEAN_4K) {
                nwv2BtnQuickMode.setText(R.string.nwv2_quick_clean);
                StudioLights.applyLitButton(nwv2BtnQuickMode, true, 0xFF35E0FF, 12f, 0xFF04222B);
            } else if (qm == AudioFxEngine.QUICK_BASS_PRO) {
                nwv2BtnQuickMode.setText(R.string.nwv2_quick_bass);
                StudioLights.applyLitButton(nwv2BtnQuickMode, true, 0xFFFF4FD8, 12f, 0xFF2B041D);
            } else if (qm == AudioFxEngine.QUICK_CLUB) {
                nwv2BtnQuickMode.setText(R.string.nwv2_quick_club);
                StudioLights.applyLitButton(nwv2BtnQuickMode, true, 0xFFFF4FD8, 12f, 0xFF2B041D);
            } else {
                nwv2BtnQuickMode.setText(R.string.nwv2_quick_flat);
                StudioLights.applyLitButton(nwv2BtnQuickMode, false, 0xFF35E0FF, 12f, 0xFF04222B);
            }
        }

        boolean bypassed = fxEngine.isMasterBypass();
        if (nwv2BadgeDspLive != null) {
            nwv2BadgeDspLive.setText(bypassed ? R.string.nwv2_dsp_bypassed : R.string.nwv2_dsp_live);
            StudioLights.applyLitButton(nwv2BadgeDspLive, true,
                    bypassed ? 0xFFFF4FD8 : 0xFF4CFF8A, 12f,
                    bypassed ? 0xFF2B041D : 0xFF062B12);
        }
        if (nwv2DspWave != null) nwv2DspWave.setBypassed(bypassed);
        if (nwv2BtnSnapAb != null) {
            nwv2BtnSnapAb.setText(fxEngine.getActiveSnapshotSlot() == 0 ? "SNAP A" : "SNAP B");
        }
        boolean smartActive = fxEngine.isEqEnabled() && !bypassed;
        if (nwv2SmartAudioCard != null) {
            nwv2SmartAudioCard.setBackgroundResource(smartActive
                    ? R.drawable.bg_nwv2_glass_card_green : R.drawable.bg_nwv2_glass_card_purple);
            if (nwv2SmartAudioCard.getBackground() != null) {
                Drawable smartBg = nwv2SmartAudioCard.getBackground().mutate();
                if (smartBg != nwv2SmartAudioCard.getBackground()) {
                    nwv2SmartAudioCard.setBackground(smartBg);
                }
                smartBg.setAlpha(DynamicThemeRenderer.panelAlpha(activity));
            }
        }
        if (nwv2SmartActiveDot != null) {
            nwv2SmartActiveDot.setAlpha(smartActive ? 1.0f : 0.30f);
        }
        if (nwv2SmartActiveText != null) {
            nwv2SmartActiveText.setText(smartActive ? R.string.nwv2_active : R.string.nwv2_off);
            nwv2SmartActiveText.setTextColor(smartActive ? 0xFF4CFF8A : 0xFF9AA4B2);
        }
        if (nwv2FiveBandEq != null) {
            nwv2FiveBandEq.setFiveBandFadersDb(fxEngine.getFiveBandFadersDb());
        }
        if (nwv2TextCompRatio != null) {
            nwv2TextCompRatio.setText(String.format(Locale.US, "%.1f:1", fxEngine.getCompressorRatio()));
        }
        if (nwv2BtnPresetCycle != null) {
            EqPreset p = fxEngine.getCurrentPreset();
            String name = p != null ? activity.getString(p.getTitleRes()) : "Custom";
            nwv2BtnPresetCycle.setText(name + " ▾");
        }
        if (nwv2EqualizerView != null) {
            nwv2EqualizerView.setEqEnabled(fxEngine.isEqEnabled());
            nwv2EqualizerView.setBandsDb(fxEngine.getUiBandGainsDb());
        }
    }

    public void updateProgress(long positionMs, long durationMs) {
        if (currentMode.usesHeroPlayerStage()) return;

        int pos = (int) positionMs;
        int max = (int) durationMs;
        long posSec = positionMs / 1000L;
        long durSec = durationMs > 0 ? (durationMs / 1000L) : -1L;

        boolean updateMax = durationMs > 0 && durationMs != lastProgressDurMs;
        String durStr = (durSec >= 0 && durSec != lastProgressDurSec)
                ? TimeFormatter.formatDuration(durationMs) : null;
        String posStr = posSec != lastProgressPosSec
                ? TimeFormatter.formatDuration(positionMs) : null;

        if (updateMax) lastProgressDurMs = durationMs;
        if (durStr != null) lastProgressDurSec = durSec;
        if (posStr != null) lastProgressPosSec = posSec;

        if (currentMode == UiStyleMode.NEON_WAVE_V2) {
            updateSeekPair(nwv2SeekBar, nwv2CurrentTime, nwv2TotalTime, pos, max, updateMax, posStr, durStr);
        } else if (currentMode == UiStyleMode.AMBER_EMBER) {
            updateSeekPair(amberSeekBar, amberElapsedTime, null, pos, max, updateMax, posStr, null);
            if (amberRingDial != null && durationMs > 0) {
                amberRingDial.setProgressFraction(Math.max(0f, Math.min(1f, (float) positionMs / (float) durationMs)));
            }
            if (amberRemainingTime != null && durationMs > 0) {
                long remMs = Math.max(0L, durationMs - positionMs);
                long remSec = remMs / 1000L;
                if (remSec != lastProgressRemSec) {
                    lastProgressRemSec = remSec;
                    amberRemainingTime.setText("-" + TimeFormatter.formatDuration(remMs));
                }
            }
        } else if (currentMode == UiStyleMode.MAGENTA_BIG_KNOB) {
            updateSeekPair(magentaSeekBar, magentaCurrentTime, magentaTotalTime, pos, max, updateMax, posStr, durStr);
        } else if (currentMode == UiStyleMode.MAGMA_TUBE_RACK) {
            updateSeekPair(magmaSeekBar, magmaCurrentTime, magmaTotalTime, pos, max, updateMax, posStr, durStr);
        } else if (currentMode == UiStyleMode.RETRO_VINYL) {
            updateSeekPair(retroSeekBar, retroCurrentTime, retroTotalTime, pos, max, updateMax, posStr, durStr);
        } else if (currentMode == UiStyleMode.LIQUID_GLASS) {
            updateSeekPair(liquidSeekBar, liquidCurrentTime, liquidTotalTime, pos, max, updateMax, posStr, durStr);
        }
        if (fourStagesHelper != null) {
            fourStagesHelper.updateProgress(currentMode, pos, max, updateMax, posStr, durStr);
        }
        if (acousticStageHelper != null) {
            acousticStageHelper.updateProgress(currentMode, pos, max, updateMax, posStr, durStr);
        }
    }

    public void updateFavoriteUi(boolean isFavorite) {
        int res = isFavorite ? R.drawable.ic_heart_filled : R.drawable.ic_heart_outline;
        if (nwv2BtnFavorite != null) {
            nwv2BtnFavorite.setImageResource(res);
            nwv2BtnFavorite.setColorFilter(isFavorite ? 0xFFFF4FD8 : 0xFF9AA4B2);
        }
        if (amberBtnFavorite != null) {
            amberBtnFavorite.setImageResource(res);
            amberBtnFavorite.setColorFilter(isFavorite ? 0xFFFF6A1A : 0xFF9AA0AA);
        }
        if (magentaBtnFavorite != null) {
            magentaBtnFavorite.setImageResource(res);
            magentaBtnFavorite.setColorFilter(isFavorite ? 0xFFFF66F4 : 0xFFC59EC5);
        }
        if (magmaBtnFavorite != null) {
            magmaBtnFavorite.setImageResource(res);
            magmaBtnFavorite.setColorFilter(isFavorite ? 0xFFD92B2B : 0xFF9AA6B8);
        }
        if (retroBtnFavorite != null) retroBtnFavorite.setImageResource(res);
        if (liquidBtnFavorite != null) liquidBtnFavorite.setImageResource(res);
    }

    public void updateAbLoopUi(long loopStartMs, long loopEndMs) {
        String text = (loopStartMs >= 0L && loopEndMs > loopStartMs)
                ? "A⇄B"
                : (loopStartMs >= 0L ? "A:" + TimeFormatter.formatDuration(loopStartMs) : null);
        if (nwv2BtnAbLoop != null) {
            if (text != null) {
                nwv2BtnAbLoop.setText(text);
                StudioLights.applyLitButton(nwv2BtnAbLoop, true, 0xFFFF4FD8, 12f, 0xFF2B041D);
            } else {
                nwv2BtnAbLoop.setText(R.string.badge_ab_loop);
                StudioLights.applyLitButton(nwv2BtnAbLoop, false, 0xFFFF4FD8, 12f, 0xFF2B041D);
            }
        }
    }

    public void updateShuffleAndRepeatUi(boolean shuffleOn, int repeatMode) {
        if (nwv2BtnShuffle != null) {
            nwv2BtnShuffle.setColorFilter(shuffleOn ? 0xFF35E0FF : 0xFF9AA4B2);
        }
        if (amberBtnShuffle != null) {
            amberBtnShuffle.setColorFilter(shuffleOn ? 0xFFFF6A1A : 0xFF9AA0AA);
        }
        if (magentaBtnShuffle != null) {
            magentaBtnShuffle.setColorFilter(shuffleOn ? 0xFFFF66F4 : 0xFFB89BB8);
        }
        if (magmaBtnShuffle != null) {
            magmaBtnShuffle.setColorFilter(shuffleOn ? 0xFFFFB347 : 0xFF9AA6B8);
        }
        if (retroBtnShuffle != null) {
            retroBtnShuffle.setColorFilter(shuffleOn ? 0xFFC25216 : 0xFF8C6B4B);
        }
        if (liquidBtnShuffle != null) {
            liquidBtnShuffle.setColorFilter(shuffleOn ? 0xFF7C3AED : 0xFF475569);
        }

        int repeatIcon = repeatMode == Player.REPEAT_MODE_ONE ? R.drawable.ic_repeat_one : R.drawable.ic_repeat;
        boolean repeatActive = repeatMode != Player.REPEAT_MODE_OFF;
        boolean iconChanged = repeatIcon != lastRepeatIconRes;
        lastRepeatIconRes = repeatIcon;

        if (nwv2BtnRepeat != null) {
            if (iconChanged) nwv2BtnRepeat.setImageResource(repeatIcon);
            nwv2BtnRepeat.setColorFilter(repeatActive
                    ? (repeatMode == Player.REPEAT_MODE_ONE ? 0xFFFF4FD8 : 0xFF35E0FF)
                    : 0xFF9AA4B2);
        }
        if (amberBtnRepeat != null) {
            if (iconChanged) amberBtnRepeat.setImageResource(repeatIcon);
            amberBtnRepeat.setColorFilter(repeatActive ? 0xFFFFB02E : 0xFF9AA0AA);
        }
        if (magentaBtnRepeat != null) {
            if (iconChanged) magentaBtnRepeat.setImageResource(repeatIcon);
            magentaBtnRepeat.setColorFilter(repeatActive ? 0xFFFF66F4 : 0xFFB89BB8);
        }
        if (magmaBtnRepeat != null) {
            if (iconChanged) magmaBtnRepeat.setImageResource(repeatIcon);
            magmaBtnRepeat.setColorFilter(repeatActive ? 0xFFFFB347 : 0xFF9AA6B8);
        }
        if (retroBtnRepeat != null) {
            if (iconChanged) retroBtnRepeat.setImageResource(repeatIcon);
            retroBtnRepeat.setColorFilter(repeatActive ? 0xFFC25216 : 0xFF8C6B4B);
        }
        if (liquidBtnRepeat != null) {
            if (iconChanged) liquidBtnRepeat.setImageResource(repeatIcon);
            liquidBtnRepeat.setColorFilter(repeatActive ? 0xFF7C3AED : 0xFF475569);
        }
        if (fourStagesHelper != null) fourStagesHelper.updateShuffleAndRepeat(shuffleOn, repeatMode);
        if (acousticStageHelper != null) acousticStageHelper.updateShuffleAndRepeat(shuffleOn, repeatMode);
    }

    public void syncRetroKnobsFromSystemAndFx() {
        if (retroKnobVolume != null) {
            retroKnobVolume.setPercent(readSystemVolumePercent());
            retroKnobVolume.setLampActive(readSystemVolumePercent() > 0);
        }
        if (retroKnobBass != null) retroKnobBass.setLampActive(fxEngine.isEqEnabled());
        if (retroKnobTreble != null) retroKnobTreble.setLampActive(fxEngine.isEqEnabled());
        if (retroKnobBass != null) {
            retroKnobBass.setPercent(Math.max(0, Math.min(100, fxEngine.getBassBoostPercent() / 2)));
            retroKnobBass.setValueTextOverride(fxEngine.getBassBoostPercent() + "%");
        }
        if (retroKnobTreble != null) retroKnobTreble.setPercent(readTreblePercentFromEq());
    }

    public void syncHardwareStageKnobs() {
        syncAmberEmberFromEngine();
        syncMagentaDeckFromEngine();
        syncMagmaRackFromEngine();
        if (fourStagesHelper != null) fourStagesHelper.syncAll();
        if (acousticStageHelper != null) acousticStageHelper.syncAll();
    }

    private void clearAmberIdleReadouts() {
        lastAmberHzKey = lastAmberDbfsKey = lastAmberTpKey = lastAmberGrKey
                = lastAmberBtiKey = lastAmberBassKey = lastAmberSplKey = Integer.MIN_VALUE;
        if (amberStatusHz != null) amberStatusHz.setText("-- Hz");
        if (amberStatusDbfs != null) amberStatusDbfs.setText("-- dB");
        if (amberMetricTp != null) amberMetricTp.setText("-- dBTP");
        if (amberMetricGr != null) amberMetricGr.setText("-- dB");
        if (amberMetricBti != null) amberMetricBti.setText("--");
        if (amberReadoutBass != null) amberReadoutBass.setText("--");
        if (amberReadoutSpl != null) amberReadoutSpl.setText("--");
    }

    private void refreshAmberOledTelemetry() {
        if (fxEngine == null || !isPlayingState || !lastSignalActive) {
            clearAmberIdleReadouts();
            return;
        }
        float hz = fxEngine.getLatestDominantFreqHz();
        int hzKey = hz > 15f ? Math.round(hz) : -1;
        if (amberStatusHz != null && hzKey != lastAmberHzKey) {
            lastAmberHzKey = hzKey;
            amberStatusHz.setText(hzKey >= 0
                    ? String.format(Locale.US, "%d Hz", hzKey) : "-- Hz");
        }
        int dbfsKey = Math.round(lastRmsDbfsShort * 10f);
        if (amberStatusDbfs != null && dbfsKey != lastAmberDbfsKey) {
            lastAmberDbfsKey = dbfsKey;
            amberStatusDbfs.setText(String.format(Locale.US, "%.1f dB", dbfsKey / 10f));
        }
        int tpKey = Math.round(lastTruePeakDbtp * 10f);
        if (amberMetricTp != null && tpKey != lastAmberTpKey) {
            lastAmberTpKey = tpKey;
            amberMetricTp.setText(String.format(Locale.US, "%.1f dBTP", tpKey / 10f));
        }
        int grKey = Math.round(liveLimiterGrDb * 10f);
        if (amberMetricGr != null && grKey != lastAmberGrKey) {
            lastAmberGrKey = grKey;
            amberMetricGr.setText(String.format(Locale.US, "%.1f dB", grKey / 10f));
        }
        int btiKey = Math.round(lastBassTypeIndex * 100f);
        if (amberMetricBti != null && btiKey != lastAmberBtiKey) {
            lastAmberBtiKey = btiKey;
            amberMetricBti.setText(String.format(Locale.US, "%.2f", btiKey / 100f));
        }
        if (amberReadoutBass != null) {
            int bp = Math.max(0, Math.min(100, fxEngine.getLatestBassPowerPercent()));
            boolean bassEst = fxEngine.isLatestMetricsEstimated();
            int bassKey = bp + (bassEst ? 1000 : 0);
            if (bassKey != lastAmberBassKey) {
                lastAmberBassKey = bassKey;
                amberReadoutBass.setText(bassEst ? bp + " EST" : String.valueOf(bp));
            }
        }
        if (amberReadoutSpl != null) {
            // Same declared estimate as the OUTPUT lamp / SpeakerMetrics:
            // SPL_EST = 105 + rmsDbfs + volumeDb + calibDb, where 105 dB is
            // the reference at 0 dBFS RMS, volumeDb is the real route
            // attenuation and calibDb the user's SPL calibration offset.
            // (Was rms + 96, which disagreed with every other readout.)
            float rmsDbfs = fxEngine.getLatestSplDbfs50ms();
            refreshAmberSplCache();
            if (amberSplMuted || Float.isNaN(amberSplVolumeDb)) {
                if (lastAmberSplKey != -1) {
                    lastAmberSplKey = -1;
                    amberReadoutSpl.setText("--");
                }
            } else {
                float splEst = 105f + rmsDbfs + amberSplVolumeDb + amberSplCalibDb;
                int splRounded = Math.max(0, Math.min(125, Math.round(splEst)));
                if (splRounded != lastAmberSplKey) {
                    lastAmberSplKey = splRounded;
                    amberReadoutSpl.setText(String.valueOf(splRounded));
                }
            }
        }
    }

    /** Caches route volume dB + SPL calibration for the Amber SPL readout. */
    private void refreshAmberSplCache() {
        long now = SystemClock.uptimeMillis();
        if (amberSplCacheAtMs != 0L && now - amberSplCacheAtMs < 500L) return;
        amberSplCacheAtMs = now;
        amberSplVolumeDb = Float.NaN;
        amberSplMuted = false;
        try {
            float calib = activity.getSharedPreferences(
                    "neon_pro_hearing_safety", Context.MODE_PRIVATE)
                    .getFloat("spl_calibration_offset_db", 0f);
            amberSplCalibDb = Float.isFinite(calib)
                    ? Math.max(-30f, Math.min(30f, calib)) : 0f;
        } catch (Throwable ignored) {
            amberSplCalibDb = 0f;
        }
        try {
            AudioManager am = (AudioManager) activity.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return;
            int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            int cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
            if (max <= 0) return;
            if (cur <= 0) {
                amberSplMuted = true;
                return;
            }
            if (Build.VERSION.SDK_INT >= 28) {
                int deviceType = AudioDeviceInfo.TYPE_BUILTIN_SPEAKER;
                for (AudioDeviceInfo dev : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                    int t = dev.getType();
                    if (t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                            || t == AudioDeviceInfo.TYPE_BLE_HEADSET
                            || t == AudioDeviceInfo.TYPE_BLE_SPEAKER) {
                        deviceType = t;
                        break;
                    }
                    if (t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                            || t == AudioDeviceInfo.TYPE_WIRED_HEADSET
                            || t == AudioDeviceInfo.TYPE_USB_HEADSET) {
                        deviceType = t;
                    }
                }
                float db = am.getStreamVolumeDb(AudioManager.STREAM_MUSIC, cur, deviceType);
                if (Float.isFinite(db) && db <= 0.5f && db >= -80f) {
                    amberSplVolumeDb = db;
                }
            }
            if (Float.isNaN(amberSplVolumeDb)) {
                // Labelled-estimate fallback (API < 28 / unknown route):
                // linear index-ratio attenuation, same as the OUTPUT lamp.
                amberSplVolumeDb = (float) (20.0 * Math.log10((double) cur / max));
            }
        } catch (Throwable ignored) {
            amberSplVolumeDb = Float.NaN;
        }
    }

    private void syncAmberEmberFromEngine() {
        if (fxEngine == null) return;
        if (amberKnobGain != null) {
            float db = fxEngine.getGainLDb();
            amberKnobGain.setPercent(gainDbToPercent(db));
            amberKnobGain.setValueTextOverride(formatGainDb(db));
        }
        if (amberKnobComp != null) {
            float r = fxEngine.getCompressorRatio();
            amberKnobComp.setPercent(Math.max(0, Math.min(100, Math.round(((r - 1f) / 7f) * 100f))));
            amberKnobComp.setValueTextOverride(String.format(Locale.US, "%.1f:1", r));
        }
        if (amberKnobHpf != null) {
            int hz = fxEngine.getHpfHz();
            amberKnobHpf.setPercent(Math.max(0, Math.min(100, Math.round(((hz - 20f) / 230f) * 100f))));
            amberKnobHpf.setValueTextOverride(hz + "Hz");
        }
        if (amberKnobWidth != null) {
            int wPct = fxEngine.getStereoWidthPercent();
            amberKnobWidth.setPercent(Math.max(0, Math.min(100, wPct / 2)));
            amberKnobWidth.setValueTextOverride(wPct + "%");
        }
        if (amberFaderSub != null) amberFaderSub.setPercent(fxEngine.getSubHarmonicPercent());
        if (amberFaderAir != null) amberFaderAir.setPercent(fxEngine.getAmbientClarityPercent());
        if (amberFaderOut != null) amberFaderOut.setPercent(readSystemVolumePercent());
        // Knob/fader pilot lamps follow the real DSP state.
        if (amberKnobGain != null) amberKnobGain.setLampActive(!fxEngine.isMasterBypass());
        if (amberKnobComp != null) amberKnobComp.setLampActive(fxEngine.getCompressorRatio() > 1.01f);
        if (amberKnobHpf != null) amberKnobHpf.setLampActive(fxEngine.getHpfHz() > 20);
        if (amberKnobWidth != null) amberKnobWidth.setLampActive(fxEngine.getStereoWidthPercent() != 100);
        if (amberFaderSub != null) amberFaderSub.setLampActive(fxEngine.getSubHarmonicPercent() > 0);
        if (amberFaderAir != null) amberFaderAir.setLampActive(fxEngine.getAmbientClarityPercent() > 0);
        if (amberFaderOut != null) amberFaderOut.setLampActive(readSystemVolumePercent() > 0);
        if (amberBtnDspToggle != null) {
            boolean bypassed = fxEngine.isMasterBypass();
            amberBtnDspToggle.setText(bypassed ? "BYPASS" : "DSP ON");
            StudioLights.applyLitButton(amberBtnDspToggle, !bypassed, 0xFFFF8A1F, 10f, 0xFF1A0A00);
        }
        if (amberCurveGraph != null) amberCurveGraph.setEqBandsDb(fxEngine.getUiBandGainsDb());
    }

    private void syncMagentaDeckFromEngine() {
        if (fxEngine == null) return;
        int vol = readSystemVolumePercent();
        lastSyncedSysVolPct = vol;
        magentaKnobPrevPercent = vol;
        if (magentaBigKnob != null) magentaBigKnob.setPercent(vol);
        if (magentaKnobGain != null) {
            float db = fxEngine.getGainLDb();
            magentaKnobGain.setPercent(gainDbToPercent(db));
            magentaKnobGain.setValueTextOverride(formatGainDb(db));
        }
        if (magentaKnobBass != null) {
            int bp = fxEngine.getBassBoostPercent();
            magentaKnobBass.setPercent(Math.max(0, Math.min(100, bp / 2)));
            magentaKnobBass.setValueTextOverride(bp + "%");
        }
        if (magentaKnobAir != null) {
            magentaKnobAir.setPercent(Math.max(0, Math.min(100, Math.round((fxEngine.getTrebleClarityDb() / 12f) * 100f))));
        }
        if (magentaKnobPan != null) {
            magentaKnobPan.setPercent(Math.max(0, Math.min(100, Math.round(50f + fxEngine.getBalancePercent() * 0.5f))));
        }
        if (magentaKnobWidth != null) {
            magentaKnobWidth.setPercent(Math.max(0, Math.min(100, fxEngine.getStereoWidthPercent() / 2)));
        }
        if (magentaKnobTube != null) {
            magentaKnobTube.setPercent(fxEngine.isTubeEnabled() ? fxEngine.getTubeDrivePercent() : 0);
        }
        if (magentaFaderLimit != null) {
            magentaFaderLimit.setPercent(Math.max(0, Math.min(100, Math.round((-fxEngine.getLimiterCeilingDb() / 12f) * 100f))));
        }
        if (magentaFaderComp != null) {
            magentaFaderComp.setPercent(Math.max(0, Math.min(100, Math.round(((fxEngine.getCompressorRatio() - 1f) / 7f) * 100f))));
        }
        if (magentaFaderHpf != null) {
            int hz = fxEngine.getHpfHz();
            magentaFaderHpf.setPercent(Math.max(0, Math.min(100, Math.round(((hz - 20f) / 230f) * 100f))));
            magentaFaderHpf.setValueOverride(hz + "Hz");
        }
        // Knob/fader pilot lamps follow the real DSP state.
        if (magentaKnobGain != null) magentaKnobGain.setLampActive(!fxEngine.isMasterBypass());
        if (magentaKnobBass != null) magentaKnobBass.setLampActive(fxEngine.isEqEnabled());
        if (magentaKnobAir != null) magentaKnobAir.setLampActive(fxEngine.isEqEnabled());
        if (magentaKnobPan != null) magentaKnobPan.setLampActive(fxEngine.getBalancePercent() != 0);
        if (magentaKnobWidth != null) magentaKnobWidth.setLampActive(fxEngine.getStereoWidthPercent() != 100);
        if (magentaKnobTube != null) magentaKnobTube.setLampActive(fxEngine.isTubeEnabled());
        if (magentaFaderLimit != null) magentaFaderLimit.setLampActive(true);
        if (magentaFaderComp != null) magentaFaderComp.setLampActive(fxEngine.getCompressorRatio() > 1.01f);
        if (magentaFaderHpf != null) magentaFaderHpf.setLampActive(fxEngine.getHpfHz() > 20);
        updateMagentaPadsAndRockers();
    }

    private void updateMagentaPadsAndRockers() {
        if (fxEngine == null) return;
        styleMagentaPad(magentaPadSub, fxEngine.getSubHarmonicPercent() > 10);
        styleMagentaPad(magentaPadAir, fxEngine.getAmbientClarityPercent() > 10);
        styleMagentaPad(magentaPadMono, fxEngine.isBassMonoMakerEnabled());
        styleMagentaPad(magentaPadMute, magentaMuted);

        boolean eqOn = fxEngine.isEqEnabled();
        styleMagentaPad(magentaToggleEqLeft, eqOn);
        styleMagentaPad(magentaToggleEqRight, !eqOn);

        boolean tubeOn = fxEngine.isTubeEnabled();
        styleMagentaPad(magentaToggleTubeLeft, tubeOn);
        styleMagentaPad(magentaToggleTubeRight, !tubeOn);

        // Studio pilot lamps on the knob capsule, real state only.
        if (magentaBigKnob != null) {
            magentaBigKnob.setPanelLights(
                    isPlayingState,
                    eqOn,
                    tubeOn,
                    fxEngine.isBassMonoMakerEnabled(),
                    magentaMuted || readSystemVolumePercent() == 0);
        }
    }

    /**
     * Square studio pads: transparent smoked glass. ON = strong realistic
     * red lamp glow (bright core fading to the edges, red rim, text halo);
     * OFF = extinguished (near-clear, dim rim/text, no glow).
     */
    private void styleMagentaPad(@Nullable TextView tv, boolean active) {
        if (tv == null) return;
        float d = activity.getResources().getDisplayMetrics().density;
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(10f * d);
        if (active) {
            bg.setGradientType(GradientDrawable.RADIAL_GRADIENT);
            bg.setGradientRadius(90f * d);
            bg.setGradientCenter(0.5f, 0.42f);
            bg.setColors(new int[]{0xE6FF2A1A, 0xB3D90404, 0x402A0202});
            bg.setStroke(Math.max(1, Math.round(1.6f * d)), 0xFFFF453A);
            tv.setTextColor(0xFFFFFFFF);
            tv.setShadowLayer(9f * d, 0f, 0f, 0xFFFF1E00);
            tv.setElevation(6f * d);
        } else {
            bg.setColor(0x141A1218);
            bg.setStroke(Math.max(1, Math.round(1f * d)), 0x4D8A7A8A);
            tv.setTextColor(0x8CD9C5D9);
            tv.setShadowLayer(0f, 0f, 0f, 0);
            tv.setElevation(0f);
        }
        tv.setBackground(bg);
    }

    private void syncMagmaRackFromEngine() {
        if (fxEngine == null) return;
        if (magmaKnobSens != null) {
            float thresh = fxEngine.getCompressorThresholdDb();
            magmaKnobSens.setPercent(Math.max(0, Math.min(100, Math.round(((thresh + 30f) / 30f) * 100f))));
            magmaKnobSens.setValueTextOverride(String.format(Locale.US, "%.0fdB", thresh));
        }
        if (magmaKnobRelief != null) {
            int hz = fxEngine.getHpfHz();
            magmaKnobRelief.setPercent(Math.max(0, Math.min(100, Math.round(((hz - 20f) / 230f) * 100f))));
            magmaKnobRelief.setValueTextOverride(hz + "Hz");
        }
        if (magmaKnobBeauty != null) {
            int warmth = fxEngine.getTapeWarmthPercent();
            magmaKnobBeauty.setPercent(warmth);
            magmaKnobBeauty.setValueTextOverride(warmth + "%");
        }
        if (magmaKnobBeast != null) {
            int drive = fxEngine.isTubeEnabled() ? fxEngine.getTubeDrivePercent() : 0;
            magmaKnobBeast.setPercent(drive);
            magmaKnobBeast.setValueTextOverride(drive + "%");
        }
        if (magmaKnobPre != null) {
            float db = fxEngine.getGainLDb();
            magmaKnobPre.setPercent(gainDbToPercent(db));
            magmaKnobPre.setValueTextOverride(formatGainDb(db));
        }
        if (magmaKnobPost != null) {
            float cl = fxEngine.getTrebleClarityDb();
            magmaKnobPost.setPercent(Math.max(0, Math.min(100, Math.round((cl / 12f) * 100f))));
            magmaKnobPost.setValueTextOverride(String.format(Locale.US, "+%.1f", cl));
        }
        if (magmaKnobMix != null) {
            int mix = fxEngine.isReverbEnabled() ? fxEngine.getReverbMixPercent() : 0;
            magmaKnobMix.setPercent(mix);
            magmaKnobMix.setValueTextOverride(mix + "%");
        }
        if (magmaKnobOut != null) {
            int vol = readSystemVolumePercent();
            magmaKnobOut.setPercent(vol);
            magmaKnobOut.setValueTextOverride(vol + "%");
        }
        // Knob pilot lamps follow the real DSP state.
        if (magmaKnobSens != null) magmaKnobSens.setLampActive(fxEngine.getCompressorRatio() > 1.01f);
        if (magmaKnobRelief != null) magmaKnobRelief.setLampActive(fxEngine.getHpfHz() > 20);
        if (magmaKnobBeauty != null) magmaKnobBeauty.setLampActive(fxEngine.getTapeWarmthPercent() > 0);
        if (magmaKnobBeast != null) magmaKnobBeast.setLampActive(fxEngine.isTubeEnabled());
        if (magmaKnobPre != null) magmaKnobPre.setLampActive(!fxEngine.isMasterBypass());
        if (magmaKnobPost != null) magmaKnobPost.setLampActive(fxEngine.isEqEnabled());
        if (magmaKnobMix != null) magmaKnobMix.setLampActive(fxEngine.isReverbEnabled());
        if (magmaKnobOut != null) magmaKnobOut.setLampActive(readSystemVolumePercent() > 0);
        updateMagmaSwitches();
    }

    private void updateMagmaSwitches() {
        if (fxEngine == null) return;
        if (magmaBtnTx != null) {
            boolean tx = fxEngine.isHeadphoneCrossfeedEnabled();
            magmaBtnTx.setText(tx ? "TX : ON" : "TX : OFF");
            StudioLights.applyLitButton(magmaBtnTx, tx, 0xFFFFB347, 10f, 0xFF1A0E00);
        }
        if (magmaBtnTypeAb != null) {
            boolean isA = fxEngine.getActiveSnapshotSlot() == 0;
            magmaBtnTypeAb.setText(isA ? "TYPE : A" : "TYPE : B");
            StudioLights.applyLitButton(magmaBtnTypeAb, true,
                    isA ? 0xFFFFB347 : 0xFFE55050, 10f, 0xFF1A0E00);
        }
    }

    private int readSystemVolumePercent() {
        try {
            AudioManager am = (AudioManager) activity.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return 65;
            int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            int cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
            return max > 0 ? Math.round((cur * 100f) / max) : 65;
        } catch (Throwable ignored) {
            return 65;
        }
    }

    /**
     * 6.2.21: after a volume drag ends, re-sync the knob once to the real
     * quantized system-volume step. During the drag the knob shows the
     * user's percent (external sync is guarded in the views); afterwards
     * the display must not keep an intermediate percent the system never
     * applied. Repeated posts during a drag no-op while still dragging;
     * the last one lands after release.
     */
    private void scheduleVolumeResync(View view,
                                      java.util.function.BooleanSupplier dragging,
                                      java.util.function.IntConsumer setPercent) {
        if (view == null) return;
        view.postDelayed(() -> {
            if (dragging.getAsBoolean()) return;
            int realPct = readSystemVolumePercent();
            lastSyncedSysVolPct = realPct;
            setPercent.accept(realPct);
        }, 400L);
    }

    private void applySystemVolumePercent(int percent) {
        try {
            AudioManager am = (AudioManager) activity.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return;
            int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            int target = Math.max(0, Math.min(max, Math.round((percent / 100f) * max)));
            // Only touch the system volume when the quantized step actually
            // changes; a drag emits many percents per system step.
            if (am.getStreamVolume(AudioManager.STREAM_MUSIC) == target) return;
            am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0);
            if (fxEngine != null) fxEngine.refreshOutputVolumeScaleNow();
        } catch (Throwable ignored) {}
    }

    private int readTreblePercentFromEq() {
        float[] gains = fxEngine.getUiBandGainsDb();
        float avgHigh = (gains[8] + gains[9]) * 0.5f;
        float norm = (avgHigh - AudioFxEngine.MIN_GAIN_DB) / (AudioFxEngine.MAX_GAIN_DB - AudioFxEngine.MIN_GAIN_DB);
        return Math.max(0, Math.min(100, Math.round(norm * 100f)));
    }

    private void setSeekMaxAndTotal(@Nullable SeekBar sb, @Nullable TextView totalTv, int max, String totalStr) {
        if (sb != null && sb.getMax() != max) sb.setMax(max);
        if (totalTv != null) totalTv.setText(totalStr);
    }

    private void updateSeekPair(
            @Nullable SeekBar sb,
            @Nullable TextView currentTv,
            @Nullable TextView totalTv,
            int pos,
            int max,
            boolean updateMax,
            @Nullable String posStr,
            @Nullable String durStr) {
        if (sb != null) {
            if (updateMax && max > 0) sb.setMax(max);
            sb.setProgress(pos);
        }
        if (currentTv != null && posStr != null) currentTv.setText(posStr);
        if (totalTv != null && durStr != null) totalTv.setText(durStr);
    }
}
