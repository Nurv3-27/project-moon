/**
 * Expo Config Plugin: withInstagramBlocker
 * ----------------------------------------
 * Automatically injects the required Android permissions and native service
 * declarations into AndroidManifest.xml during `expo prebuild` / EAS Build:
 *  - android.permission.PACKAGE_USAGE_STATS
 *  - android.permission.SYSTEM_ALERT_WINDOW
 *  - android.permission.FOREGROUND_SERVICE
 *  - android.permission.QUERY_ALL_PACKAGES
 *  - <queries><package android:name="com.instagram.android" /></queries>
 *  - InstagramBlockerAccessibilityService (BIND_ACCESSIBILITY_SERVICE)
 *  - InstagramUsageMonitorService
 */

const fs = require('fs');
const path = require('path');

let configPlugins = null;
try {
  configPlugins = require('@expo/config-plugins');
} catch (e) {
  try {
    configPlugins = require('expo/config-plugins');
  } catch (err) {
    configPlugins = null;
  }
}

const ACCESSIBILITY_XML_CONTENT = `<?xml version="1.0" encoding="utf-8"?>
<accessibility-service xmlns:android="http://schemas.android.com/apk/res/android"
    android:accessibilityEventTypes="typeWindowStateChanged|typeWindowContentChanged"
    android:accessibilityFeedbackType="feedbackGeneric"
    android:accessibilityFlags="flagReportViewIds|flagRetrieveInteractiveWindows"
    android:canRetrieveWindowContent="true"
    android:description="@string/instagram_blocker_accessibility_description"
    android:notificationTimeout="100"
    android:packageNames="com.instagram.android" />
`;

function ensurePermission(manifest, permissionName, extraAttrs = {}) {
  if (!manifest['uses-permission']) {
    manifest['uses-permission'] = [];
  }
  const exists = manifest['uses-permission'].some(
    (item) => item.$ && item.$['android:name'] === permissionName
  );
  if (!exists) {
    manifest['uses-permission'].push({
      $: {
        'android:name': permissionName,
        ...extraAttrs,
      },
    });
  }
}

function injectManifestDeclarations(androidManifest) {
  if (!androidManifest || !androidManifest.manifest) {
    return androidManifest;
  }

  const manifest = androidManifest.manifest;
  manifest.$ = manifest.$ || {};
  if (!manifest.$['xmlns:tools']) {
    manifest.$['xmlns:tools'] = 'http://schemas.android.com/tools';
  }

  // 1. Inject Required OS Permissions
  ensurePermission(manifest, 'android.permission.PACKAGE_USAGE_STATS', {
    'tools:ignore': 'ProtectedPermissions',
  });
  ensurePermission(manifest, 'android.permission.SYSTEM_ALERT_WINDOW');
  ensurePermission(manifest, 'android.permission.FOREGROUND_SERVICE');
  ensurePermission(manifest, 'android.permission.QUERY_ALL_PACKAGES', {
    'tools:ignore': 'QueryAllPackagesPermission',
  });

  // 2. Inject <queries> for com.instagram.android package visibility on Android 11+
  if (!manifest.queries) {
    manifest.queries = [];
  }
  const hasIgQuery = manifest.queries.some((q) =>
    Array.isArray(q.package) &&
    q.package.some((p) => p.$ && p.$['android:name'] === 'com.instagram.android')
  );
  if (!hasIgQuery) {
    manifest.queries.push({
      package: [
        {
          $: { 'android:name': 'com.instagram.android' },
        },
      ],
    });
  }

  // 3. Inject AccessibilityService & UsageStats Monitor Service into <application>
  const app = Array.isArray(manifest.application) ? manifest.application[0] : null;
  if (app) {
    if (!app.service) {
      app.service = [];
    }

    const hasAccessibilityService = app.service.some(
      (s) => s.$ && s.$['android:name'] === '.InstagramBlockerAccessibilityService'
    );
    if (!hasAccessibilityService) {
      app.service.push({
        $: {
          'android:name': '.InstagramBlockerAccessibilityService',
          'android:label': 'Moon Instagram Blocker Shield',
          'android:permission': 'android.permission.BIND_ACCESSIBILITY_SERVICE',
          'android:exported': 'true',
        },
        'intent-filter': [
          {
            action: [
              {
                $: {
                  'android:name': 'android.accessibilityservice.AccessibilityService',
                },
              },
            ],
          },
        ],
        'meta-data': [
          {
            $: {
              'android:name': 'android.accessibilityservice',
              'android:resource': '@xml/instagram_blocker_accessibility_config',
            },
          },
        ],
      });
    }

    const hasUsageMonitorService = app.service.some(
      (s) => s.$ && s.$['android:name'] === '.InstagramUsageMonitorService'
    );
    if (!hasUsageMonitorService) {
      app.service.push({
        $: {
          'android:name': '.InstagramUsageMonitorService',
          'android:enabled': 'true',
          'android:exported': 'false',
        },
      });
    }
  }

  return androidManifest;
}

