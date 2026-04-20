package com.pubmatic.openwrap.app;

import com.pubmatic.openwrap.app.db.ViewabilityDatabase;
import com.pubmatic.openwrap.app.db.ViewabilityRecord;

/**
 * Single source of truth for writing viewability results to the Room DB.
 *
 * Used by:
 *   - OmidEventBridge  → real OM SDK geometry events (production path)
 *   - DFPBannerActivity simulation → synthetic sessions for demo/testing
 *
 * Both paths write through here so the DB schema and log format stay consistent.
 */
public class ViewabilityStore {

    private static final String LOG_TAG = "OW_ORTB";

    private final ViewabilityDatabase db;

    public ViewabilityStore(ViewabilityDatabase db) {
        this.db = db;
    }

    /**
     * Increments the impression counters for the given ad unit and persists to Room.
     *
     * @param adUnitId   OpenWrap ad unit path, e.g. "/15671365/hk-2026-dk-APP"
     * @param wasViewable true if MRC criteria were met (≥50% pixels, ≥1 s)
     * @param source      short label for the log — "omid" or "simulation"
     * @return the updated record (never null)
     */
    public ViewabilityRecord record(String adUnitId, boolean wasViewable, String source) {
        ViewabilityRecord rec = db.viewabilityDao().getByAdUnit(adUnitId);
        if (rec == null) {
            rec = new ViewabilityRecord();
            rec.adUnitId = adUnitId;
        }
        rec.totalImpressions++;
        if (wasViewable) rec.viewableImpressions++;
        rec.lastUpdatedMs = System.currentTimeMillis();
        db.viewabilityDao().upsert(rec);

        float rate = rec.getRate();
        Logger.log(Logger.LogType.INFO, LOG_TAG,
                "  [" + shortLabel(adUnitId) + "] "
                + (wasViewable ? "VIEWABLE ✓" : "NOT VIEWABLE ✗")
                + " | source=" + source
                + " | rate=" + String.format("%.4f", rate)
                + " (" + rec.viewableImpressions + "/" + rec.totalImpressions + ")");
        Logger.log(Logger.LogType.INFO, LOG_TAG,
                "  next bid → imp.metric.value=" + String.format("%.4f", rate));
        return rec;
    }

    private static String shortLabel(String adUnitId) {
        int slash = adUnitId.lastIndexOf('/');
        return slash >= 0 ? adUnitId.substring(slash + 1) : adUnitId;
    }
}
