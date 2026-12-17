package de.lembergmax.gitmax.ui.repo;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.os.Bundle;
import android.view.View;
import android.widget.ListView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.databinding.FragmentRepoDetailBinding;
import de.lembergmax.gitmax.domain.GitFailureException;
import de.lembergmax.gitmax.domain.model.GitFailureKind;
import de.lembergmax.gitmax.git.GitEngine;
import de.lembergmax.gitmax.git.GitProgress;
import de.lembergmax.gitmax.ops.Operation;
import de.lembergmax.gitmax.ops.OperationKind;
import de.lembergmax.gitmax.ops.OperationOutcome;
import de.lembergmax.gitmax.ui.AllFilesAccessShadow;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.Snackbars;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.transport.URIish;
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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Prüft den Branch-Wechsel im Kopf eines Repos. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = AllFilesAccessShadow.class)
public final class RepoDetailBranchTest {

    private static final long WAIT_SECONDS = 10L;

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final Application app = ApplicationProvider.getApplicationContext();
    private File repo;

    @Before
    public void setUp() throws Exception {
        repo = folder.newFolder("projekt");
        try (Git git = Git.init().setInitialBranch("main").setDirectory(repo).call()) {
            commit(git, "datei.txt", "original\n");
        }
    }

    @Test
    public void tappingTheBranchOffersTheOthersAndSwitches() throws Exception {
        try (Git git = Git.open(repo)) {
            git.branchCreate().setName("feature").call();
        }

        Screens.launch(RepoDetailFragment.class, arguments()).onFragment(fragment -> {
            final FragmentRepoDetailBinding binding = FragmentRepoDetailBinding.bind(fragment.requireView());
            final AlertDialog dialog = openPicker(binding);
            final ListView choices = dialog.getListView();
            assertEquals(List.of("main", "feature"), labels(choices));
            assertEquals(0, choices.getCheckedItemPosition());

            choices.performItemClick(null, 1, 1L);

            Snackbars.await(fragment, fragment.getString(R.string.repo_switched, "feature"));
            Screens.await(() -> currentBranch().equals("feature"));
            Screens.await(() -> branchText(binding).equals("feature"));
        });
    }

    @Test
    public void choosingTheCurrentBranchChangesNothing() throws Exception {
        try (Git git = Git.open(repo)) {
            git.branchCreate().setName("feature").call();
        }

        Screens.launch(RepoDetailFragment.class, arguments()).onFragment(fragment -> {
            final FragmentRepoDetailBinding binding = FragmentRepoDetailBinding.bind(fragment.requireView());
            final AlertDialog dialog = openPicker(binding);

            dialog.getListView().performItemClick(null, 0, 0L);
            ShadowLooper.idleMainLooper();

            assertFalse(dialog.isShowing());
            assertTrue("Kein Wechsel, also bleibt der Branch bedienbar", branchView(binding).isClickable());
            assertEquals("", snackbarText(fragment.requireActivity()));
            assertEquals("main", currentBranch());
        });
    }

    @Test
    public void aSecondTapWhileTheBranchesAreReadOpensNoSecondChoice() throws Exception {
        try (Git git = Git.open(repo)) {
            git.branchCreate().setName("feature").call();
        }

        Screens.launch(RepoDetailFragment.class, arguments()).onFragment(fragment -> {
            final FragmentRepoDetailBinding binding = FragmentRepoDetailBinding.bind(fragment.requireView());
            Screens.await(() -> branchView(binding) != null && branchView(binding).isClickable());

            branchView(binding).performClick();
            branchView(binding).performClick();
            Screens.await(() -> ShadowDialog.getLatestDialog() != null);
            ShadowLooper.idleMainLooper();

            assertEquals(1, ShadowDialog.getShownDialogs().size());
        });
    }

