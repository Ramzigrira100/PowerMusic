# PowerMusic Release R8 / ProGuard Rules

# Preserve annotations, generics, and Kotlin metadata for ViewModels, Coroutines & StateFlow
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,Exceptions
-keep class kotlin.Metadata { *; }
-keep class kotlin.jvm.** { *; }
-dontwarn kotlin.**

# Preserve enums used via .values() / .valueOf() (UiStyleMode, EqPreset, VisualMeterMode, etc.)
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Preserve Kotlin Coroutines Main dispatcher, ServiceLoader factories, and volatile AtomicFieldUpdater fields
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keep class * implements kotlinx.coroutines.internal.MainDispatcherFactory { *; }
-keep class * implements kotlinx.coroutines.CoroutineExceptionHandler { *; }
-keep class kotlinx.coroutines.android.AndroidDispatcherFactory { *; }
-keep class kotlinx.coroutines.android.AndroidExceptionPreHandler { *; }
-keepclassmembernames class kotlinx.coroutines.** {
    volatile <fields>;
}
-dontwarn kotlinx.coroutines.**
-dontwarn sun.misc.**

# Preserve @JavascriptInterface methods exposed to YouTube Player WebView
-keepclassmembers class com.powermusic.ui.YoutubeMusicDialog$NeonYtBridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Preserve AndroidManifest entry points, BroadcastReceivers & AppWidget provider
-keep public class com.powermusic.MainActivity { *; }
-keep public class com.powermusic.audio.NeonAudioService { *; }
-keep class com.powermusic.widget.NeonWaveWidgetProvider { *; }

# Preserve custom View & Canvas classes (including 4-arg constructors and Kotlin @JvmOverloads)
-keepclassmembers class * extends android.view.View {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
    public <init>(android.content.Context, android.util.AttributeSet, int, int);
    public void set*(...);
}
-keep class com.powermusic.ui.views.** { *; }
-keep class com.powermusic.proanalysis.ui.** { *; }
-keep class com.powermusic.proanalysis.theme.** { *; }

# Preserve Lifecycle / ViewModelProvider reflection and AndroidViewModel constructors
-keep class androidx.lifecycle.ViewModelProvider** { *; }
-keepclassmembers class * extends androidx.lifecycle.ViewModel {
    public <init>(...);
}
-keepclassmembers class * extends androidx.lifecycle.AndroidViewModel {
    public <init>(android.app.Application);
}
-keep class com.powermusic.proanalysis.viewmodel.** { *; }
-keep class com.powermusic.proanalysis.model.** { *; }
-keep class com.powermusic.proanalysis.dsp.** { *; }

# Preserve data models, audio engine, UI theme controllers & BuildConfig
-keep class com.powermusic.model.** { *; }
-keep class com.powermusic.data.** { *; }
-keep class com.powermusic.audio.** { *; }
-keep class com.powermusic.ui.theme.** { *; }
-keep class com.powermusic.util.** { *; }
-keep class com.powermusic.BuildConfig { *; }

# Preserve Jetpack Media3 & Guava ListenableFuture used by NeonAudioService / MediaController
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**
-keep class com.google.common.util.concurrent.ListenableFuture { *; }

# Preserve Android Bluetooth codec reflection used by AudioAnalyzer
-keepclassmembers class android.bluetooth.BluetoothA2dp { *; }
-keepclassmembers class android.bluetooth.BluetoothCodecStatus { *; }
-keepclassmembers class android.bluetooth.BluetoothCodecConfig { *; }
-dontwarn android.bluetooth.**

# Suppress optional R8 warnings for transitive Media3 / Guava / Coroutines classes
-dontwarn java.lang.ClassValue
-dontwarn javax.annotation.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn org.checkerframework.**

# Keep anonymized stack trace line numbers for crash diagnostics
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
