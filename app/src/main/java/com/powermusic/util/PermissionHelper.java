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

    /**
     * Optional permissions (playback notification, Bluetooth codec readout)
     * that are currently missing on this API level. These are requested
     * separately, once, in context (first playback / Bluetooth output) or
     * from the permissions sheet on explicit user action -- never bundled
     * with the audio-library request and never on every open.
     */
    public static String[] getOptionalMissingPermissions(Context context) {
        List<String> missing = new ArrayList<>();
        if (context == null) return new String[0];
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && !hasNotificationPermission(context)) {
            missing.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                && !hasBluetoothConnectPermission(context)) {
            missing.add(Manifest.permission.BLUETOOTH_CONNECT);
        }
        return missing.toArray(new String[0]);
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
        // Core permissions only: notifications and BLUETOOTH_CONNECT are
        // optional and are never bundled into this request (see
        // getOptionalMissingPermissions). Bluetooth permission only gates
        // reading the negotiated codec name (shown as Unknown without it);
        // playback/meters never need it.
        if (includeRecordAudio
                && ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            missing.add(Manifest.permission.RECORD_AUDIO);
        }
        return missing.toArray(new String[0]);
    }
}
