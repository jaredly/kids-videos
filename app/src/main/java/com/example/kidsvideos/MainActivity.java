package com.example.kidsvideos;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;

/** The library screen: the video grid, and a menu whose folder actions need authentication. */
public class MainActivity extends AppCompatActivity {

    private static final int AUTHENTICATORS = BiometricManager.Authenticators.BIOMETRIC_WEAK
            | BiometricManager.Authenticators.DEVICE_CREDENTIAL;
    private static final String KEY_PENDING_ACTION = "pending_action";

    private enum FolderAction {
        ADD("Add Folder", "Authenticate to add video folder"),
        REMOVE("Remove Folder", "Authenticate to remove a video folder"),
        CLEAR("Clear All Folders", "Authenticate to clear video collection");

        final String title;
        final String subtitle;

        FolderAction(String title, String subtitle) {
            this.title = title;
            this.subtitle = subtitle;
        }
    }

    private LibraryViewModel library;
    private VideoAdapter videoAdapter;
    private RecyclerView videoGrid;
    private TextView emptyView;
    private BiometricPrompt biometricPrompt;
    // Saved with the activity, because the screen can rotate while the prompt is open
    private FolderAction pendingAction;

    private final ActivityResultLauncher<Intent> folderPickerLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                Intent data = result.getData();
                if (result.getResultCode() == RESULT_OK && data != null && data.getData() != null) {
                    boolean added = library.addFolder(data.getData());
                    toast(added ? "Folder added to collection" : "Folder already in collection");
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        if (savedInstanceState != null) {
            pendingAction = (FolderAction) savedInstanceState.getSerializable(KEY_PENDING_ACTION);
        }

        setSupportActionBar(findViewById(R.id.toolbar));
        emptyView = findViewById(R.id.tv_no_videos);
        videoAdapter = new VideoAdapter(this::playVideo);
        videoGrid = findViewById(R.id.recycler_videos);
        videoGrid.setLayoutManager(new GridLayoutManager(this, 2));
        videoGrid.setAdapter(videoAdapter);
        videoGrid.setHasFixedSize(true);
        videoGrid.setItemViewCacheSize(20);

        biometricPrompt = new BiometricPrompt(this, ContextCompat.getMainExecutor(this),
                new AuthenticationCallback());

        library = new ViewModelProvider(this).get(LibraryViewModel.class);
        library.getState().observe(this, this::showLibrary);
        library.getPrecacheProgress().observe(this, progress -> updateSubtitle());
    }

    @Override
    protected void onStart() {
        super.onStart();
        // Picks up videos and folders that changed while the app was in the background
        library.refresh();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putSerializable(KEY_PENDING_ACTION, pendingAction);
    }

    private void showLibrary(LibraryViewModel.State state) {
        videoAdapter.submitList(state.videos);
        boolean isEmpty = state.videos.isEmpty();
        emptyView.setVisibility(isEmpty ? View.VISIBLE : View.GONE);
        videoGrid.setVisibility(isEmpty ? View.GONE : View.VISIBLE);
        updateSubtitle();

        int unavailable = library.takeUnavailableToReport();
        if (unavailable > 0) {
            toast(unavailable == 1
                    ? "1 folder is currently unavailable"
                    : unavailable + " folders are currently unavailable");
        }
    }

    private void updateSubtitle() {
        LibraryViewModel.State state = library.getState().getValue();
        if (state == null) return; // Still scanning for the first time

        String subtitle;
        if (state.folderCount == 0) {
            subtitle = "No folders selected";
        } else if (state.folderCount == 1) {
            subtitle = "📁 1 folder selected";
        } else {
            subtitle = "📁 " + state.folderCount + " folders selected";
        }
        if (state.unavailableFolders > 0) {
            subtitle += " (" + state.unavailableFolders + " unavailable)";
        }
        LibraryViewModel.Progress progress = library.getPrecacheProgress().getValue();
        if (progress != null) {
            subtitle += " • Optimizing " + progress.processed + "/" + progress.total;
        }
        getSupportActionBar().setSubtitle(subtitle);
    }

