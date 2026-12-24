package com.example.kidsvideos;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Looper;
import android.view.ContextThemeWrapper;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.test.core.app.ApplicationProvider;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowMediaMetadataRetriever;
import org.robolectric.shadows.util.DataSource;

import java.io.File;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class VideoAdapterTest {

    private static final Pattern QUEUE_SIZE = Pattern.compile("Total messages: (\\d+)");

    private final CountDownLatch releaseB = new CountDownLatch(1);
    private Context context;
    private VideoAdapter adapter;
    private VideoAdapter.VideoViewHolder holder;

    @Before
    public void setUp() throws Exception {
        resetThumbnailCache();
        context = new ContextThemeWrapper(ApplicationProvider.getApplicationContext(),
                androidx.appcompat.R.style.Theme_AppCompat_Light_NoActionBar);
    }

    @After
    public void tearDown() throws Exception {
        releaseB.countDown();
        if (adapter != null) adapter.cleanup();
        resetThumbnailCache();
    }

    @Test
    public void boundVideoShowsItsThumbnailAndDuration() throws Exception {
        createHolder(new File("/v/a.mp4"));
        addVideo(DataSource.toDataSource("/v/a.mp4"), 60000);

        adapter.onBindViewHolder(holder, 0);
        Drawable placeholder = thumbnail();
        assertEquals("Loading...", duration());
        awaitPostedResults();
        idle();

        assertEquals("Duration: 01:00", duration());
        assertThumbnailLoaded(placeholder);
    }

    @Test
    public void lateThumbnailIsNotShownAfterRebind() throws Exception {
        createHolder(new File("/v/a.mp4"), new BlockedFile("b.mp4", "/v/b.mp4"));
        addVideo(DataSource.toDataSource("/v/a.mp4"), 60000);
        addVideo(DataSource.toDataSource("/v/b.mp4"), 120000);

        Drawable placeholder = rebindWithResultsForAPending();
        idle();
        assertSame("A's thumbnail landed on B's tile", placeholder, thumbnail());

        releaseB.countDown();
        awaitPostedResults();
        idle();
        assertThumbnailLoaded(placeholder);
    }

    @Test
    public void lateDurationIsNotShownAfterRebind() throws Exception {
        createHolder(new File("/v/a.mp4"), new BlockedFile("b.mp4", "/v/b.mp4"));
        addVideo(DataSource.toDataSource("/v/a.mp4"), 60000);
        addVideo(DataSource.toDataSource("/v/b.mp4"), 120000);

        rebindWithResultsForAPending();
        idle();
        assertEquals("Loading...", duration());

        releaseB.countDown();
        awaitPostedResults();
        idle();
        assertEquals("Duration: 02:00", duration());
    }

    @Test
    public void sameNamedVideosInDifferentFoldersAreDistinguished() throws Exception {
        String uriA = "content://docs/folder1/clip.mp4";
        String uriB = "content://docs/folder2/clip.mp4";
        File a = new PathFile("clip.mp4", uriA);
        File b = new BlockedFile("clip.mp4", uriB);
        assertEquals("File.equals cannot tell these apart", a, b);
        createHolder(a, b);
        addVideo(DataSource.toDataSource(context, Uri.parse(uriA)), 60000);
        addVideo(DataSource.toDataSource(context, Uri.parse(uriB)), 120000);

        Drawable placeholder = rebindWithResultsForAPending();
        idle();
        assertEquals("Loading...", duration());
        assertSame(placeholder, thumbnail());

        releaseB.countDown();
        awaitPostedResults();
        idle();
        assertEquals("Duration: 02:00", duration());
        assertThumbnailLoaded(placeholder);
    }

    /**
     * Binds A, waits until both of A's results are queued on the paused main looper, then recycles
     * the holder and rebinds it to B, whose own loading is blocked until releaseB. Returns B's
     * placeholder drawable.
     */
    private Drawable rebindWithResultsForAPending() throws Exception {
        adapter.onBindViewHolder(holder, 0);
        awaitPostedResults();
        adapter.onViewRecycled(holder);
        adapter.onBindViewHolder(holder, 1);
        assertEquals("Loading...", duration());
        assertEquals("only A's results may be queued", 2, queuedMessages());
        return thumbnail();
    }

    private void createHolder(File... videos) {
        adapter = new VideoAdapter(Arrays.asList(videos), f -> { });
        holder = adapter.onCreateViewHolder(new FrameLayout(context), 0);
        idle();
        assertEquals(0, queuedMessages());
    }

    private static void addVideo(DataSource source, long durationMs) {
        ShadowMediaMetadataRetriever.addMetadata(source,
                MediaMetadataRetriever.METADATA_KEY_DURATION, String.valueOf(durationMs));
        // ThumbnailCache takes the frame halfway through, in microseconds
        ShadowMediaMetadataRetriever.addFrame(source, durationMs / 2 * 1000,
                Bitmap.createBitmap(200, 150, Bitmap.Config.ARGB_8888));
    }

    /** Waits until one thumbnail and one duration result are queued on the main looper. */
    private static void awaitPostedResults() throws InterruptedException {
        long deadline = System.nanoTime() + 10_000_000_000L;
        while (queuedMessages() < 2) {
            assertTrue("results were not posted in time", System.nanoTime() < deadline);
            Thread.sleep(5);
        }
    }

    private static int queuedMessages() {
        StringBuilder dump = new StringBuilder();
        Looper.getMainLooper().dump(dump::append, "");
        Matcher matcher = QUEUE_SIZE.matcher(dump);
        assertTrue("unexpected looper dump: " + dump, matcher.find());
        return Integer.parseInt(matcher.group(1));
    }

    private static void idle() {
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private Drawable thumbnail() {
        return ((ImageView) holder.itemView.findViewById(R.id.iv_video_thumbnail)).getDrawable();
    }

    private String duration() {
        return ((TextView) holder.itemView.findViewById(R.id.tv_video_duration))
                .getText().toString();
    }

    private void assertThumbnailLoaded(Drawable placeholder) {
        assertNotSame(placeholder, thumbnail());
        assertEquals(200, ((BitmapDrawable) thumbnail()).getBitmap().getWidth());
    }

    private static void resetThumbnailCache() throws Exception {
        Field instance = ThumbnailCache.class.getDeclaredField("instance");
        instance.setAccessible(true);
        instance.set(null, null);
    }

    /** Like the File subclasses MainActivity creates for documents. */
    private static class PathFile extends File {
        private final String path;

        PathFile(String name, String path) {
            super(name);
            this.path = path;
        }

        @Override
        public String getAbsolutePath() {
            return path;
        }
    }

    /** Holds up background loading (but not binding) until releaseB is counted down. */
    private class BlockedFile extends PathFile {
        BlockedFile(String name, String path) {
            super(name, path);
        }

        @Override
        public String getAbsolutePath() {
            if (Looper.myLooper() != Looper.getMainLooper()) {
                try {
                    releaseB.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            return super.getAbsolutePath();
        }
    }
}
