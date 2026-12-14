package com.moon.fitness;

import android.app.AppOpsManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Process;
import android.provider.Settings;
import android.text.TextUtils;

import org.json.JSONObject;

import java.util.List;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * Core controller for Project Moon's Native Instagram Blocker.
 * Coordinates UsageStatsManager polling, AccessibilityService interception,
 * SYSTEM_ALERT_WINDOW overlay permissions, and SharedPreferences persistence.
 */
public class InstagramBlockerManager {

    public static final String PREFS_NAME = "moon_ig_blocker_prefs";
    public static final String KEY_ENABLED = "blocker_enabled";
    public static final String KEY_BLOCK_MODE = "block_mode"; // "both", "redirect", "overlay"
    public static final String KEY_BLOCK_COUNT = "block_interceptions_count";
    public static final String INSTAGRAM_PACKAGE = "com.instagram.android";

    public static boolean isBlockerEnabled(Context context) {
        if (context == null) return false;
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return prefs.getBoolean(KEY_ENABLED, false);
    }

    public static void setBlockerEnabled(Context context, boolean enabled) {
        if (context == null) return;
        Context appContext = context.getApplicationContext();
        SharedPreferences prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply();

        Intent serviceIntent = new Intent(appContext, InstagramUsageMonitorService.class);
        if (enabled) {
            try {
                appContext.startService(serviceIntent);
            } catch (Exception ignored) {
            }
        } else {
            try {
                appContext.stopService(serviceIntent);
            } catch (Exception ignored) {
            }
            InstagramBlockOverlayManager.dismissOverlay();
        }
    }

    public static String getBlockMode(Context context) {
        if (context == null) return "both";
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return prefs.getString(KEY_BLOCK_MODE, "both");
    }

    public static void setBlockMode(Context context, String mode) {
        if (context == null || mode == null) return;
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit().putString(KEY_BLOCK_MODE, mode).apply();
    }

    public static int incrementBlockCount(Context context) {
        if (context == null) return 0;
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        int next = prefs.getInt(KEY_BLOCK_COUNT, 0) + 1;
        prefs.edit().putInt(KEY_BLOCK_COUNT, next).apply();
        return next;
    }

    public static int getBlockCount(Context context) {
        if (context == null) return 0;
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return prefs.getInt(KEY_BLOCK_COUNT, 0);
    }

