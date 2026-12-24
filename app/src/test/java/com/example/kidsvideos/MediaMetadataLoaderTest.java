package com.example.kidsvideos;

import static com.example.kidsvideos.TestSupport.idleUntil;
import static com.example.kidsvideos.TestSupport.setMedia;
import static com.example.kidsvideos.TestSupport.video;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

import android.content.Context;
import android.graphics.Bitmap;

import androidx.test.core.app.ApplicationProvider;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class MediaMetadataLoaderTest {
    private final CountDownLatch release = new CountDownLatch(1);
    private Context context;
    private MediaMetadataLoader loader;

    @Before
    public void setUp() throws Exception {
        TestSupport.resetLoader();
        context = ApplicationProvider.getApplicationContext();
        loader = MediaMetadataLoader.getInstance(context);
    }

    @After
    public void tearDown() throws Exception {
        release.countDown();
        TestSupport.resetLoader();
    }

    @Test
    public void duration_survivesRestart() throws Exception {
        VideoItem video = video("a.mp4");
        setMedia(context, video, 65000, 10, 10);
        assertEquals(Long.valueOf(65000), loadDuration(video));

        TestSupport.resetLoader();
        org.robolectric.shadows.ShadowMediaMetadataRetriever.reset();
        loader = MediaMetadataLoader.getInstance(context);

        assertNull(loader.peekDuration(video));
        assertEquals(Long.valueOf(65000), loadDuration(video));
    }

    @Test
    public void failedDuration_isRetried() throws Exception {
        VideoItem video = video("a.mp4");
        assertNull(loadDuration(video));

        setMedia(context, video, 65000, 10, 10);
        assertEquals(Long.valueOf(65000), loadDuration(video));
    }

    @Test
    public void thumbnail_keepsShape() throws Exception {
        VideoItem wide = video("wide.mp4");
        setMedia(context, wide, 60000, 1920, 1080);
        VideoItem tall = video("tall.mp4");
        setMedia(context, tall, 60000, 1080, 1920);

        assertSize(480, 270, loadThumbnail(wide));
        assertSize(270, 480, loadThumbnail(tall));
    }

    @Test
    public void precache_usesItsOwnCopyOfTheList() throws Exception {
        // Fill the pool, so that the list changes before precaching starts
        ExecutorService executor = TestSupport.executorOf(loader);
        for (int i = 0; i < 3; i++) executor.execute(this::awaitRelease);
        List<VideoItem> videos = new ArrayList<>(
                Arrays.asList(video("a.mp4"), video("b.mp4"), video("c.mp4")));
        List<String> progress = new ArrayList<>();

        loader.precacheDurations(videos, (processed, total) -> progress.add(processed + "/" + total));
        videos.clear();
        release.countDown();

        idleUntil("all processed", () -> progress.size() == 3);
        assertEquals(Arrays.asList("1/3", "2/3", "3/3"), progress);
    }

    @Test
    public void removesCacheFromOlderVersions() throws Exception {
        TestSupport.resetLoader();
        File legacy = new File(context.getCacheDir(), "video_thumbnails");
        legacy.mkdirs();
        new File(legacy, "old.jpg").createNewFile();

        MediaMetadataLoader.getInstance(context);

        idleUntil("legacy cache removed", () -> !legacy.exists());
        assertFalse(legacy.exists());
    }

    private void awaitRelease() {
        try {
            release.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private Long loadDuration(VideoItem video) throws Exception {
        List<Long> results = new ArrayList<>();
        loader.loadDuration(video, results::add);
        idleUntil("duration", () -> !results.isEmpty());
        return results.get(0);
    }

    private Bitmap loadThumbnail(VideoItem video) throws Exception {
        List<Bitmap> results = new ArrayList<>();
        loader.loadThumbnail(video, results::add);
        idleUntil("thumbnail", () -> !results.isEmpty());
        return results.get(0);
    }

    private static void assertSize(int width, int height, Bitmap bitmap) {
        assertEquals(width + "x" + height, bitmap.getWidth() + "x" + bitmap.getHeight());
    }
}
