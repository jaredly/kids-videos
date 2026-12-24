package com.example.kidsvideos;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.util.Log;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** The folders a parent has chosen, the videos in them, and the saved sort order. */
public class VideoRepository {
    private static final String TAG = "VideoRepository";
    private static final String PREFS_NAME = "KidsVideosPrefs";
    private static final String PREF_FOLDERS = "selected_folder_uris";
    private static final String PREF_SORT_ORDER = "sort_order";
    private static final String SORT_DATE_ASC = "date_asc";
    private static final String SORT_DATE_DESC = "date_desc";
    private static final String[] VIDEO_EXTENSIONS = {
        ".mp4", ".avi", ".mkv", ".mov", ".wmv", ".flv", ".webm", ".m4v", ".3gp"
    };

    /** The outcome of reading every folder. */
    public static final class ScanResult {
        public final List<VideoItem> videos;
        public final int unavailableFolders;

        ScanResult(List<VideoItem> videos, int unavailableFolders) {
            this.videos = videos;
            this.unavailableFolders = unavailableFolders;
        }
    }

    private final ContentResolver resolver;
    private final SharedPreferences prefs;

    public VideoRepository(Context context) {
        resolver = context.getContentResolver();
        prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public List<Uri> getFolders() {
        List<String> saved = new ArrayList<>(savedFolders());
        Collections.sort(saved);
        List<Uri> folders = new ArrayList<>();
        for (String folder : saved) {
            folders.add(Uri.parse(folder));
        }
        return folders;
    }

    /** Returns false if the folder was already in the library. */
    public boolean addFolder(Uri folder) {
        resolver.takePersistableUriPermission(folder, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        Set<String> folders = savedFolders();
        if (!folders.add(folder.toString())) return false;
        saveFolders(folders);
        return true;
    }

    public void removeFolder(Uri folder) {
        Set<String> folders = savedFolders();
        folders.remove(folder.toString());
        saveFolders(folders);
        releaseAccess(folder);
    }

    public void clearFolders() {
        List<Uri> folders = getFolders();
        saveFolders(new HashSet<>());
        for (Uri folder : folders) {
            releaseAccess(folder);
        }
    }

    public boolean isNewestFirst() {
        return !SORT_DATE_ASC.equals(prefs.getString(PREF_SORT_ORDER, SORT_DATE_DESC));
    }

    public void setNewestFirst(boolean newestFirst) {
        prefs.edit().putString(PREF_SORT_ORDER, newestFirst ? SORT_DATE_DESC : SORT_DATE_ASC).apply();
    }

    /**
     * Lists the videos directly inside each folder. Queries storage, so call it off the main thread.
     * Unavailable folders are only counted: they may come back, for example on a removed SD card.
     */
    public ScanResult scan(Collection<Uri> folders) {
        List<VideoItem> videos = new ArrayList<>();
        int unavailable = 0;
        for (Uri folder : folders) {
            try {
                List<VideoItem> found = listVideos(folder);
                if (found == null) {
                    unavailable++;
                } else {
                    videos.addAll(found);
                }
            } catch (RuntimeException e) {
                // Lost access (SecurityException), or the storage provider rejected the folder
                Log.w(TAG, "Could not read folder", e);
                unavailable++;
            }
        }
        return new ScanResult(videos, unavailable);
    }

    /** Returns null if the folder is unavailable. */
    private List<VideoItem> listVideos(Uri folder) {
        String folderId = DocumentsContract.getTreeDocumentId(folder);

        // A missing folder can list as merely empty, so check that it exists first
        Uri folderDocument = DocumentsContract.buildDocumentUriUsingTree(folder, folderId);
        try (Cursor cursor = resolver.query(folderDocument,
                new String[] {Document.COLUMN_DOCUMENT_ID}, null, null, null)) {
            if (cursor == null || !cursor.moveToFirst()) return null;
        }

        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(folder, folderId);
        String[] columns = {
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_LAST_MODIFIED
        };
        try (Cursor cursor = resolver.query(children, columns, null, null, null)) {
            if (cursor == null) return null;
            List<VideoItem> videos = new ArrayList<>();
            while (cursor.moveToNext()) {
                String name = cursor.getString(1);
                boolean isFolder = Document.MIME_TYPE_DIR.equals(cursor.getString(2));
                if (!isFolder && isVideoName(name)) {
                    Uri uri = DocumentsContract.buildDocumentUriUsingTree(folder, cursor.getString(0));
                    videos.add(new VideoItem(uri, name, cursor.getLong(3)));
                }
            }
            return videos;
        }
    }

    /** A short name for a folder, such as "Movies/Cartoons" or "1234-ABCD:Cartoons". */
    public static String folderLabel(Uri folder) {
        String id = DocumentsContract.getTreeDocumentId(folder);
        if (id.equals("primary:")) return "Internal storage";
        return id.startsWith("primary:") ? id.substring("primary:".length()) : id;
    }

    private static boolean isVideoName(String name) {
        if (name == null) return false;
        String lowerCase = name.toLowerCase(Locale.ROOT);
        for (String extension : VIDEO_EXTENSIONS) {
            if (lowerCase.endsWith(extension)) return true;
        }
        return false;
    }

    private void releaseAccess(Uri folder) {
        try {
            resolver.releasePersistableUriPermission(folder, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException e) {
            Log.d(TAG, "Access to the folder was already gone", e);
        }
    }

    private Set<String> savedFolders() {
        // Copy: the set returned by SharedPreferences must not be modified
        return new HashSet<>(prefs.getStringSet(PREF_FOLDERS, Collections.emptySet()));
    }

    private void saveFolders(Set<String> folders) {
        prefs.edit().putStringSet(PREF_FOLDERS, folders).apply();
    }
}
