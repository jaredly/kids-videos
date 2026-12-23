package com.example.kidsvideos;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;

import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowToast;

import java.lang.reflect.Field;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class MainActivityTest {

    private static final String AUTHORITY = "com.android.externalstorage.documents";
    private static final String PREFS_NAME = "KidsVideosPrefs";
    private static final String PREF_FOLDERS = "selected_folder_uris";

    private Context context;

    @Before
    public void setUp() throws Exception {
        context = ApplicationProvider.getApplicationContext();
        resetThumbnailCache();
        FakeDocumentsProvider.folders.clear();
        Robolectric.buildContentProvider(FakeDocumentsProvider.class).create(AUTHORITY);
    }

    @Test
    public void recreate_keepsListingVideos() {
        FakeDocumentsProvider.folders.put("primary:Cartoons", 5);
        selectFolders("primary:Cartoons");

        ActivityController<MainActivity> controller = launch();
        assertEquals(5, listedVideoCount(controller.get()));

        controller.recreate();

        assertEquals(5, listedVideoCount(controller.get()));
    }

    @Test
    public void inaccessibleFolders_areKeptAndReportedOnce() {
        Set<String> selected = selectFolders("1234-ABCD:A", "1234-ABCD:B");

        MainActivity activity = launch().get();

        assertEquals(0, listedVideoCount(activity));
        assertEquals(selected, savedFolders());
        assertEquals(1, ShadowToast.shownToastCount());
        assertEquals("2 folders are currently unavailable", ShadowToast.getTextOfLatestToast());
        assertTrue(subtitle(activity).endsWith("2 folders selected (2 unavailable)"));
    }

    @Test
    public void inaccessibleFolder_doesNotHideAccessibleOne() {
        FakeDocumentsProvider.folders.put("primary:Cartoons", 3);
        Set<String> selected = selectFolders("primary:Cartoons", "1234-ABCD:A");

        MainActivity activity = launch().get();

        assertEquals(3, listedVideoCount(activity));
        assertEquals(selected, savedFolders());
        assertEquals("1 folder is currently unavailable", ShadowToast.getTextOfLatestToast());
        assertTrue(subtitle(activity).contains("2 folders selected (1 unavailable)"));
    }

    private static ActivityController<MainActivity> launch() {
        return Robolectric.buildActivity(MainActivity.class).setup();
    }

    private static int listedVideoCount(MainActivity activity) {
        RecyclerView list = activity.findViewById(R.id.recycler_videos);
        return list.getAdapter().getItemCount();
    }

    private static String subtitle(MainActivity activity) {
        return activity.getSupportActionBar().getSubtitle().toString();
    }

    /** Saves the folders as selected by the user, with a persisted read grant for each. */
    private Set<String> selectFolders(String... documentIds) {
        Set<String> uris = new HashSet<>();
        for (String documentId : documentIds) {
            Uri uri = DocumentsContract.buildTreeDocumentUri(AUTHORITY, documentId);
            context.getContentResolver()
                .takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            uris.add(uri.toString());
        }
        prefs().edit().putStringSet(PREF_FOLDERS, new HashSet<>(uris)).commit();
        return uris;
    }

    private Set<String> savedFolders() {
        return prefs().getStringSet(PREF_FOLDERS, Collections.emptySet());
    }

    private SharedPreferences prefs() {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    /** The singleton outlives a test, but its Context and executors must not. */
    private static void resetThumbnailCache() throws Exception {
        Field instance = ThumbnailCache.class.getDeclaredField("instance");
        instance.setAccessible(true);
        instance.set(null, null);
    }

    /** Serves the folders in {@link #folders}; any other folder looks like it is on a removed card. */
    public static class FakeDocumentsProvider extends ContentProvider {

        /** Folder document id to number of videos in it. */
        static final Map<String, Integer> folders = new HashMap<>();

        @Override
        public boolean onCreate() {
            return true;
        }

        @Override
        public Cursor query(Uri uri, String[] projection, String selection,
                            String[] selectionArgs, String sortOrder) {
            MatrixCursor cursor = new MatrixCursor(projection);
            Integer videoCount = folders.get(DocumentsContract.getTreeDocumentId(uri));
            if (videoCount == null) {
                return cursor;
            }
            String documentId = DocumentsContract.getDocumentId(uri);
            if ("children".equals(uri.getLastPathSegment())) {
                for (int i = 0; i < videoCount; i++) {
                    addDocument(cursor, documentId + "/" + i + ".mp4");
                }
            } else {
                addDocument(cursor, documentId);
            }
            return cursor;
        }

        private static void addDocument(MatrixCursor cursor, String documentId) {
            boolean isVideo = documentId.endsWith(".mp4");
            MatrixCursor.RowBuilder row = cursor.newRow();
            row.add(Document.COLUMN_DOCUMENT_ID, documentId);
            row.add(Document.COLUMN_DISPLAY_NAME, documentId.substring(documentId.lastIndexOf('/') + 1));
            row.add(Document.COLUMN_MIME_TYPE, isVideo ? "video/mp4" : Document.MIME_TYPE_DIR);
            row.add(Document.COLUMN_LAST_MODIFIED, 1000L);
        }

        @Override
        public String getType(Uri uri) {
            return null;
        }

        @Override
        public Uri insert(Uri uri, ContentValues values) {
            throw new UnsupportedOperationException();
        }

        @Override
        public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
            throw new UnsupportedOperationException();
        }

        @Override
        public int delete(Uri uri, String selection, String[] selectionArgs) {
            throw new UnsupportedOperationException();
        }
    }
}
