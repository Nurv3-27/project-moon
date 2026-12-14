package com.moon.fitness;

import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.TextUtils;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Health checks for the Reels blocker so the dashboard can show an accurate
 * active / inactive badge and deep-link the user to the right system screen.
 *
 * "Healthy" means all three of:
 *   1. The AccessibilityService is switched on in system settings.
 *   2. The system has actually bound (connected) the service in this process.
 *      Settings can say "on" while the service is crashed or not yet bound, so
 *      we track a heartbeat set from the service's onServiceConnected/onUnbind.
 *   3. Battery optimization is disabled for Moon, so OEM battery managers
 *      (Xiaomi, Samsung, Oppo, etc.) are less likely to kill the service.
 */
public final class AccessibilityStatusHelper {

    private AccessibilityStatusHelper() {
    }

    // Set by InstagramBlockerAccessibilityService. Volatile because the service
    // callbacks and the WebView bridge thread read/write it from different threads.
    private static volatile boolean sServiceConnected = false;
    private static volatile long sLastHeartbeatMs = 0L;

    /** Called by the service when the system binds / unbinds it. */
    static void markServiceConnected(boolean connected) {
        sServiceConnected = connected;
        sLastHeartbeatMs = System.currentTimeMillis();
    }

    /** Called by the service whenever it processes an Instagram event. */
    static void heartbeat() {
        sLastHeartbeatMs = System.currentTimeMillis();
    }

    public static boolean isServiceConnected() {
        return sServiceConnected;
    }

    public static long getLastHeartbeatMs() {
        return sLastHeartbeatMs;
    }

    /**
     * True when our AccessibilityService is listed in
     * Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES and accessibility is globally on.
     */
    public static boolean isAccessibilityServiceEnabled(Context context) {
        if (context == null) return false;
        try {
            int globallyEnabled = Settings.Secure.getInt(
                    context.getContentResolver(),
                    Settings.Secure.ACCESSIBILITY_ENABLED,
                    0
            );
            if (globallyEnabled != 1) return false;

            String enabledServices = Settings.Secure.getString(
                    context.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            );
            if (TextUtils.isEmpty(enabledServices)) return false;

            ComponentName expected = new ComponentName(context, InstagramBlockerAccessibilityService.class);
            TextUtils.SimpleStringSplitter splitter = new TextUtils.SimpleStringSplitter(':');
            splitter.setString(enabledServices);
            while (splitter.hasNext()) {
                ComponentName enabled = ComponentName.unflattenFromString(splitter.next());
                if (expected.equals(enabled)) {
                    return true;
                }
            }
        } catch (Exception ignored) {
            // Some OEM ROMs throw on these lookups; treat as "not enabled".
        }
        return false;
    }

    /** True when Moon is exempt from Doze / battery optimization (always true below API 23). */
    public static boolean isIgnoringBatteryOptimizations(Context context) {
        if (context == null) return false;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true;
        try {
            PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
            return pm != null && pm.isIgnoringBatteryOptimizations(context.getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    /** Snapshot of everything the dashboard badge needs. */
    public static Status getStatus(Context context) {
        Status s = new Status();
        s.accessibilityEnabled = isAccessibilityServiceEnabled(context);
        s.serviceConnected = s.accessibilityEnabled && isServiceConnected();
        s.batteryOptimizationIgnored = isIgnoringBatteryOptimizations(context);
        s.blockerEnabled = InstagramBlockerManager.isBlockerEnabled(context);
        s.lastHeartbeatMs = getLastHeartbeatMs();
        return s;
    }

    /** Deep-link to the system Accessibility screen (Android has no per-service deep link). */
    public static void openAccessibilitySettings(Context context) {
        if (context == null) return;
        startSafely(context, new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
    }

    /**
     * Shows the system "Allow Moon to always run in background?" dialog.
     * Requires the REQUEST_IGNORE_BATTERY_OPTIMIZATIONS permission in the manifest.
     * Falls back to the general battery optimization list if the dialog is unavailable.
     */
    public static void requestIgnoreBatteryOptimizations(Context context) {
        if (context == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return;
        Intent direct = new Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:" + context.getPackageName())
        );
        if (!startSafely(context, direct)) {
            startSafely(context, new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        }
    }

    private static boolean startSafely(Context context, Intent intent) {
        try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            return false;
        }
    }

    /** Plain data holder; serialized to JSON for the WebView / React Native bridges. */
    public static final class Status {
        public boolean blockerEnabled;
        public boolean accessibilityEnabled;
        public boolean serviceConnected;
        public boolean batteryOptimizationIgnored;
        public long lastHeartbeatMs;

        /** Badge is "active" only when the service is on, bound, and protected from battery kills. */
        public boolean isActive() {
            return accessibilityEnabled && serviceConnected && batteryOptimizationIgnored;
        }

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("blockerEnabled", blockerEnabled);
                o.put("accessibilityEnabled", accessibilityEnabled);
                o.put("serviceConnected", serviceConnected);
                o.put("batteryOptimizationIgnored", batteryOptimizationIgnored);
                o.put("lastHeartbeatMs", lastHeartbeatMs);
                o.put("active", isActive());
                o.put("statusLabel", isActive() ? "ACTIVE"
                        : (!accessibilityEnabled ? "ACCESSIBILITY OFF"
                        : (!serviceConnected ? "SERVICE NOT RUNNING" : "BATTERY RESTRICTED")));
            } catch (JSONException ignored) {
            }
            return o;
        }
    }
}
