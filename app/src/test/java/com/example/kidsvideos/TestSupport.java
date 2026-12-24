package com.example.kidsvideos;

import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Looper;

import androidx.lifecycle.ViewModelProvider;

import org.robolectric.Shadows;
import org.robolectric.shadows.ShadowMediaMetadataRetriever;
import org.robolectric.shadows.util.DataSource;

import java.lang.reflect.Field;
import java.util.concurrent.ExecutorService;

final class TestSupport {
    interface Condition {
        boolean isMet() throws Exception;
    }

    private TestSupport() {
    }

    /** Runs main-thread work until the condition holds. */
    static void idleUntil(String description, Condition condition) throws Exception {
        long deadline = System.nanoTime() + 10_000_000_000L;
        while (!condition.isMet()) {
            assertTrue("timed out waiting for: " + description, System.nanoTime() < deadline);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(5);
        }
    }

    static void idle() {
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    /** The singleton outlives a test, but its context and threads must not. */
    static void resetLoader() throws Exception {
        Field field = MediaMetadataLoader.class.getDeclaredField("instance");
        field.setAccessible(true);
        MediaMetadataLoader loader = (MediaMetadataLoader) field.get(null);
        if (loader != null) executorOf(loader).shutdownNow();
        field.set(null, null);
    }

    /** AndroidX keeps the first test's Application in a static, which would leak its preferences. */
    static void resetViewModelFactory() throws Exception {
        Field field = ViewModelProvider.AndroidViewModelFactory.class.getDeclaredField("sInstance");
        field.setAccessible(true);
        field.set(null, null);
    }

    static ExecutorService executorOf(MediaMetadataLoader loader) throws Exception {
        Field field = MediaMetadataLoader.class.getDeclaredField("executor");
        field.setAccessible(true);
        return (ExecutorService) field.get(loader);
    }

    static VideoItem video(String id) {
        return new VideoItem(Uri.parse("content://docs/" + id), id, 1000);
    }

    static void setMedia(Context context, VideoItem video, long durationMs, int width, int height) {
        DataSource source = DataSource.toDataSource(context, video.uri);
        ShadowMediaMetadataRetriever.addMetadata(source,
                MediaMetadataRetriever.METADATA_KEY_DURATION, String.valueOf(durationMs));
        ShadowMediaMetadataRetriever.addFrame(source, durationMs / 2 * 1000,
                Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888));
    }
}
