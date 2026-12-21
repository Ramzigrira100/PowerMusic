package com.powermusic.util;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import androidx.core.content.ContextCompat;
import java.util.ArrayList;
import java.util.List;

public final class PermissionHelper {
    private PermissionHelper() {}

    public static String getAudioReadPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return Manifest.permission.READ_MEDIA_AUDIO;
        }
        return Manifest.permission.READ_EXTERNAL_STORAGE;
    }

    public static boolean hasAudioReadPermission(Context context) {
        return context != null
                && ContextCompat.checkSelfPermission(context, getAudioReadPermission())
                == PackageManager.PERMISSION_GRANTED;
    }

    /** BLUETOOTH_CONNECT (API 31+) gates A2DP codec inspection; never required for playback. */
    public static boolean hasBluetoothConnectPermission(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true;
        return context != null
                && ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT)
                == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean hasNotificationPermission(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return context != null
                    && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                    == PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    public static boolean hasRecordAudioPermission(Context context) {
        return context != null
                && ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
    }

    public static String[] getAllMissingPermissions(Context context, boolean includeRecordAudio) {
        List<String> missing = new ArrayList<>();
        if (context == null) return new String[0];
        String audioPerm = getAudioReadPermission();
        if (ContextCompat.checkSelfPermission(context, audioPerm) != PackageManager.PERMISSION_GRANTED) {
            missing.add(audioPerm);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                missing.add(Manifest.permission.POST_NOTIFICATIONS);
            }
        }
        // 6.2.2: BLUETOOTH_CONNECT was declared in the manifest but never
        // requested at runtime, so on Android 12+ A2DP codec inspection
        // silently failed: the negotiated codec (e.g. AAC) stayed unknown
        // and the Bluetooth True Peak ceiling stayed at the conservative
        // -1.5 dBTP instead of the codec-matched value. Request it with
        // the other startup permissions; playback never depends on it.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT)
                    != PackageManager.PERMISSION_GRANTED) {
                missing.add(Manifest.permission.BLUETOOTH_CONNECT);
            }
        }
        if (includeRecordAudio
                && ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            missing.add(Manifest.permission.RECORD_AUDIO);
        }
        return missing.toArray(new String[0]);
    }
}
