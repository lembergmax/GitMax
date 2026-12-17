package de.lembergmax.gitmax.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;

import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentManager;
import androidx.navigation.NavController;
import androidx.navigation.Navigation;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.ui.repo.RepoDetailFragment;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;

/**
 * Die Intents des Widgets sind von außen nachstellbar: Sie dürfen nur ein bekanntes Repo öffnen oder dessen Sync-Dialog zeigen,
 * nie selbst etwas committen oder pushen.
 */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = AllFilesAccessShadow.class)
public final class MainActivityRepoActionTest {

    /** So lange darf die Prüfung eines Pfads höchstens brauchen, bevor „nichts passiert“ als belegt gilt. */
    private static final long SETTLE_MS = 1_500L;

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final Application app = ApplicationProvider.getApplicationContext();
    private File workspace;
    private File repo;

    @Before
    public void setUp() throws Exception {
        // Robolectric setzt den Schalter des Ersatzes nicht zurück; ein früherer Test kann ihn ausgeschaltet haben.
        AllFilesAccessShadow.grant(true);
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS);
        workspace = folder.newFolder("arbeit");
        ServiceLocator.from(app).workspace().addRoot(workspace);
        repo = SyncRepos.clone(folder.getRoot(), workspace, "projekt");
    }

    @Test
    public void aKnownRepoIsOpenedOnTheLocalTab() {
        try (ActivityScenario<MainActivity> scenario = launch(ShortcutActions.OPEN_REPO, repo.getAbsolutePath())) {
            scenario.onActivity(activity -> {
                final NavController navigation = Navigation.findNavController(activity, R.id.nav_host);
                Screens.await(() -> navigation.getCurrentDestination().getId() == R.id.repoDetailFragment);
                final Bundle arguments = navigation.getCurrentBackStackEntry().getArguments();
                assertEquals(repo.getAbsolutePath(), arguments.getString(RepoDetailFragment.ARG_DIRECTORY));
                assertEquals(Intent.ACTION_MAIN, activity.getIntent().getAction());
            });
        }
    }

    @Test
    public void theSyncActionOnlyShowsTheDialogEvenForACleanRepo() {
        try (ActivityScenario<MainActivity> scenario = launch(ShortcutActions.SYNC_REPO, repo.getAbsolutePath())) {
            scenario.onActivity(activity -> {
                Screens.await(() -> ShadowDialog.getLatestDialog() != null);
                final AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
                Screens.await(() -> dialog.getButton(AlertDialog.BUTTON_POSITIVE) != null
                        && dialog.getButton(AlertDialog.BUTTON_POSITIVE).getVisibility() == View.VISIBLE);
                settle();
                assertTrue(ServiceLocator.from(app).operations().entries().getValue().isEmpty());

                dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();

                Screens.await(() -> ServiceLocator.from(app).operations().entries().getValue().size() == 1);
            });
        }
    }

    @Test
    public void aPathThatIsNoKnownRepoIsIgnored() throws Exception {
        final File outside = SyncRepos.clone(folder.getRoot(), folder.newFolder("anderswo"), "fremd");
        final String traversal = workspace.getAbsolutePath() + "/../anderswo/fremd";
        for (final String path : new String[] {outside.getAbsolutePath(), traversal, workspace.getAbsolutePath(),
                repo.getAbsolutePath() + "/.git", null}) {
            try (ActivityScenario<MainActivity> scenario = launch(ShortcutActions.SYNC_REPO, path)) {
                scenario.onActivity(activity -> {
                    settle();
                    assertNull(path, activity.getSupportFragmentManager().findFragmentByTag("SyncDialog"));
                    assertEquals(R.id.localFragment,
                            Navigation.findNavController(activity, R.id.nav_host).getCurrentDestination().getId());
                });
            }
        }
        assertTrue(ServiceLocator.from(app).operations().entries().getValue().isEmpty());
    }

    @Test
    public void aSecondTapReplacesTheOpenDialog() {
        // Android liefert einen neuen Auftrag an eine pausierte Activity und setzt sie danach fort; erst dann wird er ausgeführt.
        // ActivityScenario verliert nach setIntent die Activity aus den Augen, darum hier der ActivityController.
        final ActivityController<MainActivity> main = Robolectric.buildActivity(
                MainActivity.class, intent(ShortcutActions.SYNC_REPO, repo.getAbsolutePath())).setup();
        try {
            final FragmentManager fragments = main.get().getSupportFragmentManager();
            Screens.await(() -> fragments.findFragmentByTag("SyncDialog") != null);
            final Object first = fragments.findFragmentByTag("SyncDialog");

            main.pause().newIntent(intent(ShortcutActions.SYNC_REPO, repo.getAbsolutePath())).resume().postResume();

            Screens.await(() -> fragments.findFragmentByTag("SyncDialog") != first);
            assertNotNull((DialogFragment) fragments.findFragmentByTag("SyncDialog"));
        } finally {
            main.close();
        }
    }

    private static void settle() {
        final long end = System.currentTimeMillis() + SETTLE_MS;
        Screens.await(() -> {
            ShadowLooper.idleMainLooper();
            return System.currentTimeMillis() >= end;
        });
    }

    private Intent intent(
            final String action,
            final String path
    ) {
        final Intent intent = new Intent(app, MainActivity.class).setAction(action);
        if (path != null) {
            intent.putExtra(ShortcutActions.EXTRA_REPO, path);
        }
        return intent;
    }

    private ActivityScenario<MainActivity> launch(
            final String action,
            final String path
    ) {
        return ActivityScenario.launch(intent(action, path));
    }
}
