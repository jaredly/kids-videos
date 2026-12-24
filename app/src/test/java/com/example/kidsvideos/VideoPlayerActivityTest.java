package com.example.kidsvideos;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Intent;
import android.net.Uri;
import android.widget.VideoView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowToast;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class VideoPlayerActivityTest {
    @Test
    public void unplayableVideo_explainsAndCloses() {
        VideoPlayerActivity activity = Robolectric.buildActivity(VideoPlayerActivity.class,
                new Intent().setData(Uri.parse("content://docs/a.wmv"))).setup().get();
        VideoView videoView = activity.findViewById(R.id.video_view);
        assertFalse(activity.isFinishing());

        Shadows.shadowOf(videoView).getOnErrorListener().onError(null, 1, 0);

        assertTrue(activity.isFinishing());
        assertEquals("Sorry, this video can't be played", ShadowToast.getTextOfLatestToast());
    }

    @Test
    public void noVideo_closes() {
        assertTrue(Robolectric.buildActivity(VideoPlayerActivity.class).setup().get().isFinishing());
    }
}
