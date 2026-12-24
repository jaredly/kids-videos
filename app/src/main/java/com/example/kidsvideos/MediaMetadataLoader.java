package com.example.kidsvideos;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Loads and caches video thumbnails and durations. Lives as long as the process, and owns the only
 * thread pool that reads media files. Callbacks run on the main thread.
 */
public class MediaMetadataLoader {
    private static final String TAG = "MediaMetadataLoader";
    private static final String CACHE_DIR_NAME = "video_metadata";
    private static final String LEGACY_CACHE_DIR_NAME = "video_thumbnails";
    private static final long CACHE_MAX_BYTES = 50 * 1024L * 1024L;
    private static final int THUMBNAIL_MAX_SIDE = 480;
    private static final int THREADS = 3;

    private static MediaMetadataLoader instance;

    private final Context context;
    private final File cacheDir;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newFixedThreadPool(THREADS);
    private final Map<String, Long> durations = new ConcurrentHashMap<>();

    public interface ThumbnailCallback {
        /** Receives null if no thumbnail could be made. */
        void onThumbnailLoaded(Bitmap thumbnail);
    }

    public interface DurationCallback {
        /** Receives milliseconds, or null if the duration could not be read. */
        void onDurationLoaded(Long duration);
    }

    public interface ProgressCallback {
        /** Called after each video. The last call has processed == total. */
        void onProgress(int processed, int total);
    }

    private MediaMetadataLoader(Context context) {
        this.context = context;
        cacheDir = new File(context.getCacheDir(), CACHE_DIR_NAME);
        executor.execute(this::cleanUpDisk);
    }

    public static synchronized MediaMetadataLoader getInstance(Context context) {
        if (instance == null) {
            instance = new MediaMetadataLoader(context.getApplicationContext());
        }
        return instance;
    }

    public void loadThumbnail(VideoItem video, ThumbnailCallback callback) {
        executor.execute(() -> {
            Bitmap thumbnail = readThumbnail(video);
            mainHandler.post(() -> callback.onThumbnailLoaded(thumbnail));
        });
    }

    /** Returns the duration if it is already in memory, otherwise null. */
    public Long peekDuration(VideoItem video) {
        return durations.get(cacheKey(video));
    }

    public void loadDuration(VideoItem video, DurationCallback callback) {
        executor.execute(() -> {
            Long duration = readDuration(video);
            mainHandler.post(() -> callback.onDurationLoaded(duration));
        });
    }

    /** Loads every duration on one background thread. Cancel the returned task to stop early. */
    public Future<?> precacheDurations(List<VideoItem> videos, ProgressCallback callback) {
        List<VideoItem> snapshot = new ArrayList<>(videos);
        return executor.submit(() -> {
            int processed = 0;
            for (VideoItem video : snapshot) {
                if (Thread.currentThread().isInterrupted()) return;
                readDuration(video);
                int done = ++processed;
                mainHandler.post(() -> callback.onProgress(done, snapshot.size()));
            }
        });
    }

    public void clearCache() {
        executor.execute(() -> {
            durations.clear();
            deleteFiles(cacheDir);
        });
    }

    private Long readDuration(VideoItem video) {
        String key = cacheKey(video);
        Long duration = durations.get(key);
        if (duration != null) return duration;

        File cacheFile = new File(cacheDir, key + ".duration");
        duration = readCachedDuration(cacheFile);
        if (duration == null) {
            duration = extractDuration(video);
            // Failures are not cached, so that a temporary one is retried
            if (duration == null) return null;
            writeCachedDuration(cacheFile, duration);
        }
        durations.put(key, duration);
        return duration;
    }

    private static Long readCachedDuration(File cacheFile) {
        if (!cacheFile.exists()) return null;
        try (BufferedReader reader = new BufferedReader(new FileReader(cacheFile))) {
            return parseDuration(reader.readLine());
        } catch (IOException e) {
            Log.w(TAG, "Failed to read cached duration", e);
            return null;
        }
    }

