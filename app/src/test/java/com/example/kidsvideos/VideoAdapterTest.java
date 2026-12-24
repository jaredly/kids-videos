package com.example.kidsvideos;

import static com.example.kidsvideos.TestSupport.idle;
import static com.example.kidsvideos.TestSupport.idleUntil;
import static com.example.kidsvideos.TestSupport.setMedia;
import static com.example.kidsvideos.TestSupport.video;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import android.content.Context;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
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
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class VideoAdapterTest {
    private final CountDownLatch release = new CountDownLatch(1);
    private final List<VideoItem> clicked = new ArrayList<>();
    private VideoItem a;
    private VideoItem b;
    private VideoAdapter adapter;
    private VideoAdapter.VideoViewHolder holder;

    @Before
    public void setUp() throws Exception {
        TestSupport.resetLoader();
        Context context = new ContextThemeWrapper(ApplicationProvider.getApplicationContext(),
                androidx.appcompat.R.style.Theme_AppCompat_Light_NoActionBar);
        // Different sizes tell the thumbnails apart. The names match, as in two folders.
        a = new VideoItem(video("folder1/clip.mp4").uri, "clip.mp4", 1000);
        b = new VideoItem(video("folder2/clip.mp4").uri, "clip.mp4", 1000);
        setMedia(context, a, 60000, 100, 50);
        setMedia(context, b, 120000, 200, 50);
        adapter = new VideoAdapter(clicked::add);
        adapter.submitList(Arrays.asList(a, b));
        holder = adapter.onCreateViewHolder(new FrameLayout(context), 0);
    }

    @After
    public void tearDown() throws Exception {
        release.countDown();
        TestSupport.resetLoader();
    }

    @Test
    public void showsThumbnailDurationAndOpensOnClick() throws Exception {
        adapter.onBindViewHolder(holder, 0);
        assertEquals("Loading...", duration());

        idleUntil("thumbnail", () -> thumbnail() instanceof BitmapDrawable && thumbnailWidth() == 100);
        idleUntil("duration", () -> duration().equals("Duration: 01:00"));
        holder.itemView.performClick();
        assertEquals(Arrays.asList(a), clicked);
    }

    @Test
    public void lateResultsAreNotShownOnAnotherVideo() throws Exception {
        ExecutorService executor =
                TestSupport.executorOf(MediaMetadataLoader.getInstance(holder.itemView.getContext()));
        adapter.onBindViewHolder(holder, 0);
        // All three threads reach the barrier only once A's results are posted to the paused looper
        CountDownLatch finishedA = new CountDownLatch(3);
        for (int i = 0; i < 3; i++) {
            executor.execute(() -> {
                finishedA.countDown();
                try {
                    release.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
        }
        finishedA.await(10, TimeUnit.SECONDS);

        adapter.onViewRecycled(holder);
        adapter.onBindViewHolder(holder, 1); // B can't load yet: every thread is blocked
        Drawable placeholder = thumbnail();
        idle();
        assertSame("A's thumbnail landed on B's tile", placeholder, thumbnail());
        assertEquals("Loading...", duration());

        release.countDown();
        idleUntil("B's duration", () -> duration().equals("Duration: 02:00"));
        idleUntil("B's thumbnail", () -> thumbnail() != placeholder);
        assertEquals(200, thumbnailWidth());
    }

    private Drawable thumbnail() {
        return ((ImageView) holder.itemView.findViewById(R.id.iv_video_thumbnail)).getDrawable();
    }

    private int thumbnailWidth() {
        return ((BitmapDrawable) thumbnail()).getBitmap().getWidth();
    }

    private String duration() {
        return ((TextView) holder.itemView.findViewById(R.id.tv_video_duration))
                .getText().toString();
    }
}
