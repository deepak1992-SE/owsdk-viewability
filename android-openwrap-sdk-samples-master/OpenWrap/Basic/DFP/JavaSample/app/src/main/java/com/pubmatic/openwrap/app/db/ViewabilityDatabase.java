package com.pubmatic.openwrap.app.db;

import android.content.Context;

import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;

/**
 * Room database that persists per-slot viewability history across app sessions.
 *
 * The singleton pattern ensures a single connection is reused throughout the app lifetime.
 * allowMainThreadQueries() is used here for hackathon simplicity; production code should
 * perform all DB operations on a background thread (e.g. via Executors or coroutines).
 */
@Database(entities = {ViewabilityRecord.class}, version = 1, exportSchema = false)
public abstract class ViewabilityDatabase extends RoomDatabase {

    private static volatile ViewabilityDatabase INSTANCE;

    public abstract ViewabilityDao viewabilityDao();

    public static ViewabilityDatabase get(Context context) {
        if (INSTANCE == null) {
            synchronized (ViewabilityDatabase.class) {
                if (INSTANCE == null) {
                    INSTANCE = Room.databaseBuilder(
                                    context.getApplicationContext(),
                                    ViewabilityDatabase.class,
                                    "ow_viewability.db")
                            .allowMainThreadQueries()
                            .build();
                }
            }
        }
        return INSTANCE;
    }
}
