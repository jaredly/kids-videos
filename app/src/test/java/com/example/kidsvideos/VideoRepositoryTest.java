package com.example.kidsvideos;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.net.Uri;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class VideoRepositoryTest {
    private Context context;
    private VideoRepository repository;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        FakeDocumentsProvider.install();
        repository = new VideoRepository(context);
    }

    @Test
    public void scan_listsOnlyVideos() {
        Uri folder = FakeDocumentsProvider.addFolder("primary:A",
                "one.mp4", "TWO.MKV", "notes.txt", "sub", "dir.mp4");

        VideoRepository.ScanResult result = repository.scan(Collections.singletonList(folder));

        assertEquals(Arrays.asList("one.mp4", "TWO.MKV"), names(result));
        assertEquals(1000, result.videos.get(0).lastModified);
        assertEquals("primary:A/one.mp4",
                android.provider.DocumentsContract.getDocumentId(result.videos.get(0).uri));
        assertEquals(0, result.unavailableFolders);
    }

    @Test
    public void scan_usesTwoQueriesHoweverManyVideos() {
        String[] names = new String[200];
        for (int i = 0; i < names.length; i++) names[i] = i + ".mp4";
        Uri folder = FakeDocumentsProvider.addFolder("primary:A", names);

        assertEquals(200, repository.scan(Collections.singletonList(folder)).videos.size());
        assertEquals(2, FakeDocumentsProvider.queries.get());
    }

    @Test
    public void scan_countsMissingAndForbiddenFoldersAndKeepsGoing() {
        Uri missing = FakeDocumentsProvider.treeUri("1234-ABCD:A");
        Uri forbidden = FakeDocumentsProvider.addFolder("primary:B", "hidden.mp4");
        FakeDocumentsProvider.forbidden.add("primary:B");
        Uri good = FakeDocumentsProvider.addFolder("primary:C", "seen.mp4");

        VideoRepository.ScanResult result = repository.scan(Arrays.asList(missing, forbidden, good));

        assertEquals(Collections.singletonList("seen.mp4"), names(result));
        assertEquals(2, result.unavailableFolders);
    }

    @Test
    public void scan_emptyFolderIsNotUnavailable() {
        Uri folder = FakeDocumentsProvider.addFolder("primary:Empty");
        assertEquals(0, repository.scan(Collections.singletonList(folder)).unavailableFolders);
    }

    @Test
    public void addAndRemoveFolder_takeAndReleaseAccess() {
        Uri a = FakeDocumentsProvider.treeUri("primary:A");
        Uri b = FakeDocumentsProvider.treeUri("primary:B");

        assertTrue(repository.addFolder(a));
        assertFalse(repository.addFolder(a));
        assertTrue(repository.addFolder(b));
        assertEquals(2, grants());

        repository.removeFolder(a);

        assertEquals(Collections.singletonList(b), new VideoRepository(context).getFolders());
        assertEquals(1, grants());
        assertEquals(b, context.getContentResolver().getPersistedUriPermissions().get(0).getUri());
    }

    @Test
    public void clearFolders_releasesAllAccess() {
        repository.addFolder(FakeDocumentsProvider.treeUri("primary:A"));
        repository.addFolder(FakeDocumentsProvider.treeUri("primary:B"));

        repository.clearFolders();

        assertTrue(repository.getFolders().isEmpty());
        assertEquals(0, grants());
    }

    @Test
    public void readsPreferencesSavedByOlderVersions() {
        Uri folder = FakeDocumentsProvider.treeUri("primary:A");
        FakeDocumentsProvider.selectFolders(context, folder);
        assertTrue(repository.isNewestFirst());
        context.getSharedPreferences("KidsVideosPrefs", 0).edit()
                .putString("sort_order", "date_asc").commit();

        assertEquals(Collections.singletonList(folder), repository.getFolders());
        assertFalse(repository.isNewestFirst());
    }

    @Test
    public void folderLabel_isReadable() {
        assertEquals("Movies/Cartoons", label("primary:Movies/Cartoons"));
        assertEquals("1234-ABCD:Cartoons", label("1234-ABCD:Cartoons"));
        assertEquals("Internal storage", label("primary:"));
    }

    private static String label(String documentId) {
        return VideoRepository.folderLabel(FakeDocumentsProvider.treeUri(documentId));
    }

    private int grants() {
        return context.getContentResolver().getPersistedUriPermissions().size();
    }

    private static List<String> names(VideoRepository.ScanResult result) {
        List<String> names = new ArrayList<>();
        for (VideoItem video : result.videos) names.add(video.name);
        return names;
    }
}
