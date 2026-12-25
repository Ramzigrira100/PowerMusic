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

    /** Audio library + microphone only (visualizer path); optional
     *  notification/Bluetooth permissions are never bundled into requests. */
    public static String[] getAudioAndRecordMissingPermissions(Context context) {
        List<String> missing = new ArrayList<>();
        if (context == null) return new String[0];
        if (!hasAudioReadPermission(context)) missing.add(getAudioReadPermission());
        if (!hasRecordAudioPermission(context)) missing.add(Manifest.permission.RECORD_AUDIO);
        return missing.toArray(new String[0]);
    }

    public static String[] getAllMissingPermissions(Context context, boolean includeRecordAudio) {
        List<String> missing = new ArrayList<>();
        if (context == null) return new String[0];
        String audioPerm = getAudioReadPermission();
        if (ContextCompat.checkSelfPermission(context, audioPerm) != PackageManager.PERMISSION_GRANTED) {
            missing.add(audioPerm);
        }
        // 6.2.21: notifications and BLUETOOTH_CONNECT are optional and are
        // never bundled into permission requests. Bluetooth permission only
        // gates reading the negotiated codec name (shown as Unknown without
        // it); playback/meters never need it, so it is not requested at
        // startup or from the generic grant button.
        if (includeRecordAudio
                && ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            missing.add(Manifest.permission.RECORD_AUDIO);
        }
        return missing.toArray(new String[0]);
    }
}
