package de.lembergmax.gitmax.ui.local;

import static de.lembergmax.gitmax.ui.local.LocalScreen.awaitRow;
import static de.lembergmax.gitmax.ui.local.LocalScreen.fact;
import static de.lembergmax.gitmax.ui.local.LocalScreen.menu;
import static de.lembergmax.gitmax.ui.local.LocalScreen.row;
import static de.lembergmax.gitmax.ui.local.LocalScreen.title;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.os.Bundle;
import android.view.View;

import androidx.appcompat.app.AlertDialog;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.google.android.material.bottomnavigation.BottomNavigationView;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ops.OperationEntry;
import de.lembergmax.gitmax.ops.OperationKind;
import de.lembergmax.gitmax.ops.OperationState;
import de.lembergmax.gitmax.ui.AllFilesAccessShadow;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.Snackbars;
import de.lembergmax.gitmax.ui.SyncRepos;
import de.lembergmax.gitmax.ui.Taps;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.stream.Collectors;

/** Die Sammelaktionen in „Lokal“: welche Repos sie anfassen und was danach im Repo, auf dem Server und in der Warteschlange steht. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = AllFilesAccessShadow.class)
public final class LocalBatchTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final LocalScreen screen = new LocalScreen(folder);

    @Before
    public void setUp() {
        screen.grantAccess();
    }

    @After
    public void tearDown() {
        screen.stopOperations();
    }

    @Test
    public void onlyTheSelectedReposAreUpdatedAndTheActivityIsOneTapAway() throws Exception {
        final File alpha = screen.clone("alpha");
        screen.pushFromElsewhere("alpha", "fern.txt", "a\n");
        final File beta = screen.clone("beta");
        screen.pushFromElsewhere("beta", "fern.txt", "b\n");

        screen.open((fragment, root) -> {
            final BottomNavigationView tabs = LocalScreen.navigationBar(fragment);
            select(root, "alpha");

            LocalScreen.tap(root, R.id.action_update_selected);
            Snackbars.tapAction(fragment, fragment.getString(R.string.clone_started, 1));
            assertEquals(R.id.activityFragment, tabs.getSelectedItemId());

            screen.awaitAllFinished(1);
            assertEquals("a\n", read(alpha, "fern.txt"));
            assertFalse(new File(beta, "fern.txt").exists());
            assertEquals(fragment.getString(R.string.local_title), title(root));
        });
    }

    @Test
    public void aConflictInABatchIsTakenBackCompletely() throws Exception {
        final File alpha = screen.clone("alpha");
        screen.pushFromElsewhere("alpha", "datei.txt", "von dort\n");
        SyncRepos.write(alpha, "datei.txt", "von hier\n");
        SyncRepos.commitAll(alpha, "Hier");
        screen.services.identities().choose(alpha,
                new de.lembergmax.gitmax.domain.model.CommitIdentity("Max", "max@example.invalid"));
        final String before = SyncRepos.head(alpha);

        screen.open((fragment, root) -> {
            select(root, "alpha");

            menu(root, R.id.action_update_selected);

            screen.awaitAllFinished(1);
            assertEquals(OperationState.FAILED, screen.entries().get(0).state());
            assertEquals(before, SyncRepos.head(alpha));
            assertFalse(new File(alpha, ".git/MERGE_HEAD").exists());
            assertEquals("von hier\n", read(alpha, "datei.txt"));
        });
    }

    @Test
    public void updateAllSkipsReposThatHaveNothingToPullFrom() throws Exception {
        screen.clone("mit-server");
        screen.repo("ohne-server");

        screen.open((fragment, root) -> {
            Screens.await(() -> LocalScreen.names(root).size() == 2);

            LocalScreen.tap(root, R.id.action_update_all);
            Snackbars.await(fragment, fragment.getString(R.string.clone_started, 1));

            screen.awaitAllFinished(1);
            assertEquals(List.of("mit-server"), titles(OperationKind.UPDATE));
        });
    }

    @Test
    public void theShortcutUpdatesEverythingOnceTheListIsThere() throws Exception {
        screen.clone("alpha");

        screen.open((fragment, root) -> {
            // Der Kurzbefehl kommt an, bevor die Liste geladen ist.
            fragment.getParentFragmentManager().setFragmentResult(LocalFragment.RESULT_UPDATE_ALL, new Bundle());

            screen.awaitAllFinished(1);
            assertEquals(List.of("alpha"), titles(OperationKind.UPDATE));
        });
    }

    @Test
    public void theShortcutDoesNothingWithoutRepos() throws Exception {
        screen.workspace();

        screen.open((fragment, root) -> {
            fragment.getParentFragmentManager().setFragmentResult(LocalFragment.RESULT_UPDATE_ALL, new Bundle());
            Screens.await(() -> root.findViewById(R.id.empty).getVisibility() == View.VISIBLE);
            // Eine spätere Aktualisierung darf den erledigten Kurzbefehl nicht nachholen.
            screen.repo("spaeter");
            root.findViewById(R.id.empty_secondary).performClick();
            awaitRow(root, "spaeter");

            assertTrue(screen.entries().isEmpty());
        });
    }

    @Test
    public void onlyReposWithSomethingToSendArePushed() throws Exception {
        final File ahead = screen.clone("voraus");
        SyncRepos.write(ahead, "neu.txt", "n\n");
        SyncRepos.commitAll(ahead, "Lokal");
        screen.clone("sauber");

        screen.open((fragment, root) -> {
            Screens.await(() -> row(root, "voraus") != null && fact(row(root, "voraus"), R.id.ahead).equals("1"));
            select(root, "voraus");
            menu(root, R.id.action_select_all);

            menu(root, R.id.action_push_selected);

            screen.awaitAllFinished(1);
            assertEquals(List.of("voraus"), titles(OperationKind.PUSH));
            assertEquals(SyncRepos.head(ahead), SyncRepos.head(screen.server("voraus")));
        });
    }

    @Test
    public void aSelectionWithNothingToPushSaysSo() throws Exception {
        screen.clone("sauber");

        screen.open((fragment, root) -> {
            select(root, "sauber");

            menu(root, R.id.action_push_selected);

            Snackbars.await(fragment, fragment.getString(R.string.local_nothing_to_do));
            assertTrue(screen.entries().isEmpty());
            assertEquals(fragment.getString(R.string.local_title), title(root));
        });
    }

    @Test
    public void fetchingSkipsReposThatCannotBeRead() throws Exception {
        final File alpha = screen.clone("alpha");
        screen.pushFromElsewhere("alpha", "fern.txt", "a\n");
        Files.createDirectories(new File(screen.workspace(), "kaputt/.git").toPath());

        screen.open((fragment, root) -> {
            Screens.await(() -> LocalScreen.names(root).size() == 2);
            select(root, "alpha");
            menu(root, R.id.action_select_all);

            menu(root, R.id.action_fetch_selected);

            screen.awaitAllFinished(1);
            assertEquals(List.of("alpha"), titles(OperationKind.FETCH));
            assertFalse(new File(alpha, "fern.txt").exists());
        });
    }

    @Test
    public void aReposWithARunningOperationIsLeftAlone() throws Exception {
        final File alpha = screen.clone("alpha");
        SyncRepos.write(alpha, "neu.txt", "n\n");
        SyncRepos.commitAll(alpha, "Lokal");
        final CountDownLatch release = new CountDownLatch(1);

        screen.open((fragment, root) -> {
            Screens.await(() -> row(root, "alpha") != null && fact(row(root, "alpha"), R.id.ahead).equals("1"));
            screen.services.operations().enqueue(LocalScreen.blocking(alpha, 0.5f, release));
            Screens.await(() -> screen.entries().stream().anyMatch(entry -> entry.state() == OperationState.RUNNING));

            for (final int action : new int[] {
                    R.id.action_push_selected, R.id.action_fetch_selected, R.id.action_update_selected,
                    R.id.action_sync_selected}) {
                select(root, "alpha");
                LocalScreen.tap(root, action);
                Snackbars.await(fragment, fragment.getString(R.string.local_nothing_to_do));
            }

            assertEquals("Nichts wurde dazugestellt", 1, screen.entries().size());
            release.countDown();
            screen.awaitAllFinished(1);
        });
    }

    @Test
    public void theListRefreshesWhenAnOperationEnds() throws Exception {
        final File alpha = screen.repo("alpha");
        final CountDownLatch release = new CountDownLatch(1);

        screen.open((fragment, root) -> {
            awaitRow(root, "alpha");
            screen.services.operations().enqueue(
                    LocalScreen.blocking(alpha, de.lembergmax.gitmax.git.GitProgress.UNKNOWN, release));
            Screens.await(() -> screen.entries().stream().anyMatch(entry -> entry.state() == OperationState.RUNNING));
            assertEquals("", fact(row(root, "alpha"), R.id.changed));
            // Was der Vorgang im Repo ändert, zeigt die Zeile, sobald er zu Ende ist.
            SyncRepos.write(alpha, "datei.txt", "anders\n");

            release.countDown();

            Screens.await(() -> fact(row(root, "alpha"), R.id.changed).equals("1"));
        });
    }

    @Test
    public void theListAlsoRefreshesAfterAnOperationItNeverSawRunning() throws Exception {
        final File alpha = screen.repo("alpha");

        screen.open((fragment, root) -> {
            Screens.await(() -> row(root, "alpha") != null && fact(row(root, "alpha"), R.id.branch).equals("main"));
            assertEquals("", fact(row(root, "alpha"), R.id.changed));

            screen.runUnseen(alpha, () -> {
                try {
                    SyncRepos.write(alpha, "datei.txt", "anders\n");
                } catch (final Exception failure) {
                    throw new IllegalStateException(failure);
                }
            });

            Screens.await(() -> fact(row(root, "alpha"), R.id.changed).equals("1"));
        });
    }

    @Test
    public void synchronisingWalksThroughTheSelectedReposAndReportsWhatStarted() throws Exception {
        final File alpha = screen.clone("alpha");
        screen.services.identities().choose(alpha,
                new de.lembergmax.gitmax.domain.model.CommitIdentity("Max", "max@example.invalid"));
        SyncRepos.write(alpha, "neu.txt", "n\n");

        screen.open((fragment, root) -> {
            select(root, "alpha");

            menu(root, R.id.action_sync_selected);

            Screens.await(() -> ShadowDialog.getLatestDialog() != null);
            final AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
            Screens.await(() -> dialog.getButton(AlertDialog.BUTTON_POSITIVE) != null
                    && dialog.getButton(AlertDialog.BUTTON_POSITIVE).getVisibility() == View.VISIBLE);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            Snackbars.await(fragment, fragment.getString(R.string.clone_started, 1));

            screen.awaitAllFinished(1);
            assertEquals(SyncRepos.head(alpha), SyncRepos.head(screen.server("alpha")));
        });
    }

    /* Hilfen --------------------------------------------------------------------------------------- */

    private static void select(
            final View root,
            final String name
    ) {
        awaitRow(root, name).performLongClick();
        Screens.await(() -> LocalScreen.offers(root, R.id.action_update_selected));
    }

    /** Leer, solange es die Datei nicht gibt. */
    private static String read(
            final File repo,
            final String path
    ) {
        try {
            return new String(Files.readAllBytes(new File(repo, path).toPath()), StandardCharsets.UTF_8);
        } catch (final IOException missing) {
            return "";
        }
    }

    private List<String> titles(
            final OperationKind kind
    ) {
        return screen.entries().stream().filter(entry -> entry.kind() == kind).map(OperationEntry::title)
                .collect(Collectors.toList());
    }
}
