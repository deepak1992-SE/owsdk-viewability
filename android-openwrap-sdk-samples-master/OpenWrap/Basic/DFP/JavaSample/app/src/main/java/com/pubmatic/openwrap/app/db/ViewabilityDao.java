package com.pubmatic.openwrap.app.db;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import java.util.List;

/**
 * Data access object for viewability records.
 */
@Dao
public interface ViewabilityDao {

    /** Returns the record for a specific ad unit, or null if none exists yet. */
    @Query("SELECT * FROM viewability_records WHERE adUnitId = :adUnitId LIMIT 1")
    ViewabilityRecord getByAdUnit(String adUnitId);

    /**
     * Insert or replace a record.
     * Use REPLACE strategy so a single call handles both first-insert and subsequent updates.
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsert(ViewabilityRecord record);

    /** All records ordered by most recently updated — used for the debug summary log. */
    @Query("SELECT * FROM viewability_records ORDER BY lastUpdatedMs DESC")
    List<ViewabilityRecord> getAll();
}
