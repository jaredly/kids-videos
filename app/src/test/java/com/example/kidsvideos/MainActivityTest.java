package com.example.kidsvideos;

import static com.example.kidsvideos.FakeDocumentsProvider.selectFolders;
import static com.example.kidsvideos.TestSupport.idle;
import static com.example.kidsvideos.TestSupport.idleUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import androidx.appcompat.app.AlertDialog;
import androidx.biometric.BiometricManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ApplicationProvider;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.fakes.RoboMenuItem;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowToast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, instrumentedPackages = "androidx.biometric",
        shadows = MainActivityTest.ShadowBiometricStatus.class)
public class MainActivityTest {

    /** Lets a test choose what the device reports about authentication. */
    @Implements(BiometricManager.class)
    public static class ShadowBiometricStatus {
        static int status;

        @Implementation
        protected int canAuthenticate(int authenticators) {
            return status;
        }
    }

    private final CountDownLatch release = new CountDownLatch(1);
    private Context context;
    private ActivityController<MainActivity> controller;

    @Before
    public void setUp() throws Exception {
        TestSupport.resetLoader();
        TestSupport.resetViewModelFactory();
        FakeDocumentsProvider.install();
        ShadowBiometricStatus.status = BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED;
        context = ApplicationProvider.getApplicationContext();
    }

    @After
    public void tearDown() throws Exception {
        release.countDown();
        if (controller != null) controller.destroy();
        TestSupport.resetLoader();
    }

    @Test
    public void scansOffTheMainThread_andKeepsVideosOnRotation() throws Exception {
        selectFolders(context, FakeDocumentsProvider.addFolder("primary:A", "1.mp4", "2.mp4"));
        launch();
        awaitVideos("2.mp4", "1.mp4");

        controller.recreate();

        awaitVideos("2.mp4", "1.mp4");
        assertEquals(0, FakeDocumentsProvider.mainThreadQueries.get());
    }

    @Test
    public void unavailableFolders_areKeptAndReportedOnce() throws Exception {
        selectFolders(context, FakeDocumentsProvider.addFolder("primary:A", "1.mp4"),
                FakeDocumentsProvider.treeUri("1234-ABCD:A"),
                FakeDocumentsProvider.treeUri("1234-ABCD:B"));
        launch();
        awaitVideos("1.mp4");
        assertTrue(subtitle(), subtitle().contains("3 folders selected (2 unavailable)"));

        controller.recreate();
        controller.pause().stop();
        FakeDocumentsProvider.addFolder("primary:A", "1.mp4", "2.mp4"); // Shows when the rescan is done
        controller.start().resume();
        awaitVideos("2.mp4", "1.mp4");

        assertEquals(1, ShadowToast.shownToastCount());
        assertEquals("2 folders are currently unavailable", ShadowToast.getTextOfLatestToast());
        assertEquals(3, new VideoRepository(context).getFolders().size());
    }

    @Test
    public void newVideosAppearOnReturn() throws Exception {
        selectFolders(context, FakeDocumentsProvider.addFolder("primary:A", "1.mp4"));
        launch();
        awaitVideos("1.mp4");

        controller.pause().stop();
        FakeDocumentsProvider.addFolder("primary:A", "1.mp4", "2.mp4");
        controller.start().resume();

        awaitVideos("2.mp4", "1.mp4");
    }

    @Test
    public void sortingDuringOptimizing_finishesIt() throws Exception {
        selectFolders(context, FakeDocumentsProvider.addFolder("primary:A", "1.mp4", "2.mp4"));
        blockLoader();
        launch();
        awaitVideos("2.mp4", "1.mp4");
        assertTrue(subtitle(), subtitle().endsWith("• Optimizing 0/2"));

        library().setNewestFirst(false);
        awaitVideos("1.mp4", "2.mp4");
        release.countDown();

        idleUntil("optimizing to finish", () -> !subtitle().contains("Optimizing"));
        assertTrue(subtitle(), subtitle().endsWith("1 folder selected"));
    }

    @Test
    public void clearingCacheDuringOptimizing_removesTheMessage() throws Exception {
        selectFolders(context, FakeDocumentsProvider.addFolder("primary:A", "1.mp4", "2.mp4"));
        blockLoader();
        launch();
        awaitVideos("2.mp4", "1.mp4");
        assertTrue(subtitle(), subtitle().contains("Optimizing"));

        library().clearCache();

        assertTrue(subtitle(), subtitle().endsWith("1 folder selected"));
    }