const withInstagramBlocker = (config) => {
  if (!configPlugins) {
    return config;
  }

  const { withAndroidManifest, withStringsXml, withDangerousMod, withMainApplication } = configPlugins;

  // Step 1: Modify AndroidManifest.xml
  config = withAndroidManifest(config, (modConfig) => {
    modConfig.modResults = injectManifestDeclarations(modConfig.modResults);
    return modConfig;
  });

  // Step 2: Add Accessibility Service description string
  if (typeof withStringsXml === 'function') {
    config = withStringsXml(config, (modConfig) => {
      const resources = modConfig.modResults && modConfig.modResults.resources;
      if (resources) {
        resources.string = resources.string || [];
        const exists = resources.string.some(
          (s) => s.$ && s.$.name === 'instagram_blocker_accessibility_description'
        );
        if (!exists) {
          resources.string.push({
            $: { name: 'instagram_blocker_accessibility_description' },
            _: 'Project Moon Opal Shield: Monitors foreground apps to restrict Instagram Reels and social feeds during active Focus Lock sessions.',
          });
        }
      }
      return modConfig;
    });
  }

  // Step 3: Write XML resource & ensure Java native module files exist in prebuild output
  if (typeof withDangerousMod === 'function') {
    config = withDangerousMod(config, [
      'android',
      async (modConfig) => {
        const projectRoot = modConfig.modRequest.projectRoot;
        const platformRoot = modConfig.modRequest.platformProjectRoot;

        // Write @xml/instagram_blocker_accessibility_config.xml
        const xmlDir = path.join(platformRoot, 'app', 'src', 'main', 'res', 'xml');
        fs.mkdirSync(xmlDir, { recursive: true });
        const xmlFile = path.join(xmlDir, 'instagram_blocker_accessibility_config.xml');
        if (!fs.existsSync(xmlFile)) {
          fs.writeFileSync(xmlFile, ACCESSIBILITY_XML_CONTENT, 'utf8');
        }

        // Copy React Native bridge classes from native-modules/android if present
        const targetJavaDir = path.join(
          platformRoot,
          'app',
          'src',
          'main',
          'java',
          'com',
          'moon',
          'fitness'
        );
        fs.mkdirSync(targetJavaDir, { recursive: true });

        const rnBridgeDir = path.join(projectRoot, 'native-modules', 'android');
        ['InstagramBlockerModule.java', 'InstagramBlockerPackage.java'].forEach((fileName) => {
          const srcFile = path.join(rnBridgeDir, fileName);
          const dstFile = path.join(targetJavaDir, fileName);
          if (fs.existsSync(srcFile) && !fs.existsSync(dstFile)) {
            fs.copyFileSync(srcFile, dstFile);
          }
        });

        return modConfig;
      },
    ]);
  }

  // Step 4: Register InstagramBlockerPackage in MainApplication
  if (typeof withMainApplication === 'function') {
    config = withMainApplication(config, (modConfig) => {
      let contents = modConfig.modResults.contents || '';
      if (!contents.includes('InstagramBlockerPackage')) {
        if (contents.includes('PackageList(this).packages')) {
          // Kotlin or Java PackageList pattern
          contents = contents.replace(
            /PackageList\(this\)\.packages\.apply\s*\{/,
            'PackageList(this).packages.apply {\n              add(InstagramBlockerPackage())'
          );
          contents = contents.replace(
            /List<ReactPackage>\s+packages\s*=\s*new\s+PackageList\(this\)\.getPackages\(\);/,
            'List<ReactPackage> packages = new PackageList(this).getPackages();\n      packages.add(new InstagramBlockerPackage());'
          );
        }
        modConfig.modResults.contents = contents;
      }
      return modConfig;
    });
  }

  return config;
};

module.exports = withInstagramBlocker;

