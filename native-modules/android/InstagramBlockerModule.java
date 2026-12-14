package com.moon.fitness;

import androidx.annotation.NonNull;

import com.facebook.react.bridge.Arguments;
import com.facebook.react.bridge.Promise;
import com.facebook.react.bridge.ReactApplicationContext;
import com.facebook.react.bridge.ReactContextBaseJavaModule;
import com.facebook.react.bridge.ReactMethod;
import com.facebook.react.bridge.WritableMap;

/**
 * React Native NativeModule Bridge for Project Moon's Native Instagram Blocker.
 * Exposes foreground app monitoring (UsageStatsManager + AccessibilityService)
 * and SYSTEM_ALERT_WINDOW overlay controls to JavaScript via NativeModules.InstagramBlocker.
 */
public class InstagramBlockerModule extends ReactContextBaseJavaModule {

    public static final String MODULE_NAME = "InstagramBlocker";
    private final ReactApplicationContext mReactContext;

    public InstagramBlockerModule(ReactApplicationContext reactContext) {
        super(reactContext);
        this.mReactContext = reactContext;
    }

    @NonNull
    @Override
    public String getName() {
        return MODULE_NAME;
    }

    private WritableMap buildStatusMap() {
        WritableMap map = Arguments.createMap();
        boolean enabled = InstagramBlockerManager.isBlockerEnabled(mReactContext);
        boolean usageGranted = InstagramBlockerManager.hasUsageStatsPermission(mReactContext);
        boolean overlayGranted = InstagramBlockerManager.hasOverlayPermission(mReactContext);
        boolean accessibilityGranted = InstagramBlockerManager.isAccessibilityServiceEnabled(mReactContext);

        map.putBoolean("enabled", enabled);
        map.putBoolean("hasUsageStatsPermission", usageGranted);
        map.putBoolean("hasOverlayPermission", overlayGranted);
        map.putBoolean("isAccessibilityServiceEnabled", accessibilityGranted);
        map.putBoolean("isReady", usageGranted || accessibilityGranted);
        map.putString("blockMode", InstagramBlockerManager.getBlockMode(mReactContext));
        map.putInt("blockCount", InstagramBlockerManager.getBlockCount(mReactContext));
        map.putString("targetPackage", InstagramBlockerManager.INSTAGRAM_PACKAGE);
        map.putString("platform", "android");
        return map;
    }

    @ReactMethod
    public void getStatus(Promise promise) {
        try {
            promise.resolve(buildStatusMap());
        } catch (Exception e) {
            promise.reject("ERR_IG_BLOCKER_STATUS", e);
        }
    }

    @ReactMethod
    public void setBlockerEnabled(boolean enabled, Promise promise) {
        try {
            InstagramBlockerManager.setBlockerEnabled(mReactContext, enabled);
            promise.resolve(buildStatusMap());
        } catch (Exception e) {
            promise.reject("ERR_IG_BLOCKER_TOGGLE", e);
        }
    }

    @ReactMethod
    public void startBlocker(Promise promise) {
        setBlockerEnabled(true, promise);
    }

    @ReactMethod
    public void stopBlocker(Promise promise) {
        setBlockerEnabled(false, promise);
    }

    @ReactMethod
    public void setBlockMode(String mode, Promise promise) {
        try {
            InstagramBlockerManager.setBlockMode(mReactContext, mode);
            promise.resolve(buildStatusMap());
        } catch (Exception e) {
            promise.reject("ERR_IG_BLOCK_MODE", e);
        }
    }

    @ReactMethod
    public void requestUsageStatsPermission(Promise promise) {
        try {
            InstagramBlockerManager.openUsageStatsSettings(mReactContext);
            promise.resolve(true);
        } catch (Exception e) {
            promise.reject("ERR_USAGE_STATS_PERM", e);
        }
    }

    @ReactMethod
    public void requestOverlayPermission(Promise promise) {
        try {
            InstagramBlockerManager.openOverlaySettings(mReactContext);
            promise.resolve(true);
        } catch (Exception e) {
            promise.reject("ERR_OVERLAY_PERM", e);
        }
    }

    @ReactMethod
    public void requestAccessibilityPermission(Promise promise) {
        try {
            InstagramBlockerManager.openAccessibilitySettings(mReactContext);
            promise.resolve(true);
        } catch (Exception e) {
            promise.reject("ERR_ACCESSIBILITY_PERM", e);
        }
    }
}
