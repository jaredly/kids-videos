package com.example.kidsvideos;

import android.app.Application;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Holds the video list across rotation. Every method and field is for the main thread only. */
public class LibraryViewModel extends AndroidViewModel {

    /** What the library screen shows. */
    public static final class State {
        public final List<VideoItem> videos;
        public final int folderCount;
        public final int unavailableFolders;

        State(List<VideoItem> videos, int folderCount, int unavailableFolders) {
            this.videos = videos;
            this.folderCount = folderCount;
            this.unavailableFolders = unavailableFolders;
        }
    }

    public static final class Progress {
        public final int processed;
        public final int total;

        Progress(int processed, int total) {
            this.processed = processed;
            this.total = total;
        }
    }

    private final VideoRepository repository;
    private final MediaMetadataLoader metadataLoader;
    private final ExecutorService scanExecutor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final MutableLiveData<State> state = new MutableLiveData<>();
    private final MutableLiveData<Progress> precacheProgress = new MutableLiveData<>();

    // Results from any but the latest scan or precache run are ignored
    private int latestScan = 0;
    private int latestPrecache = 0;
    private Future<?> precacheTask;
    private int reportedUnavailable = 0;

    public LibraryViewModel(@NonNull Application application) {
        super(application);
        repository = new VideoRepository(application);
        metadataLoader = MediaMetadataLoader.getInstance(application);
    }

    /** Has no value until the first scan finishes. */
    public LiveData<State> getState() {
        return state;
    }

    /** Null when no precaching is running. */
    public LiveData<Progress> getPrecacheProgress() {
        return precacheProgress;
    }

    public List<Uri> getFolders() {
        return repository.getFolders();
    }

    /** Rescans the folders in the background. */
    public void refresh() {
        int scan = ++latestScan;
        List<Uri> folders = repository.getFolders();
        scanExecutor.execute(() -> {
            VideoRepository.ScanResult result = repository.scan(folders);
            mainHandler.post(() -> {
                if (scan == latestScan) {
                    showVideos(result.videos, folders.size(), result.unavailableFolders);
                }
            });
        });
    }

    /** Returns false if the folder was already in the library. */
    public boolean addFolder(Uri folder) {
        boolean added = repository.addFolder(folder);
        refresh();
        return added;
    }

    public void removeFolder(Uri folder) {
        repository.removeFolder(folder);
        refresh();
    }

    public void clearFolders() {
        repository.clearFolders();
        refresh();
    }

    public boolean isNewestFirst() {
        return repository.isNewestFirst();
    }

    public void setNewestFirst(boolean newestFirst) {
        repository.setNewestFirst(newestFirst);
        State current = state.getValue();
        if (current != null) {
            state.setValue(new State(sorted(current.videos), current.folderCount,
                    current.unavailableFolders));
        }
    }

    public void clearCache() {
        stopPrecaching();
        metadataLoader.clearCache();
    }

    /**
     * Returns how many folders are unavailable if the user hasn't been told yet, otherwise 0. This
     * keeps the message from repeating on every rotation and refresh.
     */
    public int takeUnavailableToReport() {
        State current = state.getValue();
        int unavailable = current != null ? current.unavailableFolders : 0;
        boolean isNews = unavailable > reportedUnavailable;
        reportedUnavailable = unavailable;
        return isNews ? unavailable : 0;
    }

    private void showVideos(List<VideoItem> videos, int folderCount, int unavailableFolders) {
        State previous = state.getValue();
        boolean changed = previous == null
                || !new HashSet<>(previous.videos).equals(new HashSet<>(videos));
        state.setValue(new State(sorted(videos), folderCount, unavailableFolders));
        if (changed) startPrecaching(videos);
    }

    private List<VideoItem> sorted(List<VideoItem> videos) {
        boolean newestFirst = repository.isNewestFirst();
        List<VideoItem> sorted = new ArrayList<>(videos);
        Collections.sort(sorted, (a, b) -> {
            int byDate = Long.compare(a.lastModified, b.lastModified);
            if (byDate != 0) return newestFirst ? -byDate : byDate;
            return a.name.compareToIgnoreCase(b.name);
        });
        return sorted;
    }

    private void startPrecaching(List<VideoItem> videos) {
        stopPrecaching();
        if (videos.isEmpty()) return;
        int run = latestPrecache;
        precacheProgress.setValue(new Progress(0, videos.size()));
        precacheTask = metadataLoader.precacheDurations(videos, (processed, total) -> {
            if (run == latestPrecache) {
                precacheProgress.setValue(processed < total ? new Progress(processed, total) : null);
            }
        });
    }

    private void stopPrecaching() {
        latestPrecache++;
        if (precacheTask != null) {
            precacheTask.cancel(true);
            precacheTask = null;
        }
        precacheProgress.setValue(null);
    }

    @Override
    protected void onCleared() {
        latestScan++;
        stopPrecaching();
        scanExecutor.shutdown();
    }
}
