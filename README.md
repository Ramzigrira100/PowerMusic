# PowerMusic

**A scientific Android music player: pure sound, strong clean bass, and honest measurements — every number on screen is the result of a defensible mathematical, physical, or audio-engineering equation.**

PowerMusic is an Android music player (Java/Kotlin, Media3/ExoPlayer) built around a professional DSP engine and a unified measurement system. Instead of decorative meters and inflated values, it measures the actual post-DSP, post-limiter signal once and distributes that single measurement to every theme and mode — so the same song with the same settings reads identically everywhere.

- **Current version:** 6.2.25 (versionCode 87)
- **Package:** `com.powermusic.remix`
- **minSdk:** 24 · **targetSdk:** 36 · **compileSdk:** 36
- **Languages:** Arabic (full RTL) and English (LTR), switchable in-app with no mixed-language lines

## Screenshots

Real screenshots from the developer's phone — Disco VU theme with backlit needle meters, TP/RMS/BASS safety lamps, and the OUTPUT intensity row (digital power %, system volume, SPL [EST], acoustic intensity, pressure, session energy):

<p align="center">
  <img src="docs/screenshots/disco-vu-output.jpg" width="270" alt="Disco VU meters with safety lamps and OUTPUT row">
  <img src="docs/screenshots/output-intensity.jpg" width="270" alt="OUTPUT intensity at 60% system volume">
  <img src="docs/screenshots/compressor-panel.jpg" width="270" alt="Compressor panel with backlight">
</p>

## Scientific measurement

One measurement source, taken after all processing and limiting, feeds every meter, lamp, and theme:

| Reading | Unit / reference | Ballistics |
|---|---|---|
| Short / integrated RMS | dBFS | τ = 25 ms / τ = 3 s |
| VU | VU, 0 VU = −10.5 dBFS RMS | Power integration τ = 65 ms (≈99% at 300 ms, ANSI C16.5) |
| Sample Peak | dBFS | Instant + 1.5 s hold + 12 dB/s fall |
| True Peak | dBTP, 4× oversampling | Same hold/fall as Sample Peak |
| Loudness | LUFS, ITU-R BS.1770 K-weighted | Short-term τ = 3 s |
| Bass level | dBFS, 20–120 Hz | Same integration as VU |
| CLIP | Real sample event (≥ −0.1 dBFS or TP > 0 dBTP) | 200 ms latch + event counter |
| Bass Type Index (BTI) | Dimensionless 0–1, from measured spectral power ratios | τ = 2.5 s, gain-independent |

- **Bass type indicator:** light (green, BTI < 0.34), medium (yellow, 0.34–0.66), heavy (red, ≥ 0.66) — classified from the measured spectrum of the output, never from knob positions or volume.
- **OUTPUT row:** measured digital power actually sent (`P% = 100 × 10^(RMS/10)`), system volume %, estimated SPL with a single declared reference (105 dB at 0 dBFS RMS and maximum volume, always marked **[EST]**, or **[CAL]** after headphone calibration), physical acoustic intensity `I = 10^((SPL−120)/10)` W/m², acoustic pressure `p = 20 µPa × 10^(SPL/20)`, and accumulated session energy `Σ E/A = ∫ I dt` in J/m².
- **Safety lamps** (green safe / yellow medium / red danger) for True Peak, RMS, bass type, and output level in every mode that shows the lamp bar. Lamp colour is always classified from the printed number itself, so colour and value can never contradict each other.
- Anything that cannot be defended absolutely — SPL without speaker calibration, excursion without Thiele–Small parameters — is labelled as a relative estimate with its reference declared. No invented values, no display amplification, no fake motion during silence.

Full equations, references, measurement points, uncertainties, and numerical verification: [SCIENCE_REFERENCE_AR.md](SCIENCE_REFERENCE_AR.md) (Arabic).

## Pure sound at maximum power

- **Non-disableable True Peak ceiling** that no combination of boosts can exceed: −1.0 dBTP generally, and per Bluetooth codec — SBC −2.0, **AAC −1.8**, aptX −1.5, aptX HD −1.2, LDAC −1.0, LC3 −1.2, unknown −1.5 dBTP. Sub-bass below 110 Hz is summed to mono on Bluetooth to save codec bits.
- **Automatic gain staging:** preamp computed from the measured response of the actual EQ chain, per-output bass accumulation caps (phone / Bluetooth / wired), adaptive makeup gain, permanent DC blocker, and cone-protection high-pass per output route. Maximum settings mean maximum *clean* energy, not crackle.
- **Anti-pumping protection:** multiband sub-bass stage (Linkwitz–Riley 135 Hz) separated from the rest of the spectrum, lookahead limiting (~11 ms), slow release with rate caps — heavy bass stays strong and synchronized with the rest of the sound, with no audible breathing, for light, medium, and heavy bass alike.
- Full-float internal processing, double-precision biquads, linked L/R brickwall limiting for a stable stereo image, TPDF dither only when bit depth is actually reduced.
- **LUFS loudness normalization** (optional, off by default), **dynamic anti-masking EQ**, **NIOSH hearing-dose tracking** from the declared SPL estimate, phase-correlation and crest-factor meters.
- Automatic per-output profiles (phone speaker / Bluetooth / wired) with output-delay compensation so meters stay synchronized with what you hear.

