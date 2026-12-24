package com.example.kidsvideos;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.media.MediaMetadataRetriever;
import android.os.Looper;

import androidx.test.core.app.ApplicationProvider;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowMediaMetadataRetriever;

import java.io.File;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class ThumbnailCacheTest {
    private static final int FILE_COUNT = 20;
    private static final long TIMEOUT_SECONDS = 15;

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private final CountDownLatch release = new CountDownLatch(1);
    private Context context;
    private ThumbnailCache cache;

    @Before
    public void setUp() throws Exception {
        resetInstance();
        context = ApplicationProvider.getApplicationContext();
        cache = ThumbnailCache.getInstance(context);
    }

    @After
    public void tearDown() throws Exception {
        release.countDown();
        cache.cancelPrecaching();
        resetInstance();
    }

    @Test
    public void precacheMetadata_listChangedWhileIterating_processesAllFiles() throws Exception {
        // The worker parks inside the first file, so the list always changes mid-iteration.
        CountDownLatch started = new CountDownLatch(1);
        List<File> files = createFiles();
        files.set(0, new BlockingFile(files.get(0).getPath(), started, release));
        List<File> expected = new ArrayList<>(files);
        RecordingCallback callback = new RecordingCallback();

        cache.precacheMetadata(context, files, callback);
        assertTrue("precaching did not start", started.await(TIMEOUT_SECONDS, TimeUnit.SECONDS));
        Collections.sort(files, Collections.reverseOrder());
        files.clear();
        release.countDown();

        assertAllProcessed(expected, callback);
    }

    @Test
    public void precacheMetadata_listChangedBeforeTaskStarts_processesAllFiles() throws Exception {
        // Occupy every precache thread, so the list always changes before the task runs.
        ExecutorService precacheExecutor = precacheExecutor();
        for (int i = 0; i < 2; i++) {
            precacheExecutor.execute(() -> awaitUninterrupted(release));
        }
        List<File> files = createFiles();
        List<File> expected = new ArrayList<>(files);
        RecordingCallback callback = new RecordingCallback();

        cache.precacheMetadata(context, files, callback);
        files.clear();
        release.countDown();

        assertAllProcessed(expected, callback);
    }

    private void assertAllProcessed(List<File> expected, RecordingCallback callback)
            throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
        while (callback.completions == 0 && System.nanoTime() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(5);
        }

        assertEquals("onComplete calls", 1, callback.completions);
        List<String> expectedProgress = new ArrayList<>();
        for (int i = 1; i <= expected.size(); i++) {
            expectedProgress.add(i + "/" + expected.size());
        }
        assertEquals(expectedProgress, callback.progress);
        for (File file : expected) {
            assertEquals(file.getName(), "01:00", cache.getCachedMetadata(file, "duration"));
        }
    }

    private List<File> createFiles() throws Exception {
        List<File> files = new ArrayList<>();
        for (int i = 0; i < FILE_COUNT; i++) {
            File file = tempFolder.newFile(String.format("video%02d.mp4", i));
            ShadowMediaMetadataRetriever.addMetadata(file.getAbsolutePath(),
                    MediaMetadataRetriever.METADATA_KEY_DURATION, "60000");
            files.add(file);
        }
        return files;
    }

    private ExecutorService precacheExecutor() throws Exception {
        Field field = ThumbnailCache.class.getDeclaredField("precacheExecutor");
        field.setAccessible(true);
        return (ExecutorService) field.get(cache);
    }

    private static void resetInstance() throws Exception {
        Field field = ThumbnailCache.class.getDeclaredField("instance");
        field.setAccessible(true);
        field.set(null, null);
    }

    private static void awaitUninterrupted(CountDownLatch latch) {
        try {
            latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Blocks when the cache key is computed, which is the first thing done for each file. */
    private static class BlockingFile extends File {
        private final transient CountDownLatch started;
        private final transient CountDownLatch release;

        BlockingFile(String path, CountDownLatch started, CountDownLatch release) {
            super(path);
            this.started = started;
            this.release = release;
        }

        @Override
        public long lastModified() {
            started.countDown();
            awaitUninterrupted(release);
            return super.lastModified();
        }
    }

    /** Only touched on the main looper, which the test thread drives. */
    private static class RecordingCallback implements ThumbnailCache.PrecacheProgressCallback {
        final List<String> progress = new ArrayList<>();
        int completions;

        @Override
        public void onProgress(int processed, int total) {
            progress.add(processed + "/" + total);
        }

        @Override
        public void onComplete() {
            completions++;
        }
    }
}
