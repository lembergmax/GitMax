package de.lembergmax.gitmax.ui.advanced;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;

import androidx.appcompat.app.AlertDialog;
import androidx.navigation.testing.TestNavHostController;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.google.android.material.textfield.TextInputLayout;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.domain.model.CommitIdentity;
import de.lembergmax.gitmax.domain.model.GitFailureKind;
import de.lembergmax.gitmax.domain.model.UpdateRequest;
import de.lembergmax.gitmax.ops.OperationEntry;
import de.lembergmax.gitmax.ops.OperationTexts;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.SyncRepos;
import de.lembergmax.gitmax.ui.Taps;
import de.lembergmax.gitmax.ui.viewer.FileViewerFragment;

import org.eclipse.jgit.api.Git;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.io.File;
import java.util.List;

/** Einstellungen und Wartung eines Repos: Identität, Strategie, Ausschlüsse, Aufräumen, Verdichten und Submodule. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class RepoToolsScreenTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final Application app = ApplicationProvider.getApplicationContext();
    private final ServiceLocator services = ServiceLocator.from(app);
    private File repo;

    @Before
    public void setUp() throws Exception {
        repo = AdvancedRepo.create(folder.newFolder("projekt"));
    }

    @Test
    public void theValuesOfARepoWithoutSubmodulesAreShown() {
        open((fragment, root) -> {
            assertEquals(text(R.string.tools_identity_none), subtitle(root, R.string.tools_identity));
            assertTrue(subtitle(root, R.string.tools_strategy).startsWith(text(R.string.tools_strategy_merge)));
            assertEquals(text(R.string.tools_prune_on), subtitle(root, R.string.tools_prune));
            assertNull(Taps.item(root, R.id.list, R.id.title, text(R.string.tools_submodules_update)));
        });
    }

    @Test
    public void theIdentityOfARepoIsOnlySavedWithAPlausibleAddress() {
        open((fragment, root) -> {
            tap(root, R.string.tools_identity);
            final AlertDialog dialog = Taps.dialog();
            final EditText name = dialog.findViewById(R.id.name_input);
            final EditText email = dialog.findViewById(R.id.email_input);
            email.setText("keine-adresse");
            Taps.confirm(dialog);
            assertTrue(dialog.isShowing());
            assertEquals(text(R.string.account_detail_error_name),
                    String.valueOf(((TextInputLayout) dialog.findViewById(R.id.name_layout)).getError()));
            assertEquals(text(R.string.account_detail_error_email),
                    String.valueOf(((TextInputLayout) dialog.findViewById(R.id.email_layout)).getError()));
            assertTrue(services.repoSettings().identity(repo).isEmpty());

            name.setText("Ada");
            email.setText("ada@example.invalid");
            Taps.confirm(dialog);

            assertFalse(dialog.isShowing());
            assertEquals(new CommitIdentity("Ada", "ada@example.invalid"), services.repoSettings().identity(repo).orElseThrow());
            Screens.await(() -> subtitle(root, R.string.tools_identity)
                    .equals(app.getString(R.string.tools_identity_value, "Ada", "ada@example.invalid")));

            tap(root, R.string.tools_identity);
            assertEquals("Ada", ((EditText) Taps.dialog().findViewById(R.id.name_input)).getText().toString());
        });
    }

    @Test
    public void theUpdateStrategyIsChosenForThisRepo() {
        open((fragment, root) -> {
            tap(root, R.string.tools_strategy);
            final AlertDialog dialog = Taps.dialog();
            assertEquals(UpdateRequest.Strategy.values().length, dialog.getListView().getAdapter().getCount());
            Taps.pick(dialog, UpdateRequest.Strategy.FAST_FORWARD_ONLY.ordinal());

            assertEquals(UpdateRequest.Strategy.FAST_FORWARD_ONLY, services.repoSettings().updateStrategy(repo));
            Screens.await(() -> subtitle(root, R.string.tools_strategy).startsWith(text(R.string.tools_strategy_ff)));

            tap(root, R.string.tools_strategy);
            Taps.pick(Taps.dialog(), UpdateRequest.Strategy.REBASE.ordinal());
            Screens.await(() -> subtitle(root, R.string.tools_strategy).startsWith(text(R.string.tools_strategy_rebase)));
        });
    }

    @Test
    public void pruningOnFetchIsOnByDefaultAndCanBeSwitchedOff() {
        open((fragment, root) -> {
            tap(root, R.string.tools_prune);
            final AlertDialog dialog = Taps.dialog();
            assertTrue(Taps.switches(dialog).get(0).isChecked());
            Taps.switches(dialog).get(0).setChecked(false);
            Taps.confirm(dialog);

            Taps.awaitSnackbar(fragment, text(R.string.tools_saved));
            Screens.await(() -> subtitle(root, R.string.tools_prune).equals(text(R.string.tools_prune_off)));
        });
    }

    @Test
    public void aLockedConfigurationIsReportedAndNothingChanges() throws Exception {
        assertTrue(new File(repo, ".git/config.lock").createNewFile());

        open((fragment, root) -> {
            tap(root, R.string.tools_prune);
            Taps.switches(Taps.dialog()).get(0).setChecked(false);
            Taps.confirm(Taps.dialog());

            Screens.await(() -> fragment.requireActivity().findViewById(com.google.android.material.R.id.snackbar_text) != null);
            Screens.await(() -> root.findViewById(R.id.progress).getVisibility() == View.INVISIBLE);
            assertEquals(text(R.string.tools_prune_on), subtitle(root, R.string.tools_prune));
        });
    }

    @Test
    public void thePersonalExclusionsAreEditedInPlace() {
        open((fragment, root) -> {
            tap(root, R.string.tools_exclude);
            Screens.await(() -> ShadowDialog.getLatestDialog() != null);
            final AlertDialog dialog = Taps.dialog();
            assertEquals(text(R.string.tools_exclude), Taps.title(dialog));
            Taps.fields(dialog).get(0).setText("*.log\n");
            Taps.confirm(dialog);

            Taps.awaitSnackbar(fragment, text(R.string.tools_saved));
            assertEquals("*.log\n", AdvancedRepo.read(repo, ".git/info/exclude"));
        });
    }

    @Test
    public void theIgnoreFileIsCreatedOnceAndOpenedInTheEditor() {
        open((fragment, root) -> {
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.repoToolsFragment);
            tap(root, R.string.tools_gitignore);

            Screens.await(() -> navigation.getCurrentDestination().getId() == R.id.fileViewerFragment);
            final Bundle arguments = navigation.getCurrentBackStackEntry().getArguments();
            assertEquals(".gitignore", arguments.getString(FileViewerFragment.ARG_PATH));
            assertEquals(repo.getAbsolutePath(), arguments.getString(FileViewerFragment.ARG_DIRECTORY));
            assertTrue(arguments.getBoolean(FileViewerFragment.ARG_EDIT));
            assertTrue(new File(repo, ".gitignore").isFile());
        });
    }

    @Test
    public void anExistingIgnoreFileKeepsItsContent() throws Exception {
        SyncRepos.write(repo, ".gitignore", "build/\n");

        open((fragment, root) -> {
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.repoToolsFragment);
            tap(root, R.string.tools_gitignore);

            Screens.await(() -> navigation.getCurrentDestination().getId() == R.id.fileViewerFragment);
            assertEquals("build/\n", AdvancedRepo.read(repo, ".gitignore"));
        });
    }

    @Test
    public void cleaningWithNothingUntrackedSaysSo() {
        open((fragment, root) -> {
            tap(root, R.string.tools_clean);

            Taps.awaitSnackbar(fragment, text(R.string.tools_clean_nothing));
        });
    }

    @Test
    public void cleaningListsWhatGoesAsksFirstAndSparesTrackedAndIgnoredFiles() throws Exception {
        SyncRepos.write(repo, ".gitignore", "geheim.txt\n");
        SyncRepos.commitAll(repo, "Ausschluss");
        SyncRepos.write(repo, "geheim.txt", "bleibt\n");
        SyncRepos.write(repo, AdvancedRepo.FILE, "geändert\n");
        assertTrue(new File(repo, "ablage").mkdirs());
        SyncRepos.write(repo, "ablage/alt.txt", "a\n");
        SyncRepos.write(repo, "neu.txt", "n\n");

        open((fragment, root) -> {
            tap(root, R.string.tools_clean);
            final AlertDialog first = Taps.awaitDialog(text(R.string.tools_clean_title));
            assertEquals(app.getString(R.string.tools_clean_body, "ablage/\nneu.txt"), Taps.message(first));
            Taps.cancel(first);
            assertTrue(new File(repo, "neu.txt").exists());
            assertTrue(new File(repo, "ablage/alt.txt").exists());

            tap(root, R.string.tools_clean);
            Taps.confirm(Taps.awaitDialog(text(R.string.tools_clean_title)));

            Taps.awaitSnackbar(fragment, text(R.string.tools_cleaned));
            assertFalse(new File(repo, "neu.txt").exists());
            assertFalse(new File(repo, "ablage").exists());
            assertEquals("bleibt\n", AdvancedRepo.read(repo, "geheim.txt"));
            assertEquals("geändert\n", AdvancedRepo.read(repo, AdvancedRepo.FILE));
        });
    }

    @Test
    public void aLongListIsCutOffAndTheRestIsCounted() throws Exception {
        for (int index = 10; index < 25; index += 1) {
            SyncRepos.write(repo, "neu" + index + ".txt", "n\n");
        }

        open((fragment, root) -> {
            tap(root, R.string.tools_clean);

            final String message = Taps.message(Taps.awaitDialog(text(R.string.tools_clean_title)));
            assertTrue(message, message.contains("neu21.txt"));
            assertFalse(message, message.contains("neu22.txt"));
            assertTrue(message, message.contains(app.getString(R.string.tools_clean_more, 3)));
        });
    }

    @Test
    public void compactingAsksFirstAndPacksTheObjects() {
        open((fragment, root) -> {
            tap(root, R.string.tools_gc);
            Taps.cancel(Taps.dialog());
            assertEquals(0, packs());

            tap(root, R.string.tools_gc);
            Taps.confirm(Taps.dialog());

            Screens.await(() -> fragment.requireActivity().findViewById(com.google.android.material.R.id.snackbar_text) != null);
            Screens.await(() -> root.findViewById(R.id.progress).getVisibility() == View.INVISIBLE);
            assertEquals(1, packs());
        });
    }

    @Test
    public void submodulesAreListedWithTheirStateAndCanBeFetched() throws Exception {
        final File library = AdvancedRepo.create(folder.newFolder("bibliothek"));
        try (Git git = Git.open(repo)) {
            git.submoduleAdd().setURI(library.toURI().toString()).setPath("lib").call().close();
        }
        SyncRepos.commitAll(repo, "Bibliothek einbinden");
        final File clone = folder.newFolder("klon");
        Git.cloneRepository().setURI(repo.toURI().toString()).setDirectory(clone).call().close();
        repo = clone;

        open((fragment, root) -> {
            assertTrue(Taps.text(row(root, "lib"), R.id.subtitle), Taps.text(row(root, "lib"), R.id.subtitle)
                    .endsWith(text(R.string.tools_submodule_missing)));

            tap(root, R.string.tools_submodules_update);

            Taps.awaitSnackbar(fragment, text(R.string.tools_submodules_updated));
            assertEquals("eins\n", AdvancedRepo.read(repo, "lib/" + AdvancedRepo.FILE));
            Screens.await(() -> Taps.text(row(root, "lib"), R.id.subtitle).endsWith(text(R.string.tools_submodule_ready)));
        });
    }

    @Test
    public void aSubmoduleOnAnotherCommitIsMarkedOutdated() throws Exception {
        final File library = AdvancedRepo.create(folder.newFolder("bibliothek"));
        try (Git git = Git.open(repo)) {
            git.submoduleAdd().setURI(library.toURI().toString()).setPath("lib").call().close();
        }
        SyncRepos.commitAll(repo, "Bibliothek einbinden");
        AdvancedRepo.commit(new File(repo, "lib"), AdvancedRepo.FILE, "weiter\n", "Weiter");

        open((fragment, root) -> assertTrue(Taps.text(row(root, "lib"), R.id.subtitle),
                Taps.text(row(root, "lib"), R.id.subtitle).endsWith(text(R.string.tools_submodule_outdated))));
    }

    @Test
    public void aFolderWithoutARepoIsReported() throws Exception {
        repo = folder.newFolder("ohne-git");

        Screens.launch(RepoToolsFragment.class, arguments()).onFragment(fragment -> {
            Taps.awaitSnackbar(fragment,
                    OperationTexts.failure(app, new OperationEntry.Failure(GitFailureKind.NOT_A_REPO, "", List.of())));
            assertTrue(Taps.items(fragment.requireView(), R.id.list).isEmpty());
        });
    }

    /* ------------------------------------------------------------------------------------------ */

    private void open(
            final Taps.Screen test
    ) {
        Screens.launch(RepoToolsFragment.class, arguments()).onFragment(fragment -> {
            final View root = fragment.requireView();
            row(root, text(R.string.tools_identity));
            Screens.await(() -> root.findViewById(R.id.progress).getVisibility() == View.INVISIBLE);
            Taps.run(test, fragment, root);
        });
    }

    private Bundle arguments() {
        final Bundle arguments = new Bundle();
        arguments.putString(RepoToolsFragment.ARG_DIRECTORY, repo.getAbsolutePath());
        return arguments;
    }

    private static View row(
            final View root,
            final String title
    ) {
        Screens.await(() -> Taps.item(root, R.id.list, R.id.title, title) != null);
        return Taps.item(root, R.id.list, R.id.title, title);
    }

    private void tap(
            final View root,
            final int title
    ) {
        Screens.await(() -> root.findViewById(R.id.progress).getVisibility() == View.INVISIBLE);
        row(root, text(title)).findViewById(R.id.row).performClick();
    }

    private String subtitle(
            final View root,
            final int title
    ) {
        return Taps.text(row(root, text(title)), R.id.subtitle);
    }

    private int packs() {
        final File[] found = new File(repo, ".git/objects/pack").listFiles((directory, name) -> name.endsWith(".pack"));
        return found == null ? 0 : found.length;
    }

    private String text(
            final int id
    ) {
        return app.getString(id);
    }
}
