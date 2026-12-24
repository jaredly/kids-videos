package com.example.kidsvideos;

import static org.junit.Assert.assertEquals;

import android.content.Context;
import android.net.Uri;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class PlaybackPositionsTest {
    private static final Uri VIDEO = Uri.parse("content://docs/a.mp4");
    private static final int DURATION = 60000;

    private final Context context = ApplicationProvider.getApplicationContext();
    private final PlaybackPositions positions = new PlaybackPositions(context);

    @Test
    public void isRememberedAcrossInstances() {
        positions.save(VIDEO, 30000, DURATION);
        assertEquals(30000, new PlaybackPositions(context).get(VIDEO, DURATION));
        assertEquals(0, positions.get(Uri.parse("content://docs/b.mp4"), DURATION));
    }

    @Test
    public void startsOverNearEitherEnd() {
        positions.save(VIDEO, 30000, DURATION);
        positions.save(VIDEO, 2000, DURATION); // Rewound to the start, then left
        assertEquals(0, positions.get(VIDEO, DURATION));

        positions.save(VIDEO, 58000, DURATION);
        assertEquals(0, positions.get(VIDEO, DURATION));
    }

    @Test
    public void clearForgets() {
        positions.save(VIDEO, 30000, DURATION);
        positions.clear(VIDEO);
        assertEquals(0, positions.get(VIDEO, DURATION));
    }
}