    @Test
    public void removeFolder_removesOnlyThatOne() throws Exception {
        Uri a = FakeDocumentsProvider.addFolder("primary:A", "a.mp4");
        Uri b = FakeDocumentsProvider.addFolder("primary:B", "b.mp4");
        selectFolders(context, a, b);
        launch();
        idleUntil("videos", () -> videos().size() == 2);

        chooseAndConfirm(R.id.action_remove_folder);
        AlertDialog picker = (AlertDialog) ShadowDialog.getLatestDialog();
        assertEquals("A", picker.getListView().getItemAtPosition(0));
        Shadows.shadowOf(picker.getListView()).performItemClick(0);

        awaitVideos("b.mp4");
        assertEquals(Collections.singletonList(b), new VideoRepository(context).getFolders());
    }

    @Test
    public void folderActions_areRefusedWhenAuthenticationIsUnavailable() throws Exception {
        selectFolders(context, FakeDocumentsProvider.addFolder("primary:A", "a.mp4"));
        launch();
        awaitVideos("a.mp4");
        int[] refusals = {
            BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE,
            BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED,
            BiometricManager.BIOMETRIC_ERROR_UNSUPPORTED,
            BiometricManager.BIOMETRIC_STATUS_UNKNOWN
        };
        for (int status : refusals) {
            ShadowBiometricStatus.status = status;
            for (int action : new int[] {R.id.action_add_folder, R.id.action_remove_folder,
                    R.id.action_clear_folders}) {
                android.app.Dialog confirmation = chooseAndConfirm(action);
                assertEquals("no further dialog", confirmation, ShadowDialog.getLatestDialog());
                assertNull("no folder picker",
                        Shadows.shadowOf(controller.get()).getNextStartedActivity());
            }
        }
    }

    @Test
    public void addFolder_opensPickerOnDeviceWithoutLock() throws Exception {
        launch();
        chooseAndConfirm(R.id.action_add_folder);
        Intent started = Shadows.shadowOf(controller.get()).getNextStartedActivity();
        assertNotNull(started);
        assertEquals(Intent.ACTION_OPEN_DOCUMENT_TREE, started.getAction());
    }

    @Test
    public void tappingAVideo_playsIt() throws Exception {
        selectFolders(context, FakeDocumentsProvider.addFolder("primary:A", "a.mp4"));
        launch();
        awaitVideos("a.mp4");
        RecyclerView grid = grid();
        grid.measure(0, 0);
        grid.layout(0, 0, 400, 800);
        grid.getChildAt(0).performClick();

        Intent started = Shadows.shadowOf(controller.get()).getNextStartedActivity();
        assertEquals(VideoPlayerActivity.class.getName(), started.getComponent().getClassName());
        assertTrue(started.getDataString(), started.getDataString().endsWith("a.mp4"));
    }

    private void launch() {
        controller = Robolectric.buildActivity(MainActivity.class).setup();
    }

    /** Holds up all loading of thumbnails and durations until released. */
    private void blockLoader() throws Exception {
        for (int i = 0; i < 3; i++) {
            TestSupport.executorOf(MediaMetadataLoader.getInstance(context)).execute(() -> {
                try {
                    release.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
        }
    }

    private android.app.Dialog chooseAndConfirm(int menuItem) {
        controller.get().onOptionsItemSelected(new RoboMenuItem(menuItem));
        AlertDialog confirmation = (AlertDialog) ShadowDialog.getLatestDialog();
        confirmation.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        idle();
        return confirmation;
    }

    private LibraryViewModel library() {
        return new androidx.lifecycle.ViewModelProvider(controller.get()).get(LibraryViewModel.class);
    }

    private RecyclerView grid() {
        return controller.get().findViewById(R.id.recycler_videos);
    }

    private List<String> videos() {
        List<String> names = new ArrayList<>();
        for (VideoItem video : ((VideoAdapter) grid().getAdapter()).getCurrentList()) {
            names.add(video.name);
        }
        return names;
    }

    private void awaitVideos(String... names) throws Exception {
        idleUntil("videos " + Arrays.toString(names), () -> videos().equals(Arrays.asList(names)));
    }

    private String subtitle() {
        CharSequence subtitle = controller.get().getSupportActionBar().getSubtitle();
        return subtitle != null ? subtitle.toString() : "";
    }
}
