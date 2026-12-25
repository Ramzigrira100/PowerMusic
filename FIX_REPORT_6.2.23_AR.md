# PowerMusic 6.2.23 — تدقيق شامل (53,512 سطرًا)

## ارتعاش القوائم
- GlassNavBar كان يرسم شجرة الواجهة كاملة برمجيًا كل 480ms أثناء التشغيل وكل 58ms عند التمرير داخل pre-draw. الآن: قصّ على منطقة الشريط، التقاط حدثي فقط، حد أدنى 120ms مع debounce.
- بطاقتا القوائم (Presets/UpNext) لم تعودا pulse cards تُكبَّران مع الباس كل إطار في وضع Disco، وألوان حدود البطاقات مكمّمة.
- TrackAdapter: DiffUtil + حارس تطابق بدل notifyDataSetChanged؛ PresetAdapter payload؛ تحديث الثيم للمرئي فقط؛ setHasFixedSize + تعطيل change animations.

## BIG KNOB
- قفزة الإفلات: مزامنة واحدة عند نهاية السحب، حارس 600ms، لا كتابة lastSynced أثناء السحب.
- قيمة عشرية + هسترة 0.35% + حساسية 2.8dp/%؛ setStreamVolume عند تغيّر درجة النظام فقط؛ هالة الباس منعمّة ولا invalidate كامل أثناء السحب.

## القراءات (لا مبالغة ولا ضعف)
- HardwareVuGauge (Magenta/Tube): كان تحويلًا خطيًا يضع 0 VU عند علامة +2..+3؛ الآن مقياس VU الموحّد 0⇒0.630 وبلا تنعيم ثانٍ.
- Master VU حقيقي τ=65ms من متوسط قدرة القناتين (frame.masterVuDb) بدل RMS τ=25ms.
- Amber SPL: 105+rms+volumeDb+calib بدل rms+96 (كان ينقص ~9dB).
- ملصقات/مناطق Disco Bass صحيحة بعد إزاحة المرجع (كانت متأخرة 7.5dB).
- إزالة تنعيم RMS/SPL المزدوج؛ SpeakerMetrics يضيف معايرة SPL ويحذّر بالأعشار.
- Peak markers بالـdB: hang 1.5s وسقوط 12dB/s بدل سقوط norm.
- NeonWaveV2 مقياس موحّد وOK لا يضاء عند الصمت؛ Phase عند الصمت NaN ويُعرض --.
- fallback Visualizer: مستويات بالمقياس الموحّد، SPL محدّث، Bass% τ=600ms.
- NeuroBass: هدف LUFS من الإعدادات وتسمية القيمة بمصدرها.

## تسرب واستهلاك وثغرات
- تسرب عدّاد Collectors في Pro/Neuro أُصلح بعلم انتقال؛ AudioAnalyzer ينشر ثقيلًا فقط مع مستهلكين وخفيفًا 1Hz بدونهم.
- HapticBassSync.shutdown() وتُستدعى في onDestroy (خيط كان يتسرب كل تدوير).
- كاش أغلفة بمفتاح trackId@sizeBucket + peek متزامن + دمج in-flight؛ coalescing لمسح المكتبة.
- أسماء ملفات مشاركة فريدة، حماية OOM، مهلة drain للمشفّر، تحقق مضيف يوتيوب، AtomicBoolean لمعايرة الأذن.

## بصدق — ما لم يُصلح في هذه الدفعة
- مؤقّت النوم ما زال في MainActivity (يحتجز النشاط حتى ساعة ويضيع عند التدوير) — نقله للخدمة عمل منفصل.
- Bass FFT 1024 يضعف عند 20Hz بنحو 2.3dB ويتسرّب من 150Hz — يحتاج FFT أطول/مرشحًا زمنيًا.
- ست مراحل واجهة تُنفخ دائمًا (ViewStub لاحقًا)، وبحث بلا debounce، وPOST_NOTIFICATIONS لا يُطلب سياقيًا.
- لم يُبنَ APK هنا (Gradle daemon معطّل في هذه البيئة)؛ الحكم بعد بناء CodeAssist على الهاتف.