## Player and interface

- Media3/ExoPlayer playback with media session, foreground service, playlists, library, lyrics, listening statistics, home-screen widget. Fully offline: no Internet permission.
- Many visual themes (neon, retro vinyl, liquid glass, industrial console, studio rack, NeuroBass Lab, Pro Analysis dashboard) — all reading the same unified measurement, with warm backlit needle VU meters and compressor displays that glow up on playback and fade on stop like real filament lamps.
- 32-band spectrum analyzer, sub-bass meter, compressor with gate/de-noise, multi-band EQ, and per-channel gain.
- Resource-conscious: one shared measurement instead of per-theme recalculation, a unified 60 fps frame loop that stops when hidden, no allocations in `onDraw` or in the audio path.

## Building

Requires a modern Android Studio (or JDK + Android SDK) supporting Android Gradle Plugin 9.1.1 and Gradle 9.3.1 (wrapper included). The project also builds on-device in CodeAssist.

```bash
./gradlew assembleDebug        # debug build, default debug signing
./gradlew testDebugUnitTest    # unit tests
./gradlew assembleRelease      # release build (R8 minify + resource shrinking)
```

No API keys or `.env` files are required.

### Release signing

Release builds are signed automatically only if an upload keystore exists. Place it at `my-upload-key.jks` in the project root (never committed — it is git-ignored), or set environment variables:

- `KEYSTORE_PATH` — path to the keystore file
- `STORE_PASSWORD` — keystore password
- `KEY_PASSWORD` — key password (alias: `upload`)

Without a keystore, the release build is produced unsigned instead of failing. Use debug builds for testing and a signed release build for daily use or publishing.

## Documentation

- [SCIENCE_REFERENCE_AR.md](SCIENCE_REFERENCE_AR.md) — the scientific reference: every displayed number with its equation, reference, measurement point, ballistics, and uncertainty (Arabic).
- [FIX_REPORT_AR.md](FIX_REPORT_AR.md) — the engineering changelog: cleanup, security/stability fixes, the scientific overhaul, and every release since 6.1 (Arabic).

## License

No license has been chosen yet. Until a `LICENSE` file is added, all rights are reserved by the author.

---

## بالعربية

**PowerMusic** مشغّل موسيقى أندرويد علمي: صوت نقي وباس قوي نقي حتى أقصى طاقة دون كشكشة، وكل رقم على الشاشة نتيجة معادلة رياضية وفيزيائية وهندسة صوتية قابلة للدفاع.

- قياس موحّد واحد بعد المعالجة والحدّ النهائي يغذّي كل الثيمات والأوضاع: RMS وVU وSample Peak وTrue Peak ‏(4×) وLUFS بمعيار BS.1770 ومؤشر نوع الباس BTI ‏(خفيف أخضر / متوسط أصفر / ثقيل أحمر) من الطيف المقاس فعليًا.
- صف **OUTPUT**: قدرة رقمية مقاسة مرسلة فعليًا، صوت النظام، SPL تقديري بمرجع معلن موسوم [EST] أو [CAL] بعد المعايرة، شدة صوتية فيزيائية W/m²، ضغط صوتي Pa، وطاقة جلسة متراكمة J/m².
- سقف True Peak لا يمكن تعطيله ولا تجاوزه مهما تراكمت التعزيزات: ‎-1.0 dBTP عمومًا، وحسب ترميز Bluetooth — منها **AAC عند ‎-1.8 dBTP**.
- لمبات سلامة أخضر/أصفر/أحمر لونها مصنّف من الرقم المطبوع نفسه فلا يتناقضان أبدًا، ودعم كامل للعربية (RTL) والإنجليزية (LTR) دون تداخل.
- الإصدار الحالي **6.2.25** ‏(versionCode 87). البناء بـAndroid Studio أو على الهاتف في CodeAssist: `assembleDebug` للتجربة و`assembleRelease` للإصدار الموقّع.
- التوثيق الكامل: [المرجع العلمي](SCIENCE_REFERENCE_AR.md) و[تقرير الإصلاحات والإصدارات](FIX_REPORT_AR.md).