    private void playVideo(VideoItem video) {
        startActivity(new Intent(this, VideoPlayerActivity.class).setData(video.uri));
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.main_menu, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.action_add_folder) {
            confirmFolderAction(FolderAction.ADD, "Add another folder to your video collection?");
        } else if (id == R.id.action_remove_folder) {
            confirmFolderAction(FolderAction.REMOVE, "Remove a folder from your video collection?");
        } else if (id == R.id.action_clear_folders) {
            confirmFolderAction(FolderAction.CLEAR, "Remove all selected folders from your collection?");
        } else if (id == R.id.action_sort) {
            showSortDialog();
        } else if (id == R.id.action_clear_cache) {
            showClearCacheDialog();
        } else {
            return super.onOptionsItemSelected(item);
        }
        return true;
    }

    private void showSortDialog() {
        String[] options = {"Date Modified (Newest First)", "Date Modified (Oldest First)"};
        new AlertDialog.Builder(this)
            .setTitle("Sort Videos")
            .setIcon(android.R.drawable.ic_menu_sort_alphabetically)
            .setSingleChoiceItems(options, library.isNewestFirst() ? 0 : 1, (dialog, which) -> {
                library.setNewestFirst(which == 0);
                dialog.dismiss();
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    private void showClearCacheDialog() {
        new AlertDialog.Builder(this)
            .setTitle("Clear Thumbnail Cache")
            .setMessage("This will delete all cached video thumbnails to free up storage space. "
                    + "Thumbnails will be regenerated as needed.\n\nProceed?")
            .setIcon(android.R.drawable.ic_dialog_alert)
            .setPositiveButton("Clear Cache", (dialog, which) -> {
                library.clearCache();
                toast("Thumbnail cache cleared");
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    private void confirmFolderAction(FolderAction action, String question) {
        AlertDialog.Builder dialog = new AlertDialog.Builder(this)
            .setTitle(action.title)
            .setIcon(android.R.drawable.ic_dialog_info);
        if (action != FolderAction.ADD && library.getFolders().isEmpty()) {
            dialog.setMessage("No folders are currently selected.")
                .setPositiveButton("OK", null);
        } else {
            dialog.setMessage(question + "\n\nThis will require authentication.")
                .setPositiveButton(action.title, (d, which) -> authenticate(action))
                .setNegativeButton("Cancel", null);
        }
        dialog.show();
    }

    private void authenticate(FolderAction action) {
        switch (BiometricManager.from(this).canAuthenticate(AUTHENTICATORS)) {
            case BiometricManager.BIOMETRIC_SUCCESS:
                pendingAction = action;
                biometricPrompt.authenticate(new BiometricPrompt.PromptInfo.Builder()
                    .setTitle(action.title)
                    .setSubtitle(action.subtitle)
                    .setDescription("Use your fingerprint, face, or device PIN")
                    .setAllowedAuthenticators(AUTHENTICATORS)
                    .build());
                break;
            case BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE:
            case BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED:
                // The device has no screen lock, so there is nothing to check against
                toast("No lock screen security set up, proceeding...");
                perform(action);
                break;
            default:
                toast("Authentication is unavailable right now. Please try again later.");
                break;
        }
    }

    private class AuthenticationCallback extends BiometricPrompt.AuthenticationCallback {
        @Override
        public void onAuthenticationSucceeded(@NonNull BiometricPrompt.AuthenticationResult result) {
            FolderAction action = pendingAction;
            pendingAction = null;
            if (action != null) perform(action);
        }

        @Override
        public void onAuthenticationError(int errorCode, @NonNull CharSequence message) {
            pendingAction = null;
            toast("Authentication error: " + message);
        }

        @Override
        public void onAuthenticationFailed() {
            toast("Authentication failed");
        }
    }

    /** Only call once the user is authenticated. */
    private void perform(FolderAction action) {
        switch (action) {
            case ADD:
                openFolderPicker();
                break;
            case REMOVE:
                showRemoveFolderDialog();
                break;
            case CLEAR:
                showClearFoldersDialog();
                break;
        }
    }

    private void openFolderPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        // Start in Downloads where supported
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, DocumentsContract.buildDocumentUri(
                    "com.android.externalstorage.documents", "primary:Download"));
        }
        folderPickerLauncher.launch(intent);
    }

    private void showRemoveFolderDialog() {
        List<Uri> folders = library.getFolders();
        String[] names = new String[folders.size()];
        for (int i = 0; i < names.length; i++) {
            names[i] = VideoRepository.folderLabel(folders.get(i));
        }
        new AlertDialog.Builder(this)
            .setTitle("Remove Which Folder?")
            .setItems(names, (dialog, which) -> {
                library.removeFolder(folders.get(which));
                toast("Removed " + names[which]);
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    private void showClearFoldersDialog() {
        new AlertDialog.Builder(this)
            .setTitle("Clear All Folders")
            .setMessage("Remove all " + library.getFolders().size()
                    + " selected folders?\n\nThis will clear your video collection.")
            .setIcon(android.R.drawable.ic_dialog_alert)
            .setPositiveButton("Clear All", (dialog, which) -> {
                library.clearFolders();
                toast("All folders cleared");
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}
