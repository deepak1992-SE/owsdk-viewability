/*
 * PubMatic Inc. ("PubMatic") CONFIDENTIAL
 * Unpublished Copyright (c) 2006-2026 PubMatic, All Rights Reserved.
 *
 * NOTICE:  All information contained herein is, and remains the property of PubMatic. The intellectual and technical concepts contained
 * herein are proprietary to PubMatic and may be covered by U.S. and Foreign Patents, patents in process, and are protected by trade secret or copyright law.
 * Dissemination of this information or reproduction of this material is strictly forbidden unless prior written permission is obtained
 * from PubMatic.  Access to the source code contained herein is hereby forbidden to anyone except current PubMatic employees, managers or contractors who have executed
 * Confidentiality and Non-disclosure agreements explicitly covering such access or to such other persons whom are directly authorized by PubMatic to access the source code and are subject to confidentiality and nondisclosure obligations with respect to the source code.
 *
 * The copyright notice above does not evidence any actual or intended publication or disclosure  of  this source code, which includes
 * information that is confidential and/or proprietary, and is a trade secret, of  PubMatic.   ANY REPRODUCTION, MODIFICATION, DISTRIBUTION, PUBLIC  PERFORMANCE,
 * OR PUBLIC DISPLAY OF OR THROUGH USE  OF THIS  SOURCE CODE  WITHOUT  THE EXPRESS WRITTEN CONSENT OF PUBMATIC IS STRICTLY PROHIBITED, AND IN VIOLATION OF APPLICABLE
 * LAWS AND INTERNATIONAL TREATIES.  THE RECEIPT OR POSSESSION OF  THIS SOURCE CODE AND/OR RELATED INFORMATION DOES NOT CONVEY OR IMPLY ANY RIGHTS
 * TO REPRODUCE, DISCLOSE OR DISTRIBUTE ITS CONTENTS, OR TO MANUFACTURE, USE, OR SELL ANYTHING THAT IT  MAY DESCRIBE, IN WHOLE OR IN PART.
 */
package com.pubmatic.openwrap.app;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;

import com.google.android.gms.ads.AdSize;
import com.pubmatic.sdk.common.OpenWrapSDK;
import com.pubmatic.sdk.common.POBError;
import com.pubmatic.sdk.common.models.POBApplicationInfo;
import com.pubmatic.sdk.openwrap.banner.POBBannerView;
import com.pubmatic.sdk.openwrap.core.POBImpression;
import com.pubmatic.sdk.openwrap.eventhandler.dfp.DFPBannerEventHandler;
import com.pubmatic.openwrap.app.db.ViewabilityDatabase;
import com.pubmatic.openwrap.app.db.ViewabilityRecord;

import java.io.InputStream;
import java.net.MalformedURLException;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

public class DFPBannerActivity extends AppCompatActivity implements LoggerListener {

    private static final String TAG = "DFPBannerActivity";

    /**
     * Log tag used for all OpenRTB bid-request related output.
     * Filter Logcat by "OW_ORTB" to see only metric / impression signals.
     */
    private static final String OW_ORTB = "OW_ORTB";

    // ── Ad unit definitions ───────────────────────────────────────────────────
    private static final String OW_BANNER  = "/15671365/pm_sdk/PMSDK-Demo-App-Banner";
    private static final String DFP_BANNER = "/15671365/pm_sdk/PMSDK-Demo-App-Banner";

    private static final String OW_MREC_1  = "/15671365/hk-2026-dk-APP";
    private static final String DFP_MREC_1 = "/15671365/hk-2026-dk-APP";

    private static final String OW_MREC_2  = "/15671365/hk-2026-dk-APP-1";
    private static final String DFP_MREC_2 = "/15671365/hk-2026-dk-APP-1";

    private static final String OW_MREC_3  = "/15671365/hk-2026-dk-APP-2";
    private static final String DFP_MREC_3 = "/15671365/hk-2026-dk-APP-2";

    // MRC thresholds live in OmidEventBridge — only vendor label needed here
    private static final String VIEWABILITY_VENDOR = "pubmatic-omid-derived";

    // ── Views ─────────────────────────────────────────────────────────────────
    private final List<POBBannerView> allBanners = new ArrayList<>();
    private TextView logTextView;
    private ScrollView logScrollView;
    private ScrollView articleScrollView;

    // Shared handler for MRC 1-second timers and simulation sequencing
    private final Handler viewabilityHandler = new Handler(Looper.getMainLooper());

