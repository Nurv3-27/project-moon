package com.moon.fitness;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.Intent;
import android.graphics.Rect;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayDeque;
import java.util.Locale;

/**
 * Project Moon Reels blocker.
 *
 * Blocks only the Instagram Reels surface. Direct Messages, Home, Search and Profile keep working.
 *
 * Flow:
 *   1. Instagram window events arrive (TYPE_WINDOW_STATE_CHANGED / TYPE_WINDOW_CONTENT_CHANGED).
 *   2. Events are coalesced (content-changed events fire many times per second) and the
 *      visible node tree is scanned once per batch.
 *   3. Several independent signals are scored. A visible DM surface vetoes the block.
 *   4. On a Reels hit: GLOBAL_ACTION_BACK. A delayed re-check verifies we actually left Reels.
 *   5. If Reels is still on screen after 1 back + 2 retries inside a 1.5 s window
 *      (e.g. Instagram was opened straight into a shared Reel link), escalate to
 *      BlockOverlayActivity, then enter a cooldown so we don't fight the user in a loop.
 *
 * View IDs below are NOT a public API. Instagram renames them between releases, which is why
 * detection uses several signals and why DEBUG_UI_TREE exists: run `adb logcat -s MoonReelsBlocker`
 * while opening Reels / DMs to confirm the IDs on the user's installed Instagram version.
 */
public class InstagramBlockerAccessibilityService extends AccessibilityService {

    private static final String TAG = "MoonReelsBlocker";

    /**
     * Logs viewIdResourceName / className / contentDescription / isSelected for visible nodes
     * while Instagram is in front. Turn OFF for release builds: content descriptions can contain
     * usernames and message previews. (Node text is deliberately never logged.)
     */
    public static final boolean DEBUG_UI_TREE = true;

    private static final String IG_PACKAGE = InstagramBlockerManager.INSTAGRAM_PACKAGE;
    private static final String ID_PREFIX = IG_PACKAGE + ":id/";

    // ---------------------------------------------------------------------------------
    // Retry / cooldown tuning
    // ---------------------------------------------------------------------------------
    /** Window in which consecutive Reels detections count as "back didn't work". */
    private static final long RETRY_WINDOW_MS = 1500L;
    /** Retries after the first GLOBAL_ACTION_BACK before escalating (1 + 2 = 3 backs max). */
    private static final int MAX_BACK_RETRIES = 2;
    /** Delay before re-checking whether the back action actually left Reels. */
    private static final long VERIFY_DELAY_MS = 450L;
    /** Ignore detections this soon after a back press (the UI is still animating out). */
    private static final long MIN_BACK_INTERVAL_MS = 350L;
    /** After escalating, stay quiet for this long so we don't loop with the overlay. */
    private static final long ESCALATION_COOLDOWN_MS = 4000L;
    /** Coalescing delay for the flood of TYPE_WINDOW_CONTENT_CHANGED events. */
    private static final long CONTENT_CHANGE_DEBOUNCE_MS = 120L;

    // ---------------------------------------------------------------------------------
    // Tree scan limits (keep each scan cheap; Instagram's tree can be thousands of nodes)
    // ---------------------------------------------------------------------------------
    private static final int MAX_NODES = 900;
    private static final int MAX_DEPTH = 45;
    private static final long DEBUG_DUMP_INTERVAL_MS = 2000L;

    // ---------------------------------------------------------------------------------
    // Detection vocabulary. Matched against the part after "com.instagram.android:id/".
    // Instagram calls Reels "clips" internally. Verify against DEBUG_UI_TREE output.
    // ---------------------------------------------------------------------------------
    /** Bottom-nav Reels tab. Counts only when the node isSelected(). */
    private static final String[] REELS_TAB_IDS = {
            "clips_tab", "reels_tab"
    };
    /** Containers that only exist on the Reels / clips viewer surface. */
    private static final String[] REELS_CONTAINER_IDS = {
            "clips_viewer_view_pager",
            "clips_viewer_container",
            "clips_viewer_fragment_container",
            "clips_video_container",
            "clips_ufi_component",
            "clips_author_info_component",
            "clips_media_component"
    };
    /** Surfaces that must never be blocked (Direct inbox, threads, composer). */
    private static final String[] DM_ID_FRAGMENTS = {
            "direct_inbox",
            "direct_thread",
            "direct_message",
            "row_thread",
            "thread_title",
            "row_thread_composer",
            "message_list"
    };
    /** Window class names (from TYPE_WINDOW_STATE_CHANGED) that indicate Direct. */
    private static final String[] DM_WINDOW_CLASS_FRAGMENTS = {
            "direct", "inbox", "thread"
    };

