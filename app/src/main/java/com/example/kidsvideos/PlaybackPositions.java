package com.example.kidsvideos;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

/** Remembers where each video was left off, across restarts. All times are in milliseconds. */
class PlaybackPositions {
    private static final String PREFS_NAME = "PlaybackPositions";
    /** Positions this close to either end aren't worth resuming. */
    private static final int MARGIN = 5000;

    private final SharedPreferences prefs;

    PlaybackPositions(Context context) {
        prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    /** Returns 0 if the video should start from the beginning. */
    int get(Uri video, int duration) {
        int position = prefs.getInt(video.toString(), 0);
        return isWorthResuming(position, duration) ? position : 0;
    }

    void save(Uri video, int position, int duration) {
        if (isWorthResuming(position, duration)) {
            prefs.edit().putInt(video.toString(), position).apply();
        } else {
            clear(video);
        }
    }

    void clear(Uri video) {
        prefs.edit().remove(video.toString()).apply();
    }

    private static boolean isWorthResuming(int position, int duration) {
        return position > MARGIN && position < duration - MARGIN;
    }
}
