package com.pubmatic.openwrap.app.db;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

/**
 * Room entity that stores cumulative viewability counters per ad unit.
 * One row per ad-unit ID; updated after every served impression.
 */
@Entity(tableName = "viewability_records")
public class ViewabilityRecord {

    /** Ad unit path, e.g. "/15671365/hk-2026-dk-APP". Acts as the primary key. */
    @PrimaryKey
    @NonNull
    public String adUnitId = "";

    /** Total number of served impressions recorded for this slot. */
    public int totalImpressions;

    /** Impressions that met MRC display criteria (≥50% pixels, ≥1 continuous second). */
    public int viewableImpressions;

    /** Unix-millis timestamp of the last update — useful for freshness checks. */
    public long lastUpdatedMs;

    /**
     * Returns the historical viewability rate in [0.0, 1.0],
     * or -1 if no impressions have been recorded yet.
     */
    public float getRate() {
        if (totalImpressions == 0) return -1f;
        return (float) viewableImpressions / totalImpressions;
    }
}