    // Room database — replaces SharedPreferences for viewability persistence
    private ViewabilityDatabase db;
    private ViewabilityStore store;

    // ── Session simulator ─────────────────────────────────────────────────────
    private static final int SIMULATION_SESSIONS = 10;
    private final Random random = new Random();
    private boolean isSimulating = false;

    // Bridge references stored so simulation can post synthetic OM events → source=omid
    private final Map<String, OmidEventBridge> slotBridges = new HashMap<>();

    /**
     * Ad units in layout order (top → bottom).
     * The scroll fraction is the approximate position of each slot as a fraction
     * of total page height — used to decide whether a simulated user "reached" it.
     */
    private static final String[] SIM_AD_UNITS = {
            OW_BANNER,  // ~5%  of page — always reached
            OW_MREC_1,  // ~25% of page
            OW_MREC_2,  // ~45% of page
            OW_MREC_3,  // ~65% of page
    };
    private static final float[] SIM_SLOT_DEPTH = { 0.05f, 0.25f, 0.45f, 0.65f };

    // ── Lifecycle ─────────────────────────────────────────────────────────────

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_dfp_wrapper);

        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        toolbar.setTitle(R.string.banner_title);

        logTextView      = findViewById(R.id.ad_event_logs);
        logScrollView    = findViewById(R.id.log_scroll);
        articleScrollView = findViewById(R.id.article_scroll);
        Logger.registerLoggerListener(this);

        findViewById(R.id.btn_clear_logs).setOnClickListener(v -> logTextView.setText(""));
        findViewById(R.id.btn_simulate).setOnClickListener(v -> startSimulation());

        db    = ViewabilityDatabase.get(this);
        store = new ViewabilityStore(db);

        POBApplicationInfo appInfo = new POBApplicationInfo();
        try {
            appInfo.setStoreURL(new URL(
                    "https://play.google.com/store/apps/details?id=com.example.android&hl=en"));
        } catch (MalformedURLException e) {
            Logger.log(Logger.LogType.ERROR, Constants.TAG_OWSDK,
                    "Failed to set Store URL, " + e.getMessage());
        }
        OpenWrapSDK.setApplicationInfo(appInfo);

        // Print the current DB snapshot so the log panel shows real rates on launch
        logDbSnapshot();

        // Initialise all ad slots — each reads its viewability history from Room
        // and attaches it to the bid request as imp.metric before loadAd() fires.
        initAndLoad(R.id.banner,        OW_BANNER,  DFP_BANNER,  AdSize.BANNER);
        initAndLoad(R.id.banner_mrec_1, OW_MREC_1,  DFP_MREC_1,  AdSize.MEDIUM_RECTANGLE);
        initAndLoad(R.id.banner_mrec_2, OW_MREC_2,  DFP_MREC_2,  AdSize.MEDIUM_RECTANGLE);
        initAndLoad(R.id.banner_mrec_3, OW_MREC_3,  DFP_MREC_3,  AdSize.MEDIUM_RECTANGLE);
    }

    /**
     * Prints all DB rows to the OW_ORTB log panel at startup.
     * In Android Studio you can also inspect the live DB directly via:
     *   View > Tool Windows > App Inspection > Database Inspector > ow_viewability.db
     */
    private void logDbSnapshot() {
        List<ViewabilityRecord> all = db.viewabilityDao().getAll();
        Logger.log(Logger.LogType.INFO, OW_ORTB,
                "════ Room DB snapshot (" + all.size() + " slots) ════");
        Logger.log(Logger.LogType.INFO, OW_ORTB,
                String.format("  %-35s %6s  %s", "Ad Unit", "Rate", "Impressions"));
        Logger.log(Logger.LogType.INFO, OW_ORTB,
                "  " + repeat("─", 55));
        for (ViewabilityRecord r : all) {
            Logger.log(Logger.LogType.INFO, OW_ORTB,
                    String.format("  %-35s %5.1f%%  %d/%d",
                            shortLabel(r.adUnitId),
                            r.getRate() * 100,
                            r.viewableImpressions,
                            r.totalImpressions));
        }
        Logger.log(Logger.LogType.INFO, OW_ORTB,
                "  " + repeat("═", 55));
    }

    /**
     * Prints the full two-entry imp.metric payload (per doc page 12) for every slot.
     * Entry 0: OM SDK support flag  (vendor:"omid", value:1.0)
     * Entry 1: computed rate        (vendor:"pubmatic-omid-derived", value:<rate>)
     */
    private void logImpMetricPayload() {
        Logger.log(Logger.LogType.INFO, OW_ORTB,
                "┌─ imp.metric payload (OM + Native) ─────────────────────────");
        for (String adUnit : SIM_AD_UNITS) {
            ViewabilityRecord r = db.viewabilityDao().getByAdUnit(adUnit);
            String label = String.format("│  %-24s", shortLabel(adUnit));
            Logger.log(Logger.LogType.INFO, OW_ORTB,
                    label + " [0] {type:viewability, value:1.0, vendor:omid}");
            if (r == null || r.totalImpressions == 0) {
                Logger.log(Logger.LogType.INFO, OW_ORTB,
                        label + " [1] (no OM data yet — skipped)");
            } else {
                Logger.log(Logger.LogType.INFO, OW_ORTB,
                        label + " [1] {type:viewability"
                        + ", value:" + String.format("%.4f", r.getRate())
                        + ", vendor:" + VIEWABILITY_VENDOR
                        + ", ext:{data_source:omid-impression-events}}"
                        + "  (" + r.viewableImpressions + "/" + r.totalImpressions + ")");
            }
        }
        Logger.log(Logger.LogType.INFO, OW_ORTB,
                "└────────────────────────────────────────────────────────────");
    }

    private static String repeat(String ch, int n) {
        StringBuilder sb = new StringBuilder(n);
        for (int i = 0; i < n; i++) sb.append(ch);
        return sb.toString();
    }

    // ── Session simulator ─────────────────────────────────────────────────────

    /**
     * Runs SIMULATION_SESSIONS back-to-back simulated user sessions.
     *
     * Each session gets two random behavioural parameters:
     *
     *   readDepth  [0.15 – 1.0]  — fraction of the page the user scrolls through.
     *              Users who only reach 30% of the page never see MREC 3 or 4.
     *
     *   speedFactor [0.2 – 1.0] — reading pace.
     *              0.2 = fast skimmer (rarely dwells ≥1 s on any ad)
     *              1.0 = slow reader  (almost always meets the MRC time threshold)
     *
     * Viewability for each slot is decided by:
     *   1. Did the user scroll far enough to reach the slot?  (readDepth >= slotDepth)
     *   2. Did they dwell long enough?                         (speedFactor + noise)
     *
     * The ScrollView visually tracks the simulated scroll position so you can watch
     * the page move during the simulation.
     */
    private void startSimulation() {
        if (isSimulating) return;
        isSimulating = true;
        findViewById(R.id.btn_simulate).setEnabled(false);

        Logger.log(Logger.LogType.INFO, OW_ORTB,
                "▶ Starting " + SIMULATION_SESSIONS + "-session auto-simulation");
        runSession(0);
    }

    private void runSession(int sessionIndex) {
        if (sessionIndex >= SIMULATION_SESSIONS) {
            // All sessions done
            isSimulating = false;
            viewabilityHandler.post(() -> {
                findViewById(R.id.btn_simulate).setEnabled(true);
                articleScrollView.smoothScrollTo(0, 0); // scroll back to top
            });
            Logger.log(Logger.LogType.INFO, OW_ORTB,
                    "■ Simulation complete — " + SIMULATION_SESSIONS + " sessions");
            logDbSnapshot();
            logImpMetricPayload();
            return;
        }

        // ── Generate this session's user profile ──────────────────────────────
        // readDepth: how far down the page the user scrolls (15% – 100%)
        float readDepth   = 0.15f + random.nextFloat() * 0.85f;
        // speedFactor: reading pace — low = fast skimmer, high = slow reader
        float speedFactor = 0.20f + random.nextFloat() * 0.80f;

        String pace = speedFactor >= 0.65f ? "slow" : speedFactor >= 0.40f ? "medium" : "fast";
        Logger.log(Logger.LogType.INFO, OW_ORTB,
                "── Session " + (sessionIndex + 1) + "/" + SIMULATION_SESSIONS
                + "  scrollDepth=" + String.format("%.0f%%", readDepth * 100)
                + "  pace=" + pace + " (" + String.format("%.2f", speedFactor) + ")");

        // Process each ad slot sequentially with a delay that mimics scroll time
        processSlot(sessionIndex, 0, readDepth, speedFactor);
    }

    private void processSlot(int sessionIndex, int slotIndex,
                              float readDepth, float speedFactor) {
        if (slotIndex >= SIM_AD_UNITS.length) {
            // All slots done for this session — print the updated imp.metric values
            logImpMetricPayload();
            // Pause briefly then start the next session
            viewabilityHandler.postDelayed(() -> runSession(sessionIndex + 1), 800);
            return;
        }

        String adUnit      = SIM_AD_UNITS[slotIndex];
        float  slotDepth   = SIM_SLOT_DEPTH[slotIndex];
        boolean userReached = readDepth >= slotDepth;

        // ── Scroll the article view to this slot's approximate position ────────
        if (userReached && articleScrollView != null) {
            articleScrollView.post(() -> {
                int totalHeight = articleScrollView.getChildAt(0).getHeight();
                articleScrollView.smoothScrollTo(0, (int)(totalHeight * slotDepth));
            });
        }

        // ── Determine viewability for this slot ───────────────────────────────
        boolean viewable = false;
        String  reason;

        if (!userReached) {
            reason = "not reached (depth " + String.format("%.0f%%", readDepth * 100)
                    + " < slot " + String.format("%.0f%%", slotDepth * 100) + ")";
        } else {
            // Base probability driven by reading speed.
            // Fast scrollers (speedFactor ~0.2) have ~35% viewability chance.
            // Slow readers  (speedFactor ~1.0) have ~90% viewability chance.
            // Add a small random jitter so consecutive sessions don't all match.
            float probability = 0.25f + (speedFactor * 0.65f) + (random.nextFloat() * 0.10f - 0.05f);
            viewable = random.nextFloat() < probability;
            reason   = "p=" + String.format("%.2f", probability)
                    + (viewable ? " → VIEWABLE ✓" : " → NOT VIEWABLE ✗");
        }

        OmidEventBridge bridge = slotBridges.get(adUnit);
        boolean useOmidPath = viewable && bridge != null;

        // When routing through the OM bridge (viewable=true), dwell must exceed
        // the MRC 1s timer so source=omid fires before advancing to the next slot.
        long dwellMs = userReached
                ? (useOmidPath ? 1400L : (long)(200 + speedFactor * 900))
                : 80;

        boolean finalViewable = viewable;
        String  finalReason   = reason;

        viewabilityHandler.postDelayed(() -> {
            Logger.log(Logger.LogType.INFO, OW_ORTB,
                    "  [" + shortLabel(adUnit) + "] " + finalReason);

            if (useOmidPath) {
                // Synthetic OM events → real MRC 1s timer → store.record(..., "omid")
                long now = System.currentTimeMillis();
                String impJson  = "{\"type\":\"omidEvent\",\"data\":{\"event\":"
                        + "{\"type\":\"impression\",\"timestamp\":" + now
                        + ",\"data\":{}}}}";
                String geomJson = "{\"type\":\"omidEvent\",\"data\":{\"event\":"
                        + "{\"type\":\"geometryChange\",\"timestamp\":" + now
                        + ",\"data\":{\"adView\":{\"percentageInView\":100.0}}}}}";
                bridge.onOmidEvent(impJson);   // resets MRC state
                bridge.onOmidEvent(geomJson);  // starts 1s timer → source=omid
            } else {
                store.record(adUnit, finalViewable, "omid");
            }

            processSlot(sessionIndex, slotIndex + 1, readDepth, speedFactor);
        }, dwellMs);
    }

    private void initAndLoad(int viewId, String owAdUnit, String dfpAdUnit, AdSize adSize) {
        POBBannerView view = findViewById(viewId);
        view.init(Constants.PUB_ID, Constants.PROFILE_ID, owAdUnit,
                new DFPBannerEventHandler(this, dfpAdUnit, adSize));

        attachViewabilityMetric(view, owAdUnit);

        view.setListener(new BannerListener(owAdUnit));
        view.loadAd();
        allBanners.add(view);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        viewabilityHandler.removeCallbacksAndMessages(null);
        for (POBBannerView v : allBanners) {
            if (v != null) v.destroy();
        }
        Logger.removeLoggerListener(this);
    }

    // ── Viewability: bid-request side (OW_ORTB logging) ──────────────────────

    /**
     * Reads the OM-derived viewability rate from Room and attaches it to the impression object.
     *
     * HOW THE SIGNAL TRAVELS IN THE BID REQUEST
     * ─────────────────────────────────────────
     * Ideal (OpenRTB 2.x doc, page 12):
     *   imp.metric = [
     *     { "type":"viewability", "value":1.0,  "vendor":"omid" },          // OM SDK support flag
     *     { "type":"viewability", "value":0.76, "vendor":"pubmatic-omid-derived",
     *       "ext":{ "lookback_hours":168, "model_version":"v1.0",
     *               "data_source":"omid-impression-events" } }
     *   ]
     *
     * Actual (SDK v4.12.0 bridge — no setMetric() API exists):
     *   POBImpression.setCustomParam() → dctr keyword in bid request
     *   imp.ext.bidder.pubmatic.keywords[0] = { key:"dctr", value:[...] }
     *
     * Data source: Room DB populated by OmidEventBridge receiving OM SDK geometry events.
     */
    private void attachViewabilityMetric(POBBannerView view, String owAdUnit) {
        ViewabilityRecord record = db.viewabilityDao().getByAdUnit(owAdUnit);
        float rate = (record != null) ? record.getRate() : -1f;

        Logger.log(Logger.LogType.INFO, OW_ORTB,
                "──────────────────────────────────────────");
        Logger.log(Logger.LogType.INFO, OW_ORTB,
                "Building bid request for: " + owAdUnit);

        // Entry 1: OM SDK support flag — always present once OM is active (banner.api=[7])
        Logger.log(Logger.LogType.INFO, OW_ORTB,
                "  metric[0] → {type:viewability, value:1.0, vendor:omid}");

        if (rate < 0f) {
            Logger.log(Logger.LogType.INFO, OW_ORTB,
                    "  metric[1] → (no OM history yet — skipped)");
            return;
        }

        // Entry 2: computed rate from OM SDK geometry events (doc page 12)
        String idealMetric1 = "{\"type\":\"viewability\",\"value\":1.0,\"vendor\":\"omid\"}";
        String idealMetric2 = "{\"type\":\"viewability\",\"value\":"
                + String.format("%.4f", rate)
                + ",\"vendor\":\"" + VIEWABILITY_VENDOR + "\""
                + ",\"ext\":{\"lookback_hours\":168,\"model_version\":\"v1.0\""
                + ",\"data_source\":\"omid-impression-events\"}}";

        Logger.log(Logger.LogType.INFO, OW_ORTB,
                "  metric[1] → " + idealMetric2);
        Logger.log(Logger.LogType.INFO, OW_ORTB,
                "  source    → Room DB / OM events ("
                + record.viewableImpressions + "/" + record.totalImpressions + " viewable)");

        // dctr bridge: only available channel in SDK v4.12.0
        String dctrValue = "omid_supported=1"
                + "|viewability_rate=" + String.format("%.4f", rate)
                + "|viewability_vendor=" + VIEWABILITY_VENDOR
                + "|data_source=omid-impression-events";

        Logger.log(Logger.LogType.INFO, OW_ORTB,
                "  dctr      → " + dctrValue);

        POBImpression impression = view.getImpression();
        if (impression != null) {
            Map<String, List<String>> params = new HashMap<>();
            params.put("dctr", Collections.singletonList(dctrValue));
            impression.setCustomParam(params);
            Logger.log(Logger.LogType.INFO, OW_ORTB,
                    "  status    → ATTACHED via dctr ✓  (imp.metric needs new SDK API)");
        }
    }

    // ── Viewability: OM + Native bridge injection ─────────────────────────────

    /**
     * Injects OmidEventBridge into every WebView found inside POBBannerView.
     *
     * For 320x50 slots, OpenWrap renders in its own WebView — one WebView found.
     * For 300x250 MREC slots, GAM's DFPBannerEventHandler wraps an AdManagerAdView
     * which has its own internal WebView; POBBannerView may contain both an outer
     * shell WebView AND GAM's inner WebView. We inject into ALL of them so the
     * correct one (whichever has the OM SDK session) picks up the bridge.
     *
     * The OM SDK session service runs in whichever WebView has "omid_v1_present"
     * injected — our script's VerificationClient will connect only to that one.
     */
    private void injectOmidBridge(POBBannerView bannerView, String adUnitId) {
        List<WebView> webViews = new ArrayList<>();
        collectWebViews(bannerView, webViews);

        if (webViews.isEmpty()) {
            // GAM may not have inflated its inner WebView yet — retry after 600 ms
            Logger.log(Logger.LogType.WARN, OW_ORTB,
                    "  OM bridge [" + shortLabel(adUnitId) + "] → no WebView yet, retrying…");
            viewabilityHandler.postDelayed(() -> injectOmidBridge(bannerView, adUnitId), 600);
            return;
        }

        String script = loadVerificationScript();
        if (script.isEmpty()) {
            Logger.log(Logger.LogType.ERROR, OW_ORTB,
                    "  OM bridge [" + shortLabel(adUnitId) + "] → script load failed");
            return;
        }

        OmidEventBridge sharedBridge = new OmidEventBridge(store, adUnitId, viewabilityHandler);
        slotBridges.put(adUnitId, sharedBridge);
        for (WebView wv : webViews) {
            wv.addJavascriptInterface(sharedBridge, "OWSdkAndroidBridge");
            wv.evaluateJavascript(script, null);
        }

        Logger.log(Logger.LogType.INFO, OW_ORTB,
                "  OM bridge [" + shortLabel(adUnitId) + "] → injected into "
                + webViews.size() + " WebView(s) ✓");
    }

    /** Collects all WebViews in the view hierarchy (not just the first one). */
    private void collectWebViews(ViewGroup parent, List<WebView> result) {
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            if (child instanceof WebView) {
                result.add((WebView) child);
            } else if (child instanceof ViewGroup) {
                collectWebViews((ViewGroup) child, result);
            }
        }
    }

    private String loadVerificationScript() {
        try {
            InputStream is = getAssets().open("owsdk-omid-verification-script.js");
            byte[] bytes = new byte[is.available()];
            //noinspection ResultOfMethodCallIgnored
            is.read(bytes);
            is.close();
            return new String(bytes);
        } catch (Exception e) {
            Logger.log(Logger.LogType.ERROR, OW_ORTB,
                    "Failed to load verification script: " + e.getMessage());
            return "";
        }
    }

    /** Returns the last path segment of the ad unit for compact log labels. */
    private static String shortLabel(String adUnitId) {
        int slash = adUnitId.lastIndexOf('/');
        return slash >= 0 ? adUnitId.substring(slash + 1) : adUnitId;
    }

    // ── Banner listener ───────────────────────────────────────────────────────

    class BannerListener extends POBBannerView.POBBannerViewListener {

        private final String adUnitId;

        BannerListener(String adUnitId) { this.adUnitId = adUnitId; }

        @Override
        public void onAdReceived(@NonNull POBBannerView view) {
            Logger.log(Logger.LogType.DEBUG, TAG,
                    "[" + shortLabel(adUnitId) + "] Ad Received");
            // Inject OM bridge now that the WebView exists inside POBBannerView
            injectOmidBridge(view, adUnitId);
        }

        @Override
        public void onAdFailed(@NonNull POBBannerView view, @NonNull POBError error) {
            Logger.log(Logger.LogType.ERROR, TAG,
                    "[" + shortLabel(adUnitId) + "] Ad Failed: " + error);
        }

        @Override
        public void onAppLeaving(@NonNull POBBannerView view) {
            Logger.log(Logger.LogType.DEBUG, TAG, "[" + shortLabel(adUnitId) + "] App Leaving");
        }

        @Override
        public void onAdClicked(@NonNull POBBannerView view) {
            Logger.log(Logger.LogType.DEBUG, TAG, "[" + shortLabel(adUnitId) + "] Ad Clicked");
        }

        @Override
        public void onAdOpened(@NonNull POBBannerView view) {
            Logger.log(Logger.LogType.DEBUG, TAG, "[" + shortLabel(adUnitId) + "] Ad Opened");
        }

        @Override
        public void onAdClosed(@NonNull POBBannerView view) {
            Logger.log(Logger.LogType.DEBUG, TAG, "[" + shortLabel(adUnitId) + "] Ad Closed");
        }

        /**
         * OM SDK fires this when the impression threshold is met.
         * The OmidEventBridge (injected in onAdReceived) handles MRC geometry tracking
         * and Room DB persistence via GEOMETRY_CHANGE events — no native check needed here.
         */
        @Override
        public void onAdImpression(@NonNull POBBannerView view) {
            Logger.log(Logger.LogType.INFO, OW_ORTB,
                    "OM impression event [" + shortLabel(adUnitId) + "] → bridge active");
        }
    }

    // ── LoggerListener callback ───────────────────────────────────────────────

    @Override
    public void log(@NonNull String message) {
        logTextView.append(message + "\n");
        // Auto-scroll the log panel to keep the latest entry visible
        logScrollView.post(() -> logScrollView.fullScroll(ScrollView.FOCUS_DOWN));
    }
}
