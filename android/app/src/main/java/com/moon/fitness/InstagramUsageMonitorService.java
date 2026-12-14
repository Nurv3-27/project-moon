package com.moon.fitness;

import android.app.Service;
import android.content.Intent;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

/**
 * Background / Foreground UsageStatsManager monitor service.
 * Polls the current foreground package every 650ms when the Instagram Block is enabled.
 * If com.instagram.android is detected in the foreground, it immediately triggers
 * the full-screen SYSTEM_ALERT_WINDOW overlay and/or pushes the user back into Project Moon.
 */
public class InstagramUsageMonitorService extends Service {

    private static final long POLL_INTERVAL_MS = 650L;
    private Handler mHandler;
    private boolean mRunning = false;

    private final Runnable mPollRunnable = new Runnable() {
        @Override
        public void run() {
            if (!mRunning) return;
            try {
                if (InstagramBlockerManager.isBlockerEnabled(InstagramUsageMonitorService.this)) {
                    String currentPkg = InstagramBlockerManager.getForegroundPackageName(InstagramUsageMonitorService.this);
                    if (InstagramBlockerManager.INSTAGRAM_PACKAGE.equals(currentPkg)) {
                        InstagramBlockerManager.incrementBlockCount(InstagramUsageMonitorService.this);
                        InstagramBlockOverlayManager.enforceInstagramBlock(
                                InstagramUsageMonitorService.this,
                                currentPkg
                        );
                    }
                }
            } catch (Exception ignored) {
            }
            if (mRunning && mHandler != null) {
                mHandler.postDelayed(this, POLL_INTERVAL_MS);
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        mHandler = new Handler(Looper.getMainLooper());
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!mRunning) {
            mRunning = true;
            mHandler.post(mPollRunnable);
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        mRunning = false;
        if (mHandler != null) {
            mHandler.removeCallbacks(mPollRunnable);
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}