    // Scores: strong signals = 2, weak = 1. Block when total >= BLOCK_THRESHOLD.
    private static final int SCORE_TAB_SELECTED = 2;
    private static final int SCORE_REELS_CONTAINER = 2;
    private static final int SCORE_VERTICAL_PAGER = 1;
    private static final int SCORE_FULLSCREEN_VIDEO = 1;
    private static final int BLOCK_THRESHOLD = 2;

    private final Handler mHandler = new Handler(Looper.getMainLooper());

    // Retry state (main thread only).
    private long mWindowStartMs = 0L;
    private int mBackAttemptsInWindow = 0;
    private long mLastBackMs = 0L;
    private long mCooldownUntilMs = 0L;
    private long mLastDebugDumpMs = 0L;

    /** Last Instagram Activity/Fragment class seen in TYPE_WINDOW_STATE_CHANGED. */
    private String mLastWindowClass = "";

    private final Runnable mEvaluateRunnable = this::evaluateActiveWindow;
    private final Runnable mVerifyRunnable = this::verifyAfterBack;

    // =================================================================================
    // Lifecycle
    // =================================================================================

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        // Mirror accessibility_service_config.xml at runtime so the config can't silently drift.
        AccessibilityServiceInfo info = getServiceInfo();
        if (info == null) info = new AccessibilityServiceInfo();
        info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                | AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED;
        info.packageNames = new String[]{IG_PACKAGE};
        info.feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC;
        info.notificationTimeout = 100;
        // REPORT_VIEW_IDS: populate viewIdResourceName.
        // INCLUDE_NOT_IMPORTANT_VIEWS: keep layout containers (ViewPager, RecyclerView) in the tree,
        // otherwise the pager/container signals disappear.
        info.flags = AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
                | AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS;
        setServiceInfo(info);

