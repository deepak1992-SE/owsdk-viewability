package com.pubmatic.openwrap.app;

import android.os.Handler;
import android.webkit.JavascriptInterface;

import org.json.JSONObject;

/**
 * JavaScript interface injected into the ad WebView.
 *
 * The OM SDK verification script (owsdk-omid-verification-script.js) calls:
 *   window.OWSdkAndroidBridge.onOmidEvent(jsonString)
 *
 * for every IMPRESSION and GEOMETRY_CHANGE event fired by the OM SDK ad session.
 * This class applies MRC display-ad compliance logic and persists the result via
 * ViewabilityStore so the next bid request carries an accurate imp.metric value.
 *
 * MRC display ad standard: ≥50% of ad pixels in view for ≥1 continuous second.
 *
 * Thread safety: @JavascriptInterface methods run on the WebView JS thread.
 * All DB writes and Logger calls are posted to the main thread via Handler.
 */
public class OmidEventBridge {

    private static final String LOG_TAG          = "OW_ORTB";
    private static final float  MRC_PIXEL_RATIO  = 0.50f;   // ≥50% pixels in view
    private static final long   MRC_DURATION_MS  = 1000L;   // ≥1 continuous second

    private final ViewabilityStore store;
    private final String           adUnitId;
    private final Handler          mainHandler;

    // Timestamp (ms) when ≥50% pixel coverage was first detected.
    // -1 means the pixel threshold is not currently met.
    private volatile long pixelThresholdReachedAt = -1;

    // Guard: record only one result per OM impression lifecycle.
    private volatile boolean impressionRecorded = false;

    public OmidEventBridge(ViewabilityStore store, String adUnitId, Handler mainHandler) {
        this.store       = store;
        this.adUnitId    = adUnitId;
        this.mainHandler = mainHandler;
    }

    /**
     * Entry point called by the JavaScript verification script for every OM SDK event.
     *
     * Expected JSON shape from script.js:
     * {
     *   "type": "omidEvent",
     *   "data": {
     *     "event": {
     *       "type": "geometryChange" | "impression" | ...,
     *       "timestamp": 1234567890,
     *       "data": {
     *         "adView": { "percentageInView": 75.0 }   // 0–100
     *       }
     *     }
     *   }
     * }
     */
    @JavascriptInterface
    public void onOmidEvent(String eventJson) {
        try {
            JSONObject wrapper   = new JSONObject(eventJson);
            JSONObject data      = wrapper.getJSONObject("data");
            JSONObject event     = data.getJSONObject("event");
            String     eventType = event.getString("type");

            if ("impression".equals(eventType)) {
                handleImpression();
            } else if ("geometryChange".equals(eventType)) {
                float pct = (float) event.getJSONObject("data")
                                         .getJSONObject("adView")
                                         .getDouble("percentageInView");
                handleGeometryChange(pct);
            }
        } catch (Exception e) {
            mainHandler.post(() ->
                Logger.log(Logger.LogType.ERROR, LOG_TAG,
                    "OM bridge parse error [" + shortLabel() + "]: " + e.getMessage()));
        }
    }

    // ── Event handlers ────────────────────────────────────────────────────────

    private void handleImpression() {
        impressionRecorded      = false;
        pixelThresholdReachedAt = -1;
        mainHandler.post(() ->
            Logger.log(Logger.LogType.INFO, LOG_TAG,
                "  OM impression [" + shortLabel() + "] → MRC timer armed"));
    }

    private void handleGeometryChange(float percentInView) {
        if (impressionRecorded) return;

        float ratio = percentInView / 100f;

        if (ratio >= MRC_PIXEL_RATIO) {
            if (pixelThresholdReachedAt < 0) {
                pixelThresholdReachedAt = System.currentTimeMillis();
                mainHandler.post(() ->
                    Logger.log(Logger.LogType.INFO, LOG_TAG,
                        "  OM geometry [" + shortLabel() + "]: "
                        + String.format("%.1f%%", percentInView) + " → 1s timer started"));
                mainHandler.postDelayed(this::evaluateMrcTimer, MRC_DURATION_MS);
            }
        } else {
            if (pixelThresholdReachedAt >= 0) {
                mainHandler.post(() ->
                    Logger.log(Logger.LogType.INFO, LOG_TAG,
                        "  OM geometry [" + shortLabel() + "]: "
                        + String.format("%.1f%%", percentInView) + " → timer reset (< 50%)"));
            }
            pixelThresholdReachedAt = -1;
        }
    }

    // ── MRC 1-second evaluation ───────────────────────────────────────────────

    private void evaluateMrcTimer() {
        if (impressionRecorded || pixelThresholdReachedAt < 0) return;

        long elapsed = System.currentTimeMillis() - pixelThresholdReachedAt;
        if (elapsed >= MRC_DURATION_MS) {
            impressionRecorded      = true;
            pixelThresholdReachedAt = -1;
            // MRC PASSED — persist via shared store (source label = "omid")
            store.record(adUnitId, true, "omid");
        }
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private String shortLabel() {
        int slash = adUnitId.lastIndexOf('/');
        return slash >= 0 ? adUnitId.substring(slash + 1) : adUnitId;
    }
}
