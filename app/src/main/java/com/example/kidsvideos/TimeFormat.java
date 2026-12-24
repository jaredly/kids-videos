package com.example.kidsvideos;

import java.util.Locale;

final class TimeFormat {
    private TimeFormat() {
    }

    /** Formats as mm:ss. Minutes are not capped at 59. */
    static String minutesAndSeconds(long milliseconds) {
        long totalSeconds = milliseconds / 1000;
        return String.format(Locale.getDefault(), "%02d:%02d", totalSeconds / 60, totalSeconds % 60);
    }
}
