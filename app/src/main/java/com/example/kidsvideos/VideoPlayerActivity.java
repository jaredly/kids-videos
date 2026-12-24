package com.example.kidsvideos;

import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.view.View;
import android.widget.ImageButton;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import androidx.appcompat.app.AppCompatActivity;


public class VideoPlayerActivity extends AppCompatActivity {

    private VideoView videoView;
    private ImageButton btnPlayPause;
    private ImageButton btnClose;
    private SeekBar seekBar;
    private TextView tvCurrentTime;
    private TextView tvDuration;
    private View controlsLayout;

    private Handler handler = new Handler();
    private boolean isPlaying = false;
    private boolean isUserSeeking = false;
    private Runnable updateSeekBarRunnable;
    private Runnable hideControlsRunnable;
    private Uri currentVideo;
    private PlaybackPositions positions;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_video_player);

        positions = new PlaybackPositions(this);
        initViews();
        setupVideoPlayer();
        setupControls();
        hideSystemUI();
    }

    private void initViews() {
        videoView = findViewById(R.id.video_view);
        btnPlayPause = findViewById(R.id.btn_play_pause);
        btnClose = findViewById(R.id.btn_close);
        seekBar = findViewById(R.id.seek_bar);
        tvCurrentTime = findViewById(R.id.tv_current_time);
        tvDuration = findViewById(R.id.tv_duration);
        controlsLayout = findViewById(R.id.controls_layout);
    }

    private void setupVideoPlayer() {
        currentVideo = getIntent().getData();
        if (currentVideo == null) {
            finish();
            return;
        }

        // Covers missing files as well as formats this device can't play
        videoView.setOnErrorListener((mediaPlayer, what, extra) -> {
            Toast.makeText(this, "Sorry, this video can't be played", Toast.LENGTH_LONG).show();
            finish();
            return true;
        });

        videoView.setOnPreparedListener(mediaPlayer -> {
            int duration = videoView.getDuration();
            seekBar.setMax(duration);
            tvDuration.setText(TimeFormat.minutesAndSeconds(duration));

            int startPosition = positions.get(currentVideo, duration);
            if (startPosition > 0) videoView.seekTo(startPosition);
            tvCurrentTime.setText(TimeFormat.minutesAndSeconds(startPosition));
            seekBar.setProgress(startPosition);

            // Auto-play
            videoView.start();
            isPlaying = true;
            btnPlayPause.setImageResource(android.R.drawable.ic_media_pause);
            startSeekBarUpdate();

            // Start auto-hide timer when video begins
            startControlsAutoHide();
        });

        videoView.setOnCompletionListener(mediaPlayer -> {
            isPlaying = false;
            btnPlayPause.setImageResource(android.R.drawable.ic_media_play);
            seekBar.setProgress(0);
            tvCurrentTime.setText(TimeFormat.minutesAndSeconds(0));
            stopSeekBarUpdate();
            positions.clear(currentVideo);
        });

        // Show/hide controls on tap
        videoView.setOnClickListener(v -> toggleControlsVisibility());

        videoView.setVideoURI(currentVideo);
    }

    private void setupControls() {
        btnPlayPause.setOnClickListener(v -> togglePlayPause());
        btnClose.setOnClickListener(v -> finish());

        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser) {
                    videoView.seekTo(progress);
                    tvCurrentTime.setText(TimeFormat.minutesAndSeconds(progress));
                    resetControlsAutoHide(); // Reset timer when user scrubs
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
                isUserSeeking = true;
                resetControlsAutoHide(); // Reset timer when user starts seeking
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                isUserSeeking = false;
                int seekPosition = seekBar.getProgress();
                videoView.seekTo(seekPosition);
                tvCurrentTime.setText(TimeFormat.minutesAndSeconds(seekPosition));
                resetControlsAutoHide(); // Reset timer when user finishes seeking
            }
        });
    }

    private void togglePlayPause() {
        if (isPlaying) {
            videoView.pause();
            btnPlayPause.setImageResource(android.R.drawable.ic_media_play);
            stopSeekBarUpdate();
        } else {
            videoView.start();
            btnPlayPause.setImageResource(android.R.drawable.ic_media_pause);
            startSeekBarUpdate();
        }
        isPlaying = !isPlaying;
        resetControlsAutoHide(); // Reset timer when user interacts with play/pause
    }

    private void startSeekBarUpdate() {
        updateSeekBarRunnable = new Runnable() {
            @Override
            public void run() {
                if (!isUserSeeking && videoView.isPlaying()) {
                    int currentPosition = videoView.getCurrentPosition();
                    seekBar.setProgress(currentPosition);
                    tvCurrentTime.setText(TimeFormat.minutesAndSeconds(currentPosition));

                    // Save every 5 seconds, in case the app is killed
                    if (currentPosition % 5000 < 200) { // Within 200ms of a 5-second mark
                        saveCurrentPosition();
                    }
                }
                handler.postDelayed(this, 100); // Update every 100ms for smooth animation
            }
        };
        handler.post(updateSeekBarRunnable);
    }

    private void stopSeekBarUpdate() {
        if (updateSeekBarRunnable != null) {
            handler.removeCallbacks(updateSeekBarRunnable);
        }
    }

    private void toggleControlsVisibility() {
        if (controlsLayout.getVisibility() == View.VISIBLE) {
            hideControls();
        } else {
            showControls();
        }
    }

    private void showControls() {
        controlsLayout.setVisibility(View.VISIBLE);
        startControlsAutoHide();
    }

    private void hideControls() {
        controlsLayout.setVisibility(View.GONE);
        cancelControlsAutoHide();
    }

    private void startControlsAutoHide() {
        // Cancel any existing auto-hide timer
        cancelControlsAutoHide();

        // Start new auto-hide timer
        hideControlsRunnable = () -> hideControls();
        handler.postDelayed(hideControlsRunnable, 3000);
    }

    private void cancelControlsAutoHide() {
        if (hideControlsRunnable != null) {
            handler.removeCallbacks(hideControlsRunnable);
            hideControlsRunnable = null;
        }
    }

    private void resetControlsAutoHide() {
        // Only reset if controls are currently visible
        if (controlsLayout.getVisibility() == View.VISIBLE) {
            startControlsAutoHide();
        }
    }

    private void saveCurrentPosition() {
        int duration = videoView.getDuration();
        if (currentVideo != null && duration > 0) { // Not positive until the video is ready
            positions.save(currentVideo, videoView.getCurrentPosition(), duration);
        }
    }

    private void hideSystemUI() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN |
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    @Override
    protected void onPause() {
        super.onPause();
        saveCurrentPosition();
        if (videoView.isPlaying()) {
            videoView.pause();
            isPlaying = false;
            btnPlayPause.setImageResource(android.R.drawable.ic_media_play);
        }
        stopSeekBarUpdate();
        cancelControlsAutoHide();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        stopSeekBarUpdate();
        cancelControlsAutoHide();
        videoView.stopPlayback();
    }
}