package com.moon.fitness;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Full-screen SYSTEM_ALERT_WINDOW overlay & instant app redirector
 * that blocks com.instagram.android and pushes the athlete back into Project Moon.
 */
public class InstagramBlockOverlayManager {

    private static View sOverlayView = null;
    private static WindowManager sWindowManager = null;
    private static final Handler sMainHandler = new Handler(Looper.getMainLooper());
    private static long sLastTriggerTimeMs = 0L;
    private static final long TRIGGER_COOLDOWN_MS = 1200L;

    /**
     * Immediately pushes the user back into Project Moon and/or draws a full-screen
     * SYSTEM_ALERT_WINDOW blocking overlay on top of Instagram.
     */
    public static void enforceInstagramBlock(final Context context, final String detectedPackage) {
        if (context == null) return;
        long now = System.currentTimeMillis();
        if (now - sLastTriggerTimeMs < TRIGGER_COOLDOWN_MS) {
            return;
        }
        sLastTriggerTimeMs = now;

        final Context appContext = context.getApplicationContext();
        final String mode = InstagramBlockerManager.getBlockMode(appContext);

        sMainHandler.post(() -> {
            boolean canDrawOverlay = Build.VERSION.SDK_INT < Build.VERSION_CODES.M
                    || Settings.canDrawOverlays(appContext);

            // 1. If SYSTEM_ALERT_WINDOW permission is granted, draw the full-screen blocking overlay
            if (canDrawOverlay && ("overlay".equalsIgnoreCase(mode) || "both".equalsIgnoreCase(mode))) {
                showBlockingOverlay(appContext, detectedPackage);
            }

            // 2. Push the user back into Project Moon (or always if overlay permission is not granted)
            if ("redirect".equalsIgnoreCase(mode) || "both".equalsIgnoreCase(mode) || !canDrawOverlay) {
                pushBackToProjectMoon(appContext);
            }
        });
    }

    /**
     * Brings Project Moon (MainActivity) immediately to the foreground.
     */
    public static void pushBackToProjectMoon(Context context) {
        try {
            Intent launchIntent = new Intent(context, MainActivity.class);
            launchIntent.addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK
                            | Intent.FLAG_ACTIVITY_CLEAR_TOP
                            | Intent.FLAG_ACTIVITY_SINGLE_TOP
                            | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            );
            launchIntent.putExtra("blocked_package", InstagramBlockerManager.INSTAGRAM_PACKAGE);
            launchIntent.putExtra("from_instagram_blocker", true);
            context.startActivity(launchIntent);
        } catch (Exception ignored) {
        }
    }

    /**
     * Draws a full-screen SYSTEM_ALERT_WINDOW overlay blocking Instagram's feed/Reels.
     */
    public static synchronized void showBlockingOverlay(final Context context, String detectedPackage) {
        if (sOverlayView != null) {
            return; // Already visible
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(context)) {
            return;
        }

        try {
            sWindowManager = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
            if (sWindowManager == null) return;

            int overlayType = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE;

            WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    overlayType,
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_FULLSCREEN
                            | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                    PixelFormat.TRANSLUCENT
            );
            params.gravity = Gravity.CENTER;

            LinearLayout root = new LinearLayout(context);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setGravity(Gravity.CENTER);
            root.setBackgroundColor(Color.parseColor("#FA050508"));
            int padH = dpToPx(context, 28);
            int padV = dpToPx(context, 40);
            root.setPadding(padH, padV, padH, padV);

            // Card container
            LinearLayout card = new LinearLayout(context);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER);
            int cardPad = dpToPx(context, 24);
            card.setPadding(cardPad, cardPad, cardPad, cardPad);

            GradientDrawable cardBg = new GradientDrawable();
            cardBg.setColor(Color.parseColor("#0D0D12"));
            cardBg.setCornerRadius(dpToPx(context, 20));
            cardBg.setStroke(dpToPx(context, 1), Color.parseColor("#55E0506A"));
            card.setBackground(cardBg);

            // Kicker badge
            TextView kicker = new TextView(context);
            kicker.setText("PROJECT MOON • OPAL SHIELD ACTIVE");
            kicker.setTextColor(Color.parseColor("#E0506A"));
            kicker.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            kicker.setTypeface(Typeface.DEFAULT_BOLD);
            kicker.setGravity(Gravity.CENTER);
            kicker.setLetterSpacing(0.12f);

            // Title
            TextView title = new TextView(context);
            title.setText("Instagram Restricted");
            title.setTextColor(Color.WHITE);
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            title.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
            );
            titleLp.topMargin = dpToPx(context, 12);
            title.setLayoutParams(titleLp);

            // Description
            TextView desc = new TextView(context);
            desc.setText("Short-form video & social feeds ("
                    + (detectedPackage != null ? detectedPackage : "com.instagram.android")
                    + ") are locked by your active Focus Protocol.\n\nProtect your dopamine. Get back to your Odyssey.");
            desc.setTextColor(Color.parseColor("#A1A1AA"));
            desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            desc.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
            );
            descLp.topMargin = dpToPx(context, 12);
            descLp.bottomMargin = dpToPx(context, 24);
            desc.setLayoutParams(descLp);

            // Primary Action Button: Return to Project Moon
            Button returnBtn = new Button(context);
            returnBtn.setText("RETURN TO PROJECT MOON");
            returnBtn.setTextColor(Color.WHITE);
            returnBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            returnBtn.setTypeface(Typeface.DEFAULT_BOLD);
            returnBtn.setAllCaps(true);

            GradientDrawable btnBg = new GradientDrawable();
            btnBg.setColor(Color.parseColor("#E0506A"));
            btnBg.setCornerRadius(dpToPx(context, 12));
            returnBtn.setBackground(btnBg);

            LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dpToPx(context, 48)
            );
            returnBtn.setLayoutParams(btnLp);
            returnBtn.setOnClickListener(v -> {
                dismissOverlay();
                pushBackToProjectMoon(context);
            });

            card.addView(kicker);
            card.addView(title);
            card.addView(desc);
            card.addView(returnBtn);

            LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
            );
            root.addView(card, cardLp);

            sOverlayView = root;
            sWindowManager.addView(sOverlayView, params);
        } catch (Exception ignored) {
            sOverlayView = null;
        }
    }

    /**
     * Removes the blocking overlay if currently mounted.
     */
    public static synchronized void dismissOverlay() {
        if (sOverlayView != null && sWindowManager != null) {
            try {
                sWindowManager.removeViewImmediate(sOverlayView);
            } catch (Exception ignored) {
            } finally {
                sOverlayView = null;
            }
        }
    }

    private static int dpToPx(Context context, int dp) {
        return Math.round(dp * context.getResources().getDisplayMetrics().density);
    }
}

