package de.lembergmax.gitmax.ops;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.ActivityManager;
import android.app.Application;
import android.app.Notification;
import android.app.NotificationManager;
import android.os.Process;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.work.ListenableWorker;
import androidx.work.testing.TestWorkerBuilder;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.storage.AppSettings;
import de.lembergmax.gitmax.ui.AllFilesAccessShadow;
import de.lembergmax.gitmax.ui.ShortcutActions;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.BranchTrackingStatus;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.Executors;

/** Prüft den Abruf im Hintergrund von der Arbeit bis zur Meldung, gegen ein lokales Bare-Repo. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = AllFilesAccessShadow.class)
public final class BackgroundFetchWorkerTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private final Application app = ApplicationProvider.getApplicationContext();
    private final ServiceLocator services = ServiceLocator.from(app);
    private final NotificationManager notifications = app.getSystemService(NotificationManager.class);
    private File remote;
    private File work;

    @Before
    public void setUp() throws Exception {
        remote = folder.newFolder("remote.git");
        Git.init().setBare(true).setInitialBranch("main").setDirectory(remote).call().close();
        final File seed = folder.newFolder("seed");
        try (Git git = Git.init().setInitialBranch("main").setDirectory(seed).call()) {
            commit(git, seed, "a.txt", "1\n");
            git.push().setRemote(remote.getAbsolutePath()).add("main").call();
        }
        final File root = folder.newFolder("arbeit");
        work = new File(root, "projekt");
        Git.cloneRepository().setURI(remote.getAbsolutePath()).setDirectory(work).call().close();
        services.workspace().addRoot(root);
        services.settings().setBackgroundFetch(AppSettings.FetchInterval.SIX_HOURS);
        // Robolectric hält den Testprozess für sichtbar; die Arbeit läuft aber gewöhnlich ohne offene App.
        appIs(ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED);
    }

    @Test
    public void newCommitsAreReportedOnce() throws Exception {
        pushFromElsewhere("b.txt");

        assertEquals(ListenableWorker.Result.success(), runWorker());

        final Notification news = news();
        assertNotNull(news);
        assertEquals(app.getResources().getQuantityString(R.plurals.notification_news_title, 1, 1),
                news.extras.getString(Notification.EXTRA_TITLE));
        assertEquals("projekt", String.valueOf(news.extras.getCharSequence(Notification.EXTRA_TEXT)));
        assertEquals(ShortcutActions.SHOW_BEHIND, shadowOf(news.contentIntent).getSavedIntent().getAction());
        assertEquals(1, behind());
        assertTrue(services.settings().lastBackgroundFetchMillis() > 0L);

        notifications.cancelAll();
        runWorker();

        assertNull(news());
    }

    @Test
    public void whileTheAppIsOnScreenItFetchesButDoesNotNotify() throws Exception {
        appIs(ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND);
        pushFromElsewhere("b.txt");

        runWorker();

        assertNull(news());
        assertEquals(1, behind());
    }

    @Test
    public void furtherCommitsAreReportedAgain() throws Exception {
        pushFromElsewhere("b.txt");
        runWorker();
        notifications.cancelAll();
        pushFromElsewhere("c.txt");

        runWorker();

        assertNotNull(news());
        assertEquals(2, behind());
    }

    @Test
    public void anExcludedRepoIsLeftAlone() throws Exception {
        services.repoSettings().setBackgroundFetch(work, false);
        pushFromElsewhere("b.txt");

        runWorker();

        assertNull(news());
        assertEquals(0, behind());
    }

    @Test
    public void aRepoThatIsBusyIsLeftAlone() throws Exception {
        assertTrue(services.operations().queue().tryReserve(work));
        pushFromElsewhere("b.txt");

        runWorker();

        assertEquals(0, behind());
        services.operations().queue().release(work);
    }

    @Test
    public void anUnfinishedCloneIsLeftAlone() throws Exception {
        Files.write(new File(work, ".git/GITMAX_PARTIAL_CLONE").toPath(), "x".getBytes(StandardCharsets.UTF_8));
        pushFromElsewhere("b.txt");

        runWorker();

        assertEquals(0, behind());
    }

    @Test
    public void aFailingFetchStaysQuietAndTheRunStillSucceeds() throws Exception {
        try (Git git = Git.open(work)) {
            git.getRepository().getConfig().setString("remote", "origin", "url", new File(folder.getRoot(), "gone.git").getAbsolutePath());
            git.getRepository().getConfig().save();
        }

        assertEquals(ListenableWorker.Result.success(), runWorker());

        assertNull(news());
    }

    @Test
    public void nothingHappensWhenTheSettingIsOff() throws Exception {
        services.settings().setBackgroundFetch(AppSettings.FetchInterval.OFF);
        pushFromElsewhere("b.txt");

        runWorker();

        assertEquals(0, behind());
        assertEquals(0L, services.settings().lastBackgroundFetchMillis());
    }

    private void appIs(
            final int importance
    ) {
        final ActivityManager.RunningAppProcessInfo process = new ActivityManager.RunningAppProcessInfo();
        process.pid = Process.myPid();
        process.importance = importance;
        shadowOf(app.getSystemService(ActivityManager.class)).setProcesses(List.of(process));
    }

    private ListenableWorker.Result runWorker() {
        return TestWorkerBuilder.from(app, BackgroundFetchWorker.class, Executors.newSingleThreadExecutor()).build().doWork();
    }

    private Notification news() {
        return shadowOf(notifications).getNotification(NotificationFactory.ID_NEWS);
    }

    private int behind() throws Exception {
        try (Git git = Git.open(work)) {
            return BranchTrackingStatus.of(git.getRepository(), "main").getBehindCount();
        }
    }

    private void pushFromElsewhere(
            final String file
    ) throws Exception {
        final File other = new File(folder.getRoot(), "other");
        if (!other.exists()) {
            Git.cloneRepository().setURI(remote.getAbsolutePath()).setDirectory(other).call().close();
        }
        try (Git git = Git.open(other)) {
            commit(git, other, file, "x\n");
            git.push().call();
        }
    }

    private static void commit(
            final Git git,
            final File directory,
            final String file,
            final String content
    ) throws Exception {
        Files.write(new File(directory, file).toPath(), content.getBytes(StandardCharsets.UTF_8));
        git.add().addFilepattern(file).call();
        git.commit().setMessage(file).setAuthor("T", "t@example.invalid").setCommitter("T", "t@example.invalid").call();
    }
}
