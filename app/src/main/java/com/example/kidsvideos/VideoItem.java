package com.example.kidsvideos;

import android.net.Uri;

/** A video in the library. Plain values: reading them never touches storage. */
public final class VideoItem {
    public final Uri uri;
    public final String name;
    public final long lastModified;

    public VideoItem(Uri uri, String name, long lastModified) {
        this.uri = uri;
        this.name = name;
        this.lastModified = lastModified;
    }

    @Override
    public boolean equals(Object other) {
        if (!(other instanceof VideoItem)) return false;
        VideoItem that = (VideoItem) other;
        return uri.equals(that.uri) && name.equals(that.name) && lastModified == that.lastModified;
    }

    @Override
    public int hashCode() {
        return uri.hashCode();
    }

    @Override
    public String toString() {
        return name + " (" + uri + ")";
    }
}