        AccessibilityStatusHelper.markServiceConnected(true);
        Log.i(TAG, "Reels blocker connected (DEBUG_UI_TREE=" + DEBUG_UI_TREE + ")");
    }

    @Override
    public boolean onUnbind(Intent intent) {
        AccessibilityStatusHelper.markServiceConnected(false);
        mHandler.removeCallbacksAndMessages(null);
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        AccessibilityStatusHelper.markServiceConnected(false);
        mHandler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override
    public void onInterrupt() {
        // Required override; we provide no spoken/haptic feedback to interrupt.
    }

    // =================================================================================
    // Event intake
    // =================================================================================

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;
        CharSequence pkg = event.getPackageName();
        if (pkg == null || !IG_PACKAGE.contentEquals(pkg)) return;

        AccessibilityStatusHelper.heartbeat();
        if (!InstagramBlockerManager.isBlockerEnabled(this)) return;

        int type = event.getEventType();
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            CharSequence cls = event.getClassName();
            mLastWindowClass = cls != null ? cls.toString() : "";
            if (DEBUG_UI_TREE) Log.d(TAG, "WINDOW_STATE_CHANGED class=" + mLastWindowClass);
            // Screen transitions are rare and important: evaluate right away.
            mHandler.removeCallbacks(mEvaluateRunnable);
            mHandler.post(mEvaluateRunnable);
        } else if (type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            // Content changes fire constantly while video plays; coalesce them.
            mHandler.removeCallbacks(mEvaluateRunnable);
            mHandler.postDelayed(mEvaluateRunnable, CONTENT_CHANGE_DEBOUNCE_MS);
        }
    }

    // =================================================================================
    // Evaluation + retry state machine
    // =================================================================================

    private void evaluateActiveWindow() {
        long now = System.currentTimeMillis();
        if (now < mCooldownUntilMs) return;

        Detection d = scanActiveWindow();
        if (d == null || !d.isInstagram) return;

        if (d.isReels()) {
            onReelsDetected(now, d);
        } else if (now - mWindowStartMs > RETRY_WINDOW_MS) {
            // Clean exit from Reels: forget old attempts.
            mBackAttemptsInWindow = 0;
        }
    }

    /** Runs VERIFY_DELAY_MS after a back press, even if Instagram sends no new events. */
    private void verifyAfterBack() {
        long now = System.currentTimeMillis();
        if (now < mCooldownUntilMs) return;
        Detection d = scanActiveWindow();
        if (d != null && d.isInstagram && d.isReels()) {
            if (DEBUG_UI_TREE) Log.d(TAG, "Verify: still on Reels after back -> " + d);
            onReelsDetected(now, d);
        } else if (DEBUG_UI_TREE) {
            Log.d(TAG, "Verify: left Reels successfully");
        }
    }

    private void onReelsDetected(long now, Detection d) {
        // Back is still animating; let the scheduled verify handle it.
        if (now - mLastBackMs < MIN_BACK_INTERVAL_MS) return;

        // Start a fresh retry window if the last one expired.
        if (now - mWindowStartMs > RETRY_WINDOW_MS) {
            mWindowStartMs = now;
            mBackAttemptsInWindow = 0;
        }

        if (mBackAttemptsInWindow <= MAX_BACK_RETRIES) {
            boolean ok = performGlobalAction(GLOBAL_ACTION_BACK);
            mBackAttemptsInWindow++;
            mLastBackMs = now;
            Log.i(TAG, "Reels detected (" + d + ") -> GLOBAL_ACTION_BACK attempt "
                    + mBackAttemptsInWindow + "/" + (MAX_BACK_RETRIES + 1) + " ok=" + ok);
            if (mBackAttemptsInWindow == 1) {
                InstagramBlockerManager.incrementBlockCount(this);
            }
            mHandler.removeCallbacks(mVerifyRunnable);
            mHandler.postDelayed(mVerifyRunnable, VERIFY_DELAY_MS);
        } else {
            escalate(d);
            mBackAttemptsInWindow = 0;
            mWindowStartMs = 0L;
            mCooldownUntilMs = now + ESCALATION_COOLDOWN_MS;
        }
    }

    /** Back didn't work (deep-linked Reel, broken back stack): cover Instagram with Moon. */
    private void escalate(Detection d) {
        Log.w(TAG, "Back failed " + (MAX_BACK_RETRIES + 1) + "x in " + RETRY_WINDOW_MS
                + "ms -> escalating to BlockOverlayActivity (" + d + ")");
        mHandler.removeCallbacks(mVerifyRunnable);
        try {
            Intent i = new Intent(this, BlockOverlayActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_NO_ANIMATION);
            i.putExtra(BlockOverlayActivity.EXTRA_REASON, "reels");
            // Bound AccessibilityServices are exempt from Android 10+ background activity limits.
            startActivity(i);
        } catch (Exception e) {
            Log.e(TAG, "BlockOverlayActivity launch failed, falling back to Moon foreground", e);
            InstagramBlockOverlayManager.pushBackToProjectMoon(this);
        }
    }

    // =================================================================================
    // Tree scan + signal scoring
    // =================================================================================

    /** Scans the active window once; returns null if there is no window to read. */
    private Detection scanActiveWindow() {
        AccessibilityNodeInfo root;
        try {
            root = getRootInActiveWindow();
        } catch (Exception e) {
            return null;
        }
        if (root == null) return null;

        Detection d = new Detection();
        CharSequence rootPkg = root.getPackageName();
        d.isInstagram = rootPkg != null && IG_PACKAGE.contentEquals(rootPkg);
        if (!d.isInstagram) {
            recycle(root);
            return d;
        }

        // Window-class veto: Direct activities/fragments.
        String cls = mLastWindowClass.toLowerCase(Locale.ROOT);
        for (String frag : DM_WINDOW_CLASS_FRAGMENTS) {
            if (cls.contains(frag)) {
                d.dmVisible = true;
                d.dmReason = "windowClass=" + mLastWindowClass;
                break;
            }
        }

        DisplayMetrics dm = getResources().getDisplayMetrics();
        int screenW = dm.widthPixels;
        int screenH = dm.heightPixels;

        long now = System.currentTimeMillis();
        boolean dump = DEBUG_UI_TREE && (now - mLastDebugDumpMs >= DEBUG_DUMP_INTERVAL_MS);
        if (dump) {
            mLastDebugDumpMs = now;
            Log.d(TAG, "---- UI tree dump (windowClass=" + mLastWindowClass + ") ----");
        }

        // Iterative DFS with explicit recycling of every node we obtain.
        ArrayDeque<AccessibilityNodeInfo> stack = new ArrayDeque<>();
        ArrayDeque<Integer> depths = new ArrayDeque<>();
        stack.push(root);
        depths.push(0);
        int visited = 0;
        Rect bounds = new Rect();

        while (!stack.isEmpty()) {
            AccessibilityNodeInfo node = stack.pop();
            int depth = depths.pop();
            visited++;
            try {
                if (node.isVisibleToUser()) {
                    inspectNode(node, d, bounds, screenW, screenH);
                    if (dump) logNode(node, depth);
                }
                if (visited < MAX_NODES && depth < MAX_DEPTH) {
                    for (int i = node.getChildCount() - 1; i >= 0; i--) {
                        AccessibilityNodeInfo child = node.getChild(i);
                        if (child != null) {
                            stack.push(child);
                            depths.push(depth + 1);
                        }
                    }
                }
            } catch (Exception ignored) {
                // Nodes can go stale mid-scan when Instagram re-renders; skip them.
            } finally {
                recycle(node);
            }
        }

        if (dump) Log.d(TAG, "---- end dump: " + visited + " nodes, decision=" + d + " ----");
        return d;
    }

    /** Applies every detection signal to one visible node. */
    private void inspectNode(AccessibilityNodeInfo node, Detection d, Rect bounds, int screenW, int screenH) {
        String id = shortId(node.getViewIdResourceName());
        String className = node.getClassName() != null ? node.getClassName().toString() : "";

        if (!id.isEmpty()) {
            // DM veto: any visible Direct surface means "leave the user alone".
            for (String frag : DM_ID_FRAGMENTS) {
                if (id.contains(frag)) {
                    d.dmVisible = true;
                    if (d.dmReason == null) d.dmReason = "id=" + id;
                    break;
                }
            }

            // Signal A: Reels bottom-nav tab is the selected tab.
            if (!d.tabSelected && node.isSelected()) {
                for (String tab : REELS_TAB_IDS) {
                    if (id.equals(tab)) {
                        d.tabSelected = true;
                        break;
                    }
                }
            }

            // Signal B: a Reels-only container is visible.
            if (!d.reelsContainer) {
                for (String c : REELS_CONTAINER_IDS) {
                    if (id.equals(c)) {
                        d.reelsContainer = true;
                        d.containerId = id;
                        break;
                    }
                }
            }
        }

        node.getBoundsInScreen(bounds);
        boolean fullScreen = bounds.width() >= screenW * 0.9f && bounds.height() >= screenH * 0.8f;

        // Signal C: full-screen, scrollable, VERTICAL pager (Reels swipes up/down; Stories and
        // carousels swipe sideways, so horizontal pagers are ignored to avoid false positives).
        if (!d.verticalPager && fullScreen && node.isScrollable() && looksLikePager(className)
                && isVerticalCollection(node)) {
            d.verticalPager = true;
        }

        // Signal D: full-screen video surface (often pruned from the tree, so it's a weak bonus).
        if (!d.fullScreenVideo && fullScreen
                && (className.endsWith("TextureView") || className.endsWith("SurfaceView")
                || className.toLowerCase(Locale.ROOT).contains("video"))) {
            d.fullScreenVideo = true;
        }
    }

    private static boolean looksLikePager(String className) {
        return className.endsWith("ViewPager2")
                || className.endsWith("ViewPager")
                || className.endsWith("RecyclerView");
    }

    /**
     * ViewPager2/RecyclerView expose CollectionInfo: a vertical list reports columnCount <= 1
     * with multiple (or unknown, -1) rows. A horizontal one reports rowCount == 1.
     */
    private static boolean isVerticalCollection(AccessibilityNodeInfo node) {
        AccessibilityNodeInfo.CollectionInfo ci = node.getCollectionInfo();
        if (ci == null) return false;
        return ci.getColumnCount() <= 1 && ci.getRowCount() != 1;
    }

    private static String shortId(String fullId) {
        if (fullId == null) return "";
        return fullId.startsWith(ID_PREFIX) ? fullId.substring(ID_PREFIX.length()) : fullId;
    }

    private static void logNode(AccessibilityNodeInfo node, int depth) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(depth, 30); i++) sb.append("  ");
        sb.append("id=").append(node.getViewIdResourceName())
                .append(" class=").append(node.getClassName())
                .append(" desc=").append(node.getContentDescription())
                .append(" selected=").append(node.isSelected());
        Log.d(TAG, sb.toString());
    }

    @SuppressWarnings("deprecation")
    private static void recycle(AccessibilityNodeInfo node) {
        // recycle() is a no-op from API 33 but still required on older versions to avoid leaks.
        if (node != null && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            try {
                node.recycle();
            } catch (Exception ignored) {
            }
        }
    }

    /** Result of one scan. */
    private static final class Detection {
        boolean isInstagram;
        boolean dmVisible;
        String dmReason;
        boolean tabSelected;
        boolean reelsContainer;
        String containerId;
        boolean verticalPager;
        boolean fullScreenVideo;

        int score() {
            int s = 0;
            if (tabSelected) s += SCORE_TAB_SELECTED;
            if (reelsContainer) s += SCORE_REELS_CONTAINER;
            if (verticalPager) s += SCORE_VERTICAL_PAGER;
            if (fullScreenVideo) s += SCORE_FULLSCREEN_VIDEO;
            return s;
        }

        /** DM veto always wins, so messaging (and reels opened inside a thread's UI) stays usable. */
        boolean isReels() {
            return !dmVisible && score() >= BLOCK_THRESHOLD;
        }

        @Override
        public String toString() {
            return "score=" + score()
                    + " tab=" + tabSelected
                    + " container=" + (reelsContainer ? containerId : "no")
                    + " vPager=" + verticalPager
                    + " video=" + fullScreenVideo
                    + " dm=" + (dmVisible ? dmReason : "no")
                    + " -> " + (isReels() ? "BLOCK" : "allow");
        }
    }
}
