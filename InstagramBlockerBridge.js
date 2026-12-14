/**
 * Moon Fitness OS - InstagramBlockerBridge.js
 * -------------------------------------------------------------
 * React Native Bridge & UI Controls for the Native Android
 * Instagram Blocker (com.instagram.android foreground monitor +
 * SYSTEM_ALERT_WINDOW overlay + Project Moon app redirect).
 */

import React, { useState, useEffect, useCallback, memo } from 'react';
import {
  StyleSheet,
  View,
  Text,
  TouchableOpacity,
  Switch,
  Platform,
  NativeModules,
  AppState as RNAppState,
} from 'react-native';

const NativeInstagramBlocker = NativeModules ? NativeModules.InstagramBlocker : null;

const DEFAULT_STATUS = {
  enabled: false,
  hasUsageStatsPermission: false,
  hasOverlayPermission: false,
  isAccessibilityServiceEnabled: false,
  isReady: false,
  blockMode: 'both',
  blockCount: 0,
  targetPackage: 'com.instagram.android',
  platform: Platform.OS,
};

/**
 * Unified Bridge API supporting:
 *  1. React Native NativeModules.InstagramBlocker
 *  2. Hybrid Android WebView window.MoonNative
 *  3. Web/PWA fallback state
 */
export const InstagramBlockerBridge = {
  async getStatus() {
    try {
      if (NativeInstagramBlocker && typeof NativeInstagramBlocker.getStatus === 'function') {
        return await NativeInstagramBlocker.getStatus();
      }
      if (typeof window !== 'undefined' && window.MoonNative && typeof window.MoonNative.getInstagramBlockerStatus === 'function') {
        const raw = window.MoonNative.getInstagramBlockerStatus();
        return JSON.parse(raw);
      }
      if (typeof localStorage !== 'undefined') {
        const saved = localStorage.getItem('moon_native_ig_blocker_state');
        if (saved) return { ...DEFAULT_STATUS, ...JSON.parse(saved) };
      }
    } catch (e) {}
    return DEFAULT_STATUS;
  },

  async setBlockerEnabled(enabled) {
    try {
      if (NativeInstagramBlocker && typeof NativeInstagramBlocker.setBlockerEnabled === 'function') {
        return await NativeInstagramBlocker.setBlockerEnabled(Boolean(enabled));
      }
      if (typeof window !== 'undefined' && window.MoonNative && typeof window.MoonNative.setInstagramBlockerEnabled === 'function') {
        const raw = window.MoonNative.setInstagramBlockerEnabled(Boolean(enabled));
        return JSON.parse(raw);
      }
      if (typeof localStorage !== 'undefined') {
        const cur = await this.getStatus();
        const next = { ...cur, enabled: Boolean(enabled) };
        localStorage.setItem('moon_native_ig_blocker_state', JSON.stringify(next));
        return next;
      }
    } catch (e) {}
    return { ...DEFAULT_STATUS, enabled: Boolean(enabled) };
  },

  async startBlocker() {
    return this.setBlockerEnabled(true);
  },

  async stopBlocker() {
    return this.setBlockerEnabled(false);
  },

  async setBlockMode(mode) {
    try {
      if (NativeInstagramBlocker && typeof NativeInstagramBlocker.setBlockMode === 'function') {
        return await NativeInstagramBlocker.setBlockMode(mode);
      }
      if (typeof window !== 'undefined' && window.MoonNative && typeof window.MoonNative.setInstagramBlockMode === 'function') {
        const raw = window.MoonNative.setInstagramBlockMode(mode);
        return JSON.parse(raw);
      }
      if (typeof localStorage !== 'undefined') {
        const cur = await this.getStatus();
        const next = { ...cur, blockMode: mode };
        localStorage.setItem('moon_native_ig_blocker_state', JSON.stringify(next));
        return next;
      }
    } catch (e) {}
    return { ...DEFAULT_STATUS, blockMode: mode };
  },

  async requestUsageStatsPermission() {
    if (NativeInstagramBlocker && typeof NativeInstagramBlocker.requestUsageStatsPermission === 'function') {
      return await NativeInstagramBlocker.requestUsageStatsPermission();
    }
    if (typeof window !== 'undefined' && window.MoonNative && typeof window.MoonNative.requestUsageStatsPermission === 'function') {
      window.MoonNative.requestUsageStatsPermission();
      return true;
    }
    return false;
  },

  async requestOverlayPermission() {
    if (NativeInstagramBlocker && typeof NativeInstagramBlocker.requestOverlayPermission === 'function') {
      return await NativeInstagramBlocker.requestOverlayPermission();
    }
    if (typeof window !== 'undefined' && window.MoonNative && typeof window.MoonNative.requestOverlayPermission === 'function') {
      window.MoonNative.requestOverlayPermission();
      return true;
    }
    return false;
  },

  async requestAccessibilityPermission() {
    if (NativeInstagramBlocker && typeof NativeInstagramBlocker.requestAccessibilityPermission === 'function') {
      return await NativeInstagramBlocker.requestAccessibilityPermission();
    }
    if (typeof window !== 'undefined' && window.MoonNative && typeof window.MoonNative.requestAccessibilityPermission === 'function') {
      window.MoonNative.requestAccessibilityPermission();
      return true;
    }
    return false;
  },
};

