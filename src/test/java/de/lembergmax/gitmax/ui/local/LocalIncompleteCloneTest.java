package de.lembergmax.gitmax.ui.local;

import static de.lembergmax.gitmax.ui.local.LocalScreen.awaitRow;
import static de.lembergmax.gitmax.ui.local.LocalScreen.fact;
import static de.lembergmax.gitmax.ui.local.LocalScreen.menu;
import static de.lembergmax.gitmax.ui.local.LocalScreen.row;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.view.View;

import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.google.android.material.bottomnavigation.BottomNavigationView;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ops.OperationEntry;
import de.lembergmax.gitmax.ops.OperationKind;
import de.lembergmax.gitmax.ui.AllFilesAccessShadow;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.Snackbars;
import de.lembergmax.gitmax.ui.Taps;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.StoredConfig;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.CountDownLatch;

/** Ein abgebrochener Klon in „Lokal“: Er wird nie ungefragt gelöscht und lässt sich fortsetzen oder verwerfen. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = AllFilesAccessShadow.class)
public final class LocalIncompleteCloneTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final LocalScreen screen = new LocalScreen(folder);
    private ServerSocket silentServer;
    private File half;

    @Before
    public void setUp() throws Exception {
        screen.grantAccess();
        // Ein Server, der die Verbindung annimmt und schweigt: Ein fortgesetzter Klon läuft, bis er abgebrochen wird.
        silentServer = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
        half = halfClone("halb", "https://127.0.0.1:" + silentServer.getLocalPort() + "/max/halb.git");
    }

    @After
    public void tearDown() throws IOException {
        // Erst der Server: Ein Klon, der auf seine Antwort wartet, bemerkt den Abbruch erst, wenn die Verbindung fällt.
        silentServer.close();
        screen.stopOperations();
    }

    @Test
    public void theRowSaysThatItIsIncompleteAndClosingTheQuestionChangesNothing() {
        screen.open((fragment, root) -> {
            final View row = awaitRow(root, "halb");
            assertEquals(fragment.getString(R.string.local_row_incomplete), fact(row, R.id.branch));
            assertEquals("halb, " + fragment.getString(R.string.local_row_incomplete), row.getContentDescription().toString());

            row.performClick();
            final AlertDialog dialog = question(fragment);
            assertEquals(fragment.getString(R.string.local_incomplete_body, "halb"), Taps.message(dialog));
            Taps.press(dialog, AlertDialog.BUTTON_NEUTRAL);

            assertTrue(screen.entries().isEmpty());
            assertTrue(marker().isFile());
        });
    }

    @Test
    public void resumingQueuesTheCloneAgainAndTheRowThenLeadsToTheActivity() {
        screen.open((fragment, root) -> {
            final BottomNavigationView tabs = LocalScreen.navigationBar(fragment);
            awaitRow(root, "halb").performClick();
            final AlertDialog dialog = question(fragment);

            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            Snackbars.tapAction(fragment, fragment.getString(R.string.local_incomplete_resumed));
            assertEquals(R.id.activityFragment, tabs.getSelectedItemId());

            Screens.await(() -> screen.entries().size() == 1);
            final OperationEntry entry = screen.entries().get(0);
            assertEquals(OperationKind.CLONE, entry.kind());
            assertEquals(half.getAbsolutePath(), entry.directory());

            tabs.setSelectedItemId(R.id.localFragment);
            row(root, "halb").performClick();
            assertEquals("Solange er läuft, führt die Zeile zur Aktivität", R.id.activityFragment, tabs.getSelectedItemId());
        });
    }

    @Test
    public void discardingAsksASecondTimeAndOnlyThenDeletes() {
        screen.open((fragment, root) -> {
            awaitRow(root, "halb").performClick();
            Taps.cancel(question(fragment));
            AlertDialog confirm = Taps.awaitDialog(fragment.getString(R.string.local_incomplete_discard_title));
            assertEquals(fragment.getString(R.string.local_incomplete_discard_body, "halb"), Taps.message(confirm));
            Taps.cancel(confirm);
            assertTrue("„Behalten“ behält alles", marker().isFile());

            row(root, "halb").performClick();
            Taps.cancel(question(fragment));
            confirm = Taps.awaitDialog(fragment.getString(R.string.local_incomplete_discard_title));
            Taps.confirm(confirm);

            Screens.await(() -> !half.exists());
            Screens.await(() -> row(root, "halb") == null);
        });
    }

    @Test
    public void aCloneThatRunsAgainInTheMeantimeIsNotDeleted() {
        final CountDownLatch release = new CountDownLatch(1);

        screen.open((fragment, root) -> {
            awaitRow(root, "halb").performClick();
            Taps.cancel(question(fragment));
            final AlertDialog confirm = Taps.awaitDialog(fragment.getString(R.string.local_incomplete_discard_title));
            screen.services.operations().enqueue(LocalScreen.blocking(half, 0.1f, release));
            Screens.await(() -> !screen.entries().isEmpty());

            Taps.confirm(confirm);

            Snackbars.await(fragment, fragment.getString(R.string.local_incomplete_discard_failed));
            assertTrue(marker().isFile());
            release.countDown();
        });
    }

    @Test
    public void batchActionsLeaveAHalfCloneAlone() throws Exception {
        screen.open((fragment, root) -> {
            awaitRow(root, "halb").performLongClick();

            menu(root, R.id.action_fetch_selected);
            Snackbars.await(fragment, fragment.getString(R.string.local_nothing_to_do));

            row(root, "halb").performLongClick();
            menu(root, R.id.action_sync_selected);
            Snackbars.await(fragment, fragment.getString(R.string.local_nothing_to_do));

            row(root, "halb").performLongClick();
            menu(root, R.id.action_update_selected);

            assertTrue(screen.entries().isEmpty());
        });
    }

    private File marker() {
        return new File(half, ".git/GITMAX_PARTIAL_CLONE");
    }

    private static AlertDialog question(
            final Fragment fragment
    ) {
        return Taps.awaitDialog(fragment.getString(R.string.local_incomplete_title));
    }

    /** So sieht ein abgebrochener Klon aus: Markierung und ein schon geladenes Paket, nichts ausgecheckt. */
    private File halfClone(
            final String name,
            final String origin
    ) throws Exception {
        final File repo = new File(screen.workspace(), name);
        try (Git git = Git.init().setInitialBranch("main").setDirectory(repo).call()) {
            final StoredConfig config = git.getRepository().getConfig();
            config.setString("remote", "origin", "url", origin);
            config.save();
        }
        Files.write(new File(repo, ".git/GITMAX_PARTIAL_CLONE").toPath(), "half".getBytes(StandardCharsets.UTF_8));
        final File pack = new File(repo, ".git/objects/pack/pack-test.pack");
        Files.createDirectories(pack.getParentFile().toPath());
        Files.write(pack.toPath(), new byte[] {1});
        return repo;
    }
}