    /**
     * Checks if PACKAGE_USAGE_STATS permission has been granted by the user.
     */
    public static boolean hasUsageStatsPermission(Context context) {
        if (context == null) return false;
        try {
            AppOpsManager appOps = (AppOpsManager) context.getSystemService(Context.APP_OPS_SERVICE);
            if (appOps == null) return false;
            int mode;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                mode = appOps.unsafeCheckOpNoThrow(
                        AppOpsManager.OPSTR_GET_USAGE_STATS,
                        Process.myUid(),
                        context.getPackageName()
                );
            } else {
                mode = appOps.checkOpNoThrow(
                        AppOpsManager.OPSTR_GET_USAGE_STATS,
                        Process.myUid(),
                        context.getPackageName()
                );
            }
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Checks if SYSTEM_ALERT_WINDOW (Display over other apps) permission is granted.
     */
    public static boolean hasOverlayPermission(Context context) {
        if (context == null) return false;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true;
        return Settings.canDrawOverlays(context);
    }

    /**
     * Checks if InstagramBlockerAccessibilityService is enabled in Android Accessibility Settings.
     */
    public static boolean isAccessibilityServiceEnabled(Context context) {
        if (context == null) return false;
        try {
            ComponentName expectedComponent = new ComponentName(context, InstagramBlockerAccessibilityService.class);
            String enabledServices = Settings.Secure.getString(
                    context.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            );
            if (TextUtils.isEmpty(enabledServices)) return false;
            TextUtils.SimpleStringSplitter splitter = new TextUtils.SimpleStringSplitter(':');
            splitter.setString(enabledServices);
            while (splitter.hasNext()) {
                String componentNameString = splitter.next();
                ComponentName enabledComponent = ComponentName.unflattenFromString(componentNameString);
                if (enabledComponent != null && enabledComponent.equals(expectedComponent)) {
                    return true;
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    /**
     * Queries UsageStatsManager to detect which app package is currently in the foreground.
     */
    public static String getForegroundPackageName(Context context) {
        if (context == null || !hasUsageStatsPermission(context)) {
            return null;
        }
        try {
            UsageStatsManager usm = (UsageStatsManager) context.getSystemService(Context.USAGE_STATS_SERVICE);
            if (usm == null) return null;

            long now = System.currentTimeMillis();
            UsageEvents events = usm.queryEvents(now - 10000L, now);
            UsageEvents.Event event = new UsageEvents.Event();
            String latestForegroundPackage = null;
            long latestTimestamp = 0L;

            while (events != null && events.hasNextEvent()) {
                events.getNextEvent(event);
                int type = event.getEventType();
                if (type == UsageEvents.Event.MOVE_TO_FOREGROUND || type == 1 /* ACTIVITY_RESUMED */) {
                    if (event.getTimeStamp() >= latestTimestamp) {
                        latestTimestamp = event.getTimeStamp();
                        latestForegroundPackage = event.getPackageName();
                    }
                }
            }

            if (latestForegroundPackage != null) {
                return latestForegroundPackage;
            }

            // Fallback to queryUsageStats if no recent transition event in last 10s
            List<UsageStats> stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 60000L, now);
            if (stats != null && !stats.isEmpty()) {
                SortedMap<Long, UsageStats> runningTask = new TreeMap<>();
                for (UsageStats usageStats : stats) {
                    runningTask.put(usageStats.getLastTimeUsed(), usageStats);
                }
                if (!runningTask.isEmpty()) {
                    UsageStats recent = runningTask.get(runningTask.lastKey());
                    if (recent != null) {
                        return recent.getPackageName();
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    /**
     * Opens the Android Usage Access Settings screen.
     */
    public static void openUsageStatsSettings(Context context) {
        if (context == null) return;
        try {
            Intent intent = new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS);
            intent.setData(Uri.parse("package:" + context.getPackageName()));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
        } catch (Exception e) {
            try {
                Intent fallback = new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS);
                fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(fallback);
            } catch (Exception ignored) {
            }
        }
    }

    /**
     * Opens the Android Display Over Other Apps (SYSTEM_ALERT_WINDOW) Settings screen.
     */
    public static void openOverlaySettings(Context context) {
        if (context == null) return;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Intent intent = new Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + context.getPackageName())
                );
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(intent);
            }
        } catch (Exception ignored) {
        }
    }

    /**
     * Opens the Android Accessibility Settings screen so user can enable InstagramBlockerAccessibilityService.
     */
    public static void openAccessibilitySettings(Context context) {
        if (context == null) return;
        try {
            Intent intent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
        } catch (Exception ignored) {
        }
    }

    /**
     * Returns a JSON snapshot of current blocker state & OS permissions.
     */
    public static String getStatusJson(Context context) {
        try {
            JSONObject obj = new JSONObject();
            boolean enabled = isBlockerEnabled(context);
            boolean usageGranted = hasUsageStatsPermission(context);
            boolean overlayGranted = hasOverlayPermission(context);
            boolean accessibilityGranted = isAccessibilityServiceEnabled(context);

            obj.put("enabled", enabled);
            obj.put("hasUsageStatsPermission", usageGranted);
            obj.put("hasOverlayPermission", overlayGranted);
            obj.put("isAccessibilityServiceEnabled", accessibilityGranted);
            obj.put("isReady", usageGranted || accessibilityGranted);
            obj.put("blockMode", getBlockMode(context));
            obj.put("blockCount", getBlockCount(context));
            obj.put("targetPackage", INSTAGRAM_PACKAGE);
            obj.put("platform", "android");
            return obj.toString();
        } catch (Exception e) {
            return "{\"enabled\":false,\"hasUsageStatsPermission\":false,\"hasOverlayPermission\":false,\"isAccessibilityServiceEnabled\":false}";
        }
    }
}