/**
 * Frontend Toggle & Permission Card for the Settings / Focus Tab
 */
export const InstagramBlockerControlCard = memo(function InstagramBlockerControlCard() {
  const [status, setStatus] = useState(DEFAULT_STATUS);

  const refreshStatus = useCallback(async () => {
    const next = await InstagramBlockerBridge.getStatus();
    if (next) setStatus(next);
  }, []);

  useEffect(() => {
    refreshStatus();
    const sub = RNAppState.addEventListener('change', (nextState) => {
      if (nextState === 'active') {
        refreshStatus();
      }
    });
    return () => {
      if (sub && typeof sub.remove === 'function') sub.remove();
    };
  }, [refreshStatus]);

  const handleToggle = useCallback(async (val) => {
    // If enabling without either UsageStats or Accessibility granted, prompt permission
    if (val && !status.hasUsageStatsPermission && !status.isAccessibilityServiceEnabled) {
      await InstagramBlockerBridge.requestUsageStatsPermission();
    }
    const updated = await InstagramBlockerBridge.setBlockerEnabled(val);
    setStatus(updated);
  }, [status]);

  const handleModeSelect = useCallback(async (mode) => {
    const updated = await InstagramBlockerBridge.setBlockMode(mode);
    setStatus(updated);
  }, []);

  return (
    <View style={styles.card}>
      <View style={styles.headerRow}>
        <View style={styles.headerTextWrap}>
          <Text style={styles.kicker}>NATIVE ANDROID INTERCEPTOR</Text>
          <Text style={styles.title}>Instagram Block Service</Text>
          <Text style={styles.subtitle}>
            Monitors foreground package (com.instagram.android) &amp; blocks Reels/Feed via overlay or instant Project Moon redirect.
          </Text>
        </View>
        <Switch
          value={Boolean(status.enabled)}
          onValueChange={handleToggle}
          trackColor={{ false: '#27272A', true: '#E0506A' }}
          thumbColor={status.enabled ? '#FFFFFF' : '#A1A1AA'}
        />
      </View>

      {/* Enforcement Mode Selector */}
      <View style={styles.modeRow}>
        {[
          { key: 'both', label: 'Overlay + Push Back' },
          { key: 'redirect', label: 'Push Back to Moon' },
          { key: 'overlay', label: 'Alert Overlay Only' },
        ].map((item) => {
          const active = status.blockMode === item.key;
          return (
            <TouchableOpacity
              key={item.key}
              style={[styles.modeBtn, active && styles.modeBtnActive]}
              onPress={() => handleModeSelect(item.key)}
            >
              <Text style={[styles.modeBtnText, active && styles.modeBtnTextActive]}>
                {item.label}
              </Text>
            </TouchableOpacity>
          );
        })}
      </View>

      {/* OS Permissions Checklist */}
      <View style={styles.permSection}>
        <Text style={styles.permSectionTitle}>ANDROID OS PERMISSIONS</Text>

        {/* 1. Usage Stats */}
        <View style={styles.permRow}>
          <View style={styles.permInfo}>
            <Text style={styles.permName}>Usage Access (UsageStatsManager)</Text>
            <Text style={styles.permDesc}>Detects when com.instagram.android enters foreground</Text>
          </View>
          <TouchableOpacity
            style={[styles.permBtn, status.hasUsageStatsPermission && styles.permBtnGranted]}
            onPress={() => InstagramBlockerBridge.requestUsageStatsPermission()}
          >
            <Text style={[styles.permBtnText, status.hasUsageStatsPermission && styles.permBtnTextGranted]}>
              {status.hasUsageStatsPermission ? 'GRANTED ✓' : 'GRANT'}
            </Text>
          </TouchableOpacity>
        </View>

        {/* 2. System Alert Window */}
        <View style={styles.permRow}>
          <View style={styles.permInfo}>
            <Text style={styles.permName}>Display Over Apps (SYSTEM_ALERT_WINDOW)</Text>
            <Text style={styles.permDesc}>Draws full-screen blocking shield over Instagram feed</Text>
          </View>
          <TouchableOpacity
            style={[styles.permBtn, status.hasOverlayPermission && styles.permBtnGranted]}
            onPress={() => InstagramBlockerBridge.requestOverlayPermission()}
          >
            <Text style={[styles.permBtnText, status.hasOverlayPermission && styles.permBtnTextGranted]}>
              {status.hasOverlayPermission ? 'GRANTED ✓' : 'GRANT'}
            </Text>
          </TouchableOpacity>
        </View>

        {/* 3. Accessibility Service */}
        <View style={styles.permRow}>
          <View style={styles.permInfo}>
            <Text style={styles.permName}>Accessibility Shield (BIND_ACCESSIBILITY_SERVICE)</Text>
            <Text style={styles.permDesc}>Zero-latency window state &amp; Reels interception</Text>
          </View>
          <TouchableOpacity
            style={[styles.permBtn, status.isAccessibilityServiceEnabled && styles.permBtnGranted]}
            onPress={() => InstagramBlockerBridge.requestAccessibilityPermission()}
          >
            <Text style={[styles.permBtnText, status.isAccessibilityServiceEnabled && styles.permBtnTextGranted]}>
              {status.isAccessibilityServiceEnabled ? 'ACTIVE ✓' : 'ENABLE'}
            </Text>
          </TouchableOpacity>
        </View>
      </View>
    </View>
  );
});