    private void writeCachedDuration(File cacheFile, long duration) {
        cacheDir.mkdirs();
        try (FileWriter writer = new FileWriter(cacheFile)) {
            writer.write(String.valueOf(duration));
        } catch (IOException e) {
            Log.w(TAG, "Failed to cache duration", e);
        }
    }

    private Long extractDuration(VideoItem video) {
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(context, video.uri);
            return parseDuration(
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
        } catch (RuntimeException e) {
            Log.w(TAG, "Failed to read duration of " + video, e);
            return null;
        } finally {
            release(retriever);
        }
    }

    private static Long parseDuration(String milliseconds) {
        if (milliseconds == null) return null;
        try {
            return Long.valueOf(milliseconds);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private Bitmap readThumbnail(VideoItem video) {
        File cacheFile = new File(cacheDir, cacheKey(video) + ".jpg");
        if (cacheFile.exists()) {
            Bitmap cached = BitmapFactory.decodeFile(cacheFile.getPath());
            if (cached != null) return cached;
        }

        Bitmap thumbnail = extractThumbnail(video);
        if (thumbnail != null) {
            cacheDir.mkdirs();
            try (FileOutputStream out = new FileOutputStream(cacheFile)) {
                thumbnail.compress(Bitmap.CompressFormat.JPEG, 85, out);
            } catch (IOException e) {
                Log.w(TAG, "Failed to cache thumbnail", e);
            }
        }
        return thumbnail;
    }

    private Bitmap extractThumbnail(VideoItem video) {
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(context, video.uri);
            Long duration = parseDuration(
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
            // Halfway through, or one second in if the duration is unknown
            long timeMicros = duration != null ? duration / 2 * 1000 : 1_000_000;
            Bitmap frame = retriever.getFrameAtTime(timeMicros,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            return frame != null ? scaleDown(frame) : null;
        } catch (RuntimeException e) {
            Log.w(TAG, "Failed to make thumbnail of " + video, e);
            return null;
        } finally {
            release(retriever);
        }
    }

    /** Keeps the video's shape; the tile crops it to fit. */
    private static Bitmap scaleDown(Bitmap frame) {
        int longestSide = Math.max(frame.getWidth(), frame.getHeight());
        if (longestSide <= THUMBNAIL_MAX_SIDE) return frame;
        float scale = (float) THUMBNAIL_MAX_SIDE / longestSide;
        return Bitmap.createScaledBitmap(frame,
                Math.max(1, Math.round(frame.getWidth() * scale)),
                Math.max(1, Math.round(frame.getHeight() * scale)), true);
    }

    private static void release(MediaMetadataRetriever retriever) {
        try {
            retriever.release();
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "Failed to release retriever", e);
        }
    }

    /** Includes the modified time, so a changed video gets a new entry. */
    private static String cacheKey(VideoItem video) {
        try {
            byte[] hash = MessageDigest.getInstance("MD5")
                    .digest((video.uri + "_" + video.lastModified).getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : hash) {
                hex.append(Character.forDigit((b >> 4) & 0xf, 16));
                hex.append(Character.forDigit(b & 0xf, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError("Android always provides MD5", e);
        }
    }

    private void cleanUpDisk() {
        // Older versions stored stretched thumbnails here
        File legacyDir = new File(context.getCacheDir(), LEGACY_CACHE_DIR_NAME);
        deleteFiles(legacyDir);
        legacyDir.delete();

        File[] files = cacheDir.listFiles();
        if (files == null) return;
        long totalSize = 0;
        for (File file : files) {
            totalSize += file.length();
        }
        if (totalSize <= CACHE_MAX_BYTES) return;

        // Read each time once: sorting on a value that can change midway is not safe
        Map<File, Long> modified = new HashMap<>();
        for (File file : files) {
            modified.put(file, file.lastModified());
        }
        Arrays.sort(files, (a, b) -> Long.compare(modified.get(a), modified.get(b)));
        for (File file : files) {
            if (totalSize <= CACHE_MAX_BYTES) break;
            totalSize -= file.length();
            file.delete();
        }
    }

    private static void deleteFiles(File dir) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File file : files) {
            file.delete();
        }
    }
}
