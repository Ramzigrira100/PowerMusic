package com.powermusic.util;

import android.content.Context;
import android.content.res.Configuration;
import android.os.Build;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.os.LocaleListCompat;

import com.powermusic.R;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Single entry point for the in-app language switch (PowerMusic 6.2.3).
 *
 * <p>Modes: {@link #MODE_SYSTEM} ("system"), {@link #MODE_ARABIC} ("ar"),
 * {@link #MODE_ENGLISH} ("en"). Applying a mode goes through
 * {@link AppCompatDelegate#setApplicationLocales(LocaleListCompat)}, which
 * recreates running activities and, with the AppLocalesMetadataHolderService
 * {@code autoStoreLocales=true} manifest entry, persists the choice across
 * restarts (AppCompat 1.7). The settings UI only has to call
 * {@link #setLanguageMode(String)} / {@link #getLanguageMode()} — no manual
 * SharedPreferences or activity restart is needed.
 *
 * <p>Bidi helpers wrap Latin numbers/units in a First-Strong Isolate
 * (U+2068 FSI … U+2069 PDI) so a value such as {@code -6.0 dBTP} embedded in
 * an Arabic line keeps its internal left-to-right order and cannot drag the
 * surrounding Arabic words (or the minus sign) to the wrong side. In an
 * English UI the isolate is harmless. Callers should still keep each visible
 * text in ONE language: pick the Arabic or the English string resource, then
 * isolate only the numeric/unit fragments.
 */
public final class LanguageHelper {

    public static final String MODE_SYSTEM = "system";
    public static final String MODE_ARABIC = "ar";
    public static final String MODE_ENGLISH = "en";

    /** First Strong Isolate / Pop Directional Isolate (Unicode bidi controls). */
    public static final String FSI = "\u2068";
    public static final String PDI = "\u2069";
    /** Left-to-Right Mark, for fragments that must not use isolates. */
    public static final String LRM = "\u200E";

    private LanguageHelper() {
    }

    /**
     * Current stored mode: "system" when no per-app locale is set (follow the
     * device language), otherwise the language tag of the first stored locale
     * normalized to "ar"/"en" (any other stored tag is returned as-is).
     */
    @NonNull
    public static String getLanguageMode() {
        LocaleListCompat locales = AppCompatDelegate.getApplicationLocales();
        if (locales.isEmpty()) {
            return MODE_SYSTEM;
        }
        Locale first = locales.get(0);
        if (first == null) {
            return MODE_SYSTEM;
        }
        String lang = first.getLanguage();
        if (MODE_ARABIC.equals(lang) || MODE_ENGLISH.equals(lang)) {
            return lang;
        }
        return lang == null || lang.isEmpty() ? MODE_SYSTEM : lang;
    }

    /**
     * Apply a mode ("system" / "ar" / "en"; null or unknown values fall back
     * to "system"). AppCompat recreates activities so every string resource
     * and layout direction is re-read in the new language. Safe to call from
     * any thread? No — call on the main thread, like the AppCompat API.
     */
    public static void setLanguageMode(@Nullable String mode) {
        if (MODE_ARABIC.equals(mode) || MODE_ENGLISH.equals(mode)) {
            AppCompatDelegate.setApplicationLocales(
                    LocaleListCompat.forLanguageTags(mode));
        } else {
            // Empty list = follow the system language again.
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList());
        }
    }

    /** Convenience overloads for a settings switch/segmented control. */
    public static void setArabic() {
        setLanguageMode(MODE_ARABIC);
    }

    public static void setEnglish() {
        setLanguageMode(MODE_ENGLISH);
    }

    public static void setSystemDefault() {
        setLanguageMode(MODE_SYSTEM);
    }

    /**
     * True when the effective UI language for {@code context} is Arabic.
     * Reads the context's own configuration (already locale-adjusted by
     * AppCompat), so views inflated after a language change answer correctly
     * even in "system" mode. Falls back to the stored per-app locale, then to
     * the default locale, if the context is null.
     */
    public static boolean isArabic(@Nullable Context context) {
        Locale locale = null;
        if (context != null) {
            Configuration config = context.getResources().getConfiguration();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                if (!config.getLocales().isEmpty()) {
                    locale = config.getLocales().get(0);
                }
            } else {
                //noinspection deprecation
                locale = config.locale;
            }
        }
        if (locale == null) {
            LocaleListCompat stored = AppCompatDelegate.getApplicationLocales();
            locale = stored.isEmpty() ? Locale.getDefault() : stored.get(0);
        }
        return locale != null && MODE_ARABIC.equals(locale.getLanguage());
    }

    /** Effective UI locale for {@code context} (never null). */
    @NonNull
    public static Locale uiLocale(@Nullable Context context) {
        if (context != null) {
            Configuration config = context.getResources().getConfiguration();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N
                    && !config.getLocales().isEmpty()) {
                Locale locale = config.getLocales().get(0);
                if (locale != null) return locale;
            }
        }
        return isArabic(context) ? new Locale(MODE_ARABIC) : Locale.US;
    }

    /**
     * Wrap a Latin number/unit fragment (e.g. "-6.0 dBTP", "44.1 kHz",
     * "100%") in FSI…PDI so it renders as one left-to-right island inside
     * Arabic text. Null/empty input is returned as an empty string; already
     * isolated input is returned unchanged (no double wrapping).
     */
    @NonNull
    public static String isolate(@Nullable CharSequence fragment) {
        if (TextUtils.isEmpty(fragment)) {
            return "";
        }
        String s = fragment.toString();
        if (s.startsWith(FSI) && s.endsWith(PDI)) {
            return s;
        }
        return FSI + s + PDI;
    }

    /**
     * Pick one of two already-resolved strings by UI language. Prefer string
     * resources (values/ + values-ar/) for anything user-visible; this is for
     * the few canvas labels built in code where a resource lookup per frame
     * would be wasteful — resolve both once, then pick.
     */
    @NonNull
    public static String pick(@Nullable Context context,
                              @NonNull String english, @NonNull String arabic) {
        return isArabic(context) ? arabic : english;
    }

    /**
     * Join a localized label with an isolated numeric value, e.g.
     * {@code labelWithValue(ctx, "آمن", "-6.0 dBTP")} renders the value as a
     * single LTR island after the Arabic word instead of interleaving.
     */
    @NonNull
    public static String labelWithValue(@Nullable String label, @Nullable CharSequence value) {
        if (TextUtils.isEmpty(label)) {
            return isolate(value);
        }
        if (TextUtils.isEmpty(value)) {
            return label;
        }
        return label + " " + isolate(value);
    }

    // ------------------------------------------------------------------
    // Bluetooth badge: codec + channel mode + sample rate + bit depth
    // ------------------------------------------------------------------

    /**
     * One-line Bluetooth badge in the UI language, e.g.
     * {@code AAC • Stereo • 44.1kHz • 16-bit} in English and
     * {@code AAC • ستيريو • 44.1kHz • 16-bit} in Arabic (numbers/units are
     * bidi-isolated, the channel word is the only localized word, the codec
     * name is a proper noun and stays Latin in both languages).
     *
     * <p>No guessing: an unknown/missing codec is shown as the localized
     * "Unknown" (it is the one field always displayed), while an unknown
     * channel mode, sample rate or bit depth is simply dropped from the
     * line. Pass {@code null} (or 0/negative) for anything not measured.
     *
     * @param channelMode free-form mode from the codec config, e.g.
     *                    "Stereo", "Joint Stereo", "Mono", "1"/"2";
     *                    anything unrecognized is dropped, never guessed.
     */
    @NonNull
    public static String formatBluetoothBadge(@Nullable Context context,
                                              @Nullable String codec,
                                              @Nullable String channelMode,
                                              @Nullable Integer sampleRateHz,
                                              @Nullable Integer bitsPerSample) {
        return formatBluetoothBadge(context, codec, channelMode, sampleRateHz,
                bitsPerSample, false);
    }

    /** Same as above, optionally prefixed with the localized "Bluetooth". */
    @NonNull
    public static String formatBluetoothBadge(@Nullable Context context,
                                              @Nullable String codec,
                                              @Nullable String channelMode,
                                              @Nullable Integer sampleRateHz,
                                              @Nullable Integer bitsPerSample,
                                              boolean includeBluetoothLabel) {
        List<String> parts = new ArrayList<>(5);
        if (includeBluetoothLabel) {
            parts.add(string(context, R.string.bt_bluetooth, "Bluetooth", "بلوتوث"));
        }
        String cleanCodec = codec == null ? "" : codec.trim();
        if (cleanCodec.isEmpty()
                || cleanCodec.equalsIgnoreCase("unknown")
                || cleanCodec.equalsIgnoreCase("--")) {
            parts.add(string(context, R.string.bt_unknown, "Unknown", "غير معروف"));
        } else {
            parts.add(isolate(cleanCodec));
        }
        String channel = localizedChannelMode(context, channelMode);
        if (channel != null) {
            parts.add(channel);
        }
        if (sampleRateHz != null && sampleRateHz > 0) {
            parts.add(isolate(formatSampleRateKhz(sampleRateHz)));
        }
        if (bitsPerSample != null && bitsPerSample > 0 && bitsPerSample <= 64) {
            parts.add(isolate(bitsPerSample + "-bit"));
        }
        return String.join(" • ", parts);
    }

    /**
     * Channel-count overload for callers that measured a count instead of a
     * mode string: 1 = Mono/أحادي, 2 = Stereo/ستيريو, anything else dropped.
     */
    @NonNull
    public static String formatBluetoothBadge(@Nullable Context context,
                                              @Nullable String codec,
                                              int channelCount,
                                              @Nullable Integer sampleRateHz,
                                              @Nullable Integer bitsPerSample) {
        String mode = channelCount == 1 ? "Mono" : channelCount == 2 ? "Stereo" : null;
        return formatBluetoothBadge(context, codec, mode, sampleRateHz, bitsPerSample);
    }

    /**
     * Localized channel word for a raw mode string, or {@code null} when the
     * mode is unknown/unrecognized (callers drop it instead of guessing).
     * Recognizes stereo/joint-stereo/dual-channel/2 and mono/1 spellings.
     */
    @Nullable
    public static String localizedChannelMode(@Nullable Context context,
                                              @Nullable String channelMode) {
        if (channelMode == null) return null;
        String m = channelMode.trim().toLowerCase(Locale.US);
        if (m.isEmpty() || m.equals("unknown") || m.equals("--")) return null;
        if (m.contains("stereo") || m.equals("2") || m.equals("2ch")
                || m.equals("2.0") || m.contains("dual")) {
            return string(context, R.string.bt_stereo, "Stereo", "ستيريو");
        }
        if (m.contains("mono") || m.equals("1") || m.equals("1ch") || m.equals("1.0")) {
            return string(context, R.string.bt_mono, "Mono", "أحادي");
        }
        return null;
    }

    /** 44100 -> "44.1kHz", 48000 -> "48kHz" (Latin digits, no trailing .0). */
    @NonNull
    public static String formatSampleRateKhz(int sampleRateHz) {
        if (sampleRateHz <= 0) return "";
        if (sampleRateHz % 1000 == 0) {
            return (sampleRateHz / 1000) + "kHz";
        }
        return String.format(Locale.US, "%.1fkHz", sampleRateHz / 1000.0);
    }

    private static String string(@Nullable Context context, int resId,
                                 @NonNull String english, @NonNull String arabic) {
        if (context != null) {
            try {
                return context.getString(resId);
            } catch (RuntimeException ignored) {
                // Fall through to the built-in pair (e.g. bare test context).
            }
        }
        return pick(context, english, arabic);
    }
}