const styles = StyleSheet.create({
  card: {
    backgroundColor: '#09090B',
    borderRadius: 16,
    borderWidth: 1,
    borderColor: 'rgba(255, 255, 255, 0.1)',
    padding: 16,
    marginVertical: 10,
  },
  headerRow: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    gap: 12,
  },
  headerTextWrap: {
    flex: 1,
  },
  kicker: {
    color: '#E0506A',
    fontSize: 10,
    fontWeight: '800',
    letterSpacing: 1.1,
    marginBottom: 2,
  },
  title: {
    color: '#FFFFFF',
    fontSize: 17,
    fontWeight: '800',
  },
  subtitle: {
    color: '#A1A1AA',
    fontSize: 12,
    marginTop: 4,
    lineHeight: 17,
  },
  modeRow: {
    flexDirection: 'row',
    gap: 8,
    marginTop: 14,
  },
  modeBtn: {
    flex: 1,
    paddingVertical: 8,
    paddingHorizontal: 6,
    borderRadius: 8,
    backgroundColor: '#121216',
    borderWidth: 1,
    borderColor: 'rgba(255, 255, 255, 0.08)',
    alignItems: 'center',
  },
  modeBtnActive: {
    backgroundColor: 'rgba(224, 80, 106, 0.16)',
    borderColor: '#E0506A',
  },
  modeBtnText: {
    color: '#A1A1AA',
    fontSize: 10.5,
    fontWeight: '700',
  },
  modeBtnTextActive: {
    color: '#FFFFFF',
  },
  permSection: {
    marginTop: 16,
    paddingTop: 12,
    borderTopWidth: 1,
    borderTopColor: 'rgba(255, 255, 255, 0.08)',
    gap: 10,
  },
  permSectionTitle: {
    color: '#71717A',
    fontSize: 10,
    fontWeight: '700',
    letterSpacing: 1,
    marginBottom: 2,
  },
  permRow: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    backgroundColor: '#121215',
    padding: 10,
    borderRadius: 10,
    borderWidth: 1,
    borderColor: 'rgba(255, 255, 255, 0.06)',
  },
  permInfo: {
    flex: 1,
    paddingRight: 10,
  },
  permName: {
    color: '#F4F4F5',
    fontSize: 12.5,
    fontWeight: '700',
  },
  permDesc: {
    color: '#71717A',
    fontSize: 11,
    marginTop: 2,
  },
  permBtn: {
    paddingVertical: 6,
    paddingHorizontal: 12,
    borderRadius: 8,
    backgroundColor: '#E0506A',
  },
  permBtnGranted: {
    backgroundColor: 'rgba(34, 197, 94, 0.16)',
    borderWidth: 1,
    borderColor: 'rgba(34, 197, 94, 0.45)',
  },
  permBtnText: {
    color: '#FFFFFF',
    fontSize: 11,
    fontWeight: '800',
  },
  permBtnTextGranted: {
    color: '#4ADE80',
  },
});

export default InstagramBlockerBridge;

