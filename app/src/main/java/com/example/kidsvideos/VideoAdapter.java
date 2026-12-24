package com.example.kidsvideos;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

public class VideoAdapter extends ListAdapter<VideoItem, VideoAdapter.VideoViewHolder> {

    public interface OnVideoClickListener {
        void onVideoClick(VideoItem video);
    }

    private static final DiffUtil.ItemCallback<VideoItem> DIFF =
            new DiffUtil.ItemCallback<VideoItem>() {
                @Override
                public boolean areItemsTheSame(@NonNull VideoItem a, @NonNull VideoItem b) {
                    return a.uri.equals(b.uri);
                }

                @Override
                public boolean areContentsTheSame(@NonNull VideoItem a, @NonNull VideoItem b) {
                    return a.equals(b);
                }
            };

    private final OnVideoClickListener listener;

    public VideoAdapter(OnVideoClickListener listener) {
        super(DIFF);
        this.listener = listener;
    }

    @NonNull
    @Override
    public VideoViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_video, parent, false);
        return new VideoViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull VideoViewHolder holder, int position) {
        holder.bind(getItem(position));
    }

    @Override
    public void onViewRecycled(@NonNull VideoViewHolder holder) {
        holder.boundVideo = null;
    }

    class VideoViewHolder extends RecyclerView.ViewHolder {
        private final ImageView thumbnailView;
        private final TextView nameView;
        private final TextView durationView;
        // Results that arrive after the tile moved on to another video are dropped
        private VideoItem boundVideo;

        VideoViewHolder(@NonNull View itemView) {
            super(itemView);
            thumbnailView = itemView.findViewById(R.id.iv_video_thumbnail);
            nameView = itemView.findViewById(R.id.tv_video_name);
            durationView = itemView.findViewById(R.id.tv_video_duration);
            itemView.setOnClickListener(v -> {
                if (boundVideo != null) listener.onVideoClick(boundVideo);
            });
        }

        void bind(VideoItem video) {
            boundVideo = video;
            nameView.setText(video.name);
            MediaMetadataLoader loader = MediaMetadataLoader.getInstance(itemView.getContext());

            Long knownDuration = loader.peekDuration(video);
            if (knownDuration != null) {
                showDuration(knownDuration);
            } else {
                durationView.setText("Loading...");
                loader.loadDuration(video, duration -> {
                    if (video.equals(boundVideo)) showDuration(duration);
                });
            }

            thumbnailView.setImageResource(android.R.drawable.ic_media_play);
            loader.loadThumbnail(video, thumbnail -> {
                if (thumbnail != null && video.equals(boundVideo)) {
                    thumbnailView.setImageBitmap(thumbnail);
                }
            });
        }

        private void showDuration(Long duration) {
            durationView.setText("Duration: "
                    + (duration != null ? TimeFormat.minutesAndSeconds(duration) : "Unknown"));
        }
    }
}