    @Test
    public void aRemoteBranchIsOfferedOnceAndCheckedOutAsATrackingBranch() throws Exception {
        final File remote = folder.newFolder("remote.git");
        Git.init().setBare(true).setInitialBranch("main").setDirectory(remote).call().close();
        try (Git git = Git.open(repo)) {
            git.remoteAdd().setName("origin").setUri(new URIish(remote.getAbsolutePath())).call();
            git.push().setRemote("origin").add("main").call();
            git.branchCreate().setName("team").call();
            git.push().setRemote("origin").add("team").call();
            git.branchDelete().setBranchNames("team").setForce(true).call();
            git.fetch().setRemote("origin").call();
        }

        Screens.launch(RepoDetailFragment.class, arguments()).onFragment(fragment -> {
            final FragmentRepoDetailBinding binding = FragmentRepoDetailBinding.bind(fragment.requireView());
            final AlertDialog dialog = openPicker(binding);
            final ListView choices = dialog.getListView();
            // origin/main hat schon einen lokalen Branch und fehlt deshalb.
            assertEquals(List.of("main", "origin/team"), labels(choices));

            choices.performItemClick(null, 1, 1L);

            Screens.await(() -> currentBranch().equals("team"));
            Screens.await(() -> branchText(binding).equals("team"));
        });
    }

    @Test
    public void localChangesInTheWayStopTheSwitchWithAMessage() throws Exception {
        try (Git git = Git.open(repo)) {
            git.checkout().setCreateBranch(true).setName("feature").call();
            commit(git, "datei.txt", "anders\n");
            git.checkout().setName("main").call();
        }
        write("datei.txt", "ungesichert\n");

        Screens.launch(RepoDetailFragment.class, arguments()).onFragment(fragment -> {
            final FragmentRepoDetailBinding binding = FragmentRepoDetailBinding.bind(fragment.requireView());
            final AlertDialog dialog = openPicker(binding);

            dialog.getListView().performItemClick(null, 1, 1L);

            Snackbars.awaitStartingWith(fragment, fragment.getString(R.string.op_failure_dirty_tree));
            assertEquals("main", currentBranch());
            assertEquals("ungesichert\n", read("datei.txt"));
        });
    }

    @Test
    public void theBranchCannotBeSwitchedWhileAnOperationRuns() throws Exception {
        final CountDownLatch running = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        ServiceLocator.from(app).operations().enqueue(blockingFetch(running, release));
        assertTrue(running.await(WAIT_SECONDS, TimeUnit.SECONDS));
        try {
            Screens.launch(RepoDetailFragment.class, arguments()).onFragment(fragment -> {
                final FragmentRepoDetailBinding binding = FragmentRepoDetailBinding.bind(fragment.requireView());
                Screens.await(() -> branchText(binding).equals("main"));

                assertFalse(branchView(binding).isClickable());
            });
        } finally {
            release.countDown();
        }
    }

    @Test
    public void theBranchCannotBeSwitchedWhileAMergeIsOpen() throws Exception {
        try (Git git = Git.open(repo)) {
            git.checkout().setCreateBranch(true).setName("feature").call();
            commit(git, "datei.txt", "anders\n");
            git.checkout().setName("main").call();
            commit(git, "datei.txt", "hier\n");
            git.merge().include(git.getRepository().exactRef("refs/heads/feature")).call();
        }

        Screens.launch(RepoDetailFragment.class, arguments()).onFragment(fragment -> {
            final FragmentRepoDetailBinding binding = FragmentRepoDetailBinding.bind(fragment.requireView());
            Screens.await(() -> findRow(binding, "datei.txt") != null);

            assertFalse(branchView(binding).isClickable());
        });
    }

    @Test
    public void aDetachedHeadCanBeSwitchedBackToABranch() throws Exception {
        try (Git git = Git.open(repo)) {
            git.checkout().setName(git.getRepository().resolve("HEAD").getName()).call();
        }

        Screens.launch(RepoDetailFragment.class, arguments()).onFragment(fragment -> {
            final FragmentRepoDetailBinding binding = FragmentRepoDetailBinding.bind(fragment.requireView());
            final AlertDialog dialog = openPicker(binding);
            final ListView choices = dialog.getListView();
            assertEquals(List.of("main"), labels(choices));
            assertEquals(ListView.INVALID_POSITION, choices.getCheckedItemPosition());

            choices.performItemClick(null, 0, 0L);

            Screens.await(() -> currentBranch().equals("main") && branchText(binding).equals("main"));
        });
    }

    @Test
    public void aRepoWithoutACommitSaysThatThereIsNoBranch() throws Exception {
        final File empty = folder.newFolder("leer");
        Git.init().setInitialBranch("main").setDirectory(empty).call().close();
        repo = empty;

        Screens.launch(RepoDetailFragment.class, arguments()).onFragment(fragment -> {
            final FragmentRepoDetailBinding binding = FragmentRepoDetailBinding.bind(fragment.requireView());
            Screens.await(() -> branchView(binding) != null && branchView(binding).isClickable());

            branchView(binding).performClick();

            Screens.await(() -> snackbarText(fragment.requireActivity()).equals(fragment.getString(R.string.branches_empty_body)));
        });
    }

