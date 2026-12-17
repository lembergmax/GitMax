package de.lembergmax.gitmax.ui.sync;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.databinding.FragmentLocalBinding;
import de.lembergmax.gitmax.databinding.FragmentRepoDetailBinding;
import de.lembergmax.gitmax.domain.model.CommitIdentity;
import de.lembergmax.gitmax.domain.model.UpdateRequest;
import de.lembergmax.gitmax.ops.OperationEntry;
import de.lembergmax.gitmax.ops.OperationKind;
import de.lembergmax.gitmax.ops.Operations;
import de.lembergmax.gitmax.ui.AllFilesAccessShadow;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.SyncRepos;
import de.lembergmax.gitmax.ui.local.LocalFragment;
import de.lembergmax.gitmax.ui.repo.RepoDetailFragment;

import org.eclipse.jgit.api.Git;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.util.List;

/** Prüft die Einstiege: den Knopf im Repo-Kopf, die Mehrfachauswahl in „Lokal“ und das Banner nach einem Fehlschlag. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = AllFilesAccessShadow.class)
public final class SyncEntryPointsTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final Application app = ApplicationProvider.getApplicationContext();
    private File repo;

    @Before
    public void setUp() throws Exception {
        // Robolectric setzt den Schalter des Ersatzes nicht zurück; ein früherer Test kann ihn ausgeschaltet haben.
        AllFilesAccessShadow.grant(true);
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS);
        final File workspace = folder.newFolder("arbeit");
        ServiceLocator.from(app).workspace().addRoot(workspace);
        repo = SyncRepos.clone(folder.getRoot(), workspace, "projekt");
        ServiceLocator.from(app).identities().choose(repo, new CommitIdentity("Max", "max@example.invalid"));
        SyncRepos.write(repo, "datei.txt", "neu\n");
    }

    @Test
    public void theButtonInTheRepoHeaderOpensTheDialog() {
        Screens.launch(RepoDetailFragment.class, arguments()).onFragment(fragment -> {
            final FragmentRepoDetailBinding binding = FragmentRepoDetailBinding.bind(fragment.requireView());
            final View sync = awaitEnabled(binding);
            assertEquals(app.getString(R.string.sync_action), ((TextView) sync).getText().toString());

            sync.performClick();

            final AlertDialog dialog = awaitConfirmable();
            assertEquals("Update 1 file", ((TextView) dialog.findViewById(R.id.message)).getText().toString());
        });
    }

    @Test
    public void severalSelectedReposCanBeSyncedFromTheLocalList() {
        Screens.launch(LocalFragment.class).onFragment(fragment -> {
            final FragmentLocalBinding binding = FragmentLocalBinding.bind(fragment.requireView());
            Screens.await(() -> firstRow(binding) != null);
            assertFalse(binding.toolbar.getMenu().findItem(R.id.action_sync_selected).isVisible());

            firstRow(binding).performLongClick();
            Screens.await(() -> binding.toolbar.getMenu().findItem(R.id.action_sync_selected).isVisible());
            binding.toolbar.getMenu().performIdentifierAction(R.id.action_sync_selected, 0);

            final AlertDialog dialog = awaitConfirmable();
            assertFalse(binding.toolbar.getMenu().findItem(R.id.action_sync_selected).isVisible());
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            Screens.await(() -> entries().size() == 1);
            assertEquals(OperationKind.SYNC, entries().get(0).kind());
        });
    }

    @Test
    public void aFastForwardOnlyDivergenceOffersNoRetryThatCannotSucceed() throws Exception {
        pushFromElsewhere("fern.txt");
        SyncRepos.commitAll(repo, "Lokal");
        ServiceLocator.from(app).repoSettings().setUpdateStrategy(repo, UpdateRequest.Strategy.FAST_FORWARD_ONLY);

        Screens.launch(RepoDetailFragment.class, arguments()).onFragment(fragment -> {
            final FragmentRepoDetailBinding binding = FragmentRepoDetailBinding.bind(fragment.requireView());
            awaitEnabled(binding).performClick();

            awaitBanner(binding);
            assertEquals(app.getString(R.string.op_failure_diverged_ff_only),
                    ((TextView) header(binding).findViewById(R.id.failure_text)).getText().toString());
            assertEquals(View.GONE, header(binding).findViewById(R.id.failure_action).getVisibility());
        });
    }

    @Test
    public void changesInTheWayOfASyncWithoutACommitOfferToSyncAgain() throws Exception {
        // „datei.txt“ ist lokal geändert, aber nicht committet; dieselbe Datei kommt geändert vom Server.
        pushFromElsewhere("datei.txt");

        Screens.launch(RepoDetailFragment.class, arguments()).onFragment(fragment -> {
            final FragmentRepoDetailBinding binding = FragmentRepoDetailBinding.bind(fragment.requireView());
            awaitEnabled(binding);
            ServiceLocator.from(app).operations().enqueue(Operations.sync(repo, UpdateRequest.Strategy.MERGE, null));

            awaitBanner(binding);
            final TextView action = header(binding).findViewById(R.id.failure_action);
            assertEquals(app.getString(R.string.repo_banner_sync_again), action.getText().toString());
            action.performClick();

            final AlertDialog dialog = awaitConfirmable();
            assertEquals("Update 1 file", ((TextView) dialog.findViewById(R.id.message)).getText().toString());
        });
    }

    private void pushFromElsewhere(
            final String file
    ) throws Exception {
        final File other = new File(folder.getRoot(), "other");
        Git.cloneRepository().setURI(SyncRepos.server(folder.getRoot(), "projekt").getAbsolutePath())
                .setDirectory(other).call().close();
        SyncRepos.write(other, file, "fern\n");
        SyncRepos.commitAll(other, "Fern");
        try (Git git = Git.open(other)) {
            git.push().setRemote("origin").add("main").call();
        }
    }

    private static void awaitBanner(
            final FragmentRepoDetailBinding binding
    ) {
        Screens.await(() -> header(binding) != null
                && header(binding).findViewById(R.id.failure).getVisibility() == View.VISIBLE);
    }

    private Bundle arguments() {
        final Bundle arguments = new Bundle();
        arguments.putString(RepoDetailFragment.ARG_DIRECTORY, repo.getAbsolutePath());
        return arguments;
    }

    private static View header(
            final FragmentRepoDetailBinding binding
    ) {
        ShadowLooper.idleMainLooper();
        final RecyclerView list = binding.list;
        list.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(4000, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, 1080, 4000);
        return list.getChildCount() == 0 ? null : list.getChildAt(0);
    }

    private static View awaitEnabled(
            final FragmentRepoDetailBinding binding
    ) {
        Screens.await(() -> header(binding) != null && header(binding).findViewById(R.id.action_sync) != null
                && header(binding).findViewById(R.id.action_sync).isEnabled());
        return header(binding).findViewById(R.id.action_sync);
    }

    private static View firstRow(
            final FragmentLocalBinding binding
    ) {
        ShadowLooper.idleMainLooper();
        final RecyclerView list = binding.list;
        list.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(4000, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, 1080, 4000);
        return list.getChildCount() == 0 ? null : list.getChildAt(0);
    }

    private static AlertDialog awaitConfirmable() {
        Screens.await(() -> ShadowDialog.getLatestDialog() != null);
        final AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
        Screens.await(() -> dialog.getButton(AlertDialog.BUTTON_POSITIVE) != null
                && dialog.getButton(AlertDialog.BUTTON_POSITIVE).getVisibility() == View.VISIBLE);
        return dialog;
    }

    private List<OperationEntry> entries() {
        return ServiceLocator.from(app).operations().entries().getValue();
    }
}
