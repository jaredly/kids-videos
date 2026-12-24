package com.example.kidsvideos;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;

import org.robolectric.Robolectric;

import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/** Serves the folders in {@link #folders}; any other folder looks like it is on a removed card. */
public class FakeDocumentsProvider extends ContentProvider {
    static final String AUTHORITY = "com.android.externalstorage.documents";

    /** Folder document id to its files, as name to modified time. Names without a dot are folders. */
    static final Map<String, Map<String, Long>> folders = new ConcurrentHashMap<>();
    static final Set<String> forbidden = Collections.synchronizedSet(new HashSet<>());
    static final AtomicInteger queries = new AtomicInteger();
    static final AtomicInteger mainThreadQueries = new AtomicInteger();

    static void install() {
        folders.clear();
        forbidden.clear();
        queries.set(0);
        mainThreadQueries.set(0);
        Robolectric.buildContentProvider(FakeDocumentsProvider.class).create(AUTHORITY);
    }

    /** Adds files with modified times 1000, 2000, and so on. */
    static Uri addFolder(String documentId, String... names) {
        Map<String, Long> files = new LinkedHashMap<>();
        for (String name : names) {
            files.put(name, 1000L * (files.size() + 1));
        }
        folders.put(documentId, files);
        return treeUri(documentId);
    }

    static Uri treeUri(String documentId) {
        return DocumentsContract.buildTreeDocumentUri(AUTHORITY, documentId);
    }

    /** Saves the folders the way a previous run of the app would have. */
    static void selectFolders(Context context, Uri... uris) {
        Set<String> saved = new HashSet<>();
        for (Uri uri : uris) {
            context.getContentResolver()
                    .takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            saved.add(uri.toString());
        }
        context.getSharedPreferences("KidsVideosPrefs", Context.MODE_PRIVATE).edit()
                .putStringSet("selected_folder_uris", saved).commit();
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs,
                        String sortOrder) {
        queries.incrementAndGet();
        if (Looper.myLooper() == Looper.getMainLooper()) mainThreadQueries.incrementAndGet();

        String treeId = DocumentsContract.getTreeDocumentId(uri);
        if (forbidden.contains(treeId)) throw new SecurityException("no access to " + treeId);
        Map<String, Long> files = folders.get(treeId);
        boolean listsChildren = "children".equals(uri.getLastPathSegment());
        MatrixCursor cursor = new MatrixCursor(projection);
        if (listsChildren && files != null) {
            for (Map.Entry<String, Long> file : files.entrySet()) {
                boolean isFolder = !file.getKey().contains(".") || file.getKey().startsWith("dir");
                addRow(cursor, treeId + "/" + file.getKey(), file.getKey(), isFolder, file.getValue());
            }
        } else if (!listsChildren && files != null) {
            addRow(cursor, treeId, treeId, true, 0);
        }
        // Like the real provider, a missing folder lists as empty rather than failing
        return cursor;
    }

    private static void addRow(MatrixCursor cursor, String id, String name, boolean isFolder,
                               long modified) {
        cursor.newRow()
                .add(Document.COLUMN_DOCUMENT_ID, id)
                .add(Document.COLUMN_DISPLAY_NAME, name)
                .add(Document.COLUMN_MIME_TYPE, isFolder ? Document.MIME_TYPE_DIR : "video/mp4")
                .add(Document.COLUMN_LAST_MODIFIED, modified);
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