    private AlertDialog openPicker(
            final FragmentRepoDetailBinding binding
    ) {
        Screens.await(() -> branchView(binding) != null && branchView(binding).isClickable());
        branchView(binding).performClick();
        Screens.await(() -> ShadowDialog.getLatestDialog() != null);
        return (AlertDialog) ShadowDialog.getLatestDialog();
    }

    private static List<String> labels(
            final ListView list
    ) {
        final List<String> labels = new ArrayList<>();
        for (int index = 0; index < list.getAdapter().getCount(); index += 1) {
            labels.add(list.getAdapter().getItem(index).toString());
        }
        return labels;
    }

    private static TextView branchView(
            final FragmentRepoDetailBinding binding
    ) {
        layOut(binding);
        final RecyclerView.ViewHolder header = binding.list.findViewHolderForAdapterPosition(0);
        return header == null ? null : header.itemView.findViewById(R.id.branch);
    }

    private static String branchText(
            final FragmentRepoDetailBinding binding
    ) {
        final TextView branch = branchView(binding);
        return branch == null ? "" : branch.getText().toString();
    }

    private static View findRow(
            final FragmentRepoDetailBinding binding,
            final String name
    ) {
        layOut(binding);
        for (int index = 0; index < binding.list.getChildCount(); index += 1) {
            final View row = binding.list.getChildAt(index);
            final TextView title = row.findViewById(R.id.name);
            if (index > 0 && title != null && title.getText().toString().equals(name)) {
                return row;
            }
        }
        return null;
    }

    private static void layOut(
            final FragmentRepoDetailBinding binding
    ) {
        ShadowLooper.idleMainLooper();
        final RecyclerView list = binding.list;
        list.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(4000, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, 1080, 4000);
    }

    private static String snackbarText(
            final android.app.Activity activity
    ) {
        final TextView text = activity.findViewById(com.google.android.material.R.id.snackbar_text);
        return text == null ? "" : text.getText().toString();
    }

    private Operation blockingFetch(
            final CountDownLatch running,
            final CountDownLatch release
    ) {
        return new Operation() {
            @Override
            public OperationKind kind() {
                return OperationKind.FETCH;
            }

            @Override
            public String title() {
                return repo.getName();
            }

            @Override
            public File directory() {
                return repo;
            }

            @Override
            public OperationOutcome execute(
                    final GitEngine engine,
                    final GitProgress progress
            ) throws GitFailureException {
                running.countDown();
                try {
                    if (!release.await(WAIT_SECONDS, TimeUnit.SECONDS)) {
                        throw new GitFailureException(GitFailureKind.UNKNOWN, "Never released", null);
                    }
                } catch (final InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new GitFailureException(GitFailureKind.CANCELLED, "Cancelled", interrupted);
                }
                return OperationOutcome.FETCHED;
            }
        };
    }

    private Bundle arguments() {
        final Bundle arguments = new Bundle();
        arguments.putString(RepoDetailFragment.ARG_DIRECTORY, repo.getAbsolutePath());
        return arguments;
    }

    /** Leer, solange nicht lesbar: Während eines Wechsels im Hintergrund fehlt {@code HEAD} unter Windows kurz. */
    private String currentBranch() {
        try (Git git = Git.open(repo)) {
            return git.getRepository().getBranch();
        } catch (final java.io.IOException switching) {
            return "";
        }
    }

    private void commit(
            final Git git,
            final String path,
            final String content
    ) throws Exception {
        write(path, content);
        git.add().addFilepattern(path).call();
        git.commit().setMessage("Commit").setAuthor("T", "t@example.invalid").setCommitter("T", "t@example.invalid").call();
    }

    private void write(
            final String path,
            final String content
    ) throws Exception {
        Files.write(new File(repo, path).toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    private String read(
            final String path
    ) {
        try {
            return new String(Files.readAllBytes(new File(repo, path).toPath()), StandardCharsets.UTF_8);
        } catch (final java.io.IOException unreadable) {
            throw new IllegalStateException(unreadable);
        }
    }
}
