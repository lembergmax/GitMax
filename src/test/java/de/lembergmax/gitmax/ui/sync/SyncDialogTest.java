package de.lembergmax.gitmax.ui.sync;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.testing.FragmentScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.domain.model.CommitIdentity;
import de.lembergmax.gitmax.ops.OperationEntry;
import de.lembergmax.gitmax.ops.OperationKind;
import de.lembergmax.gitmax.ops.OperationState;
import de.lembergmax.gitmax.ui.AllFilesAccessShadow;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.SyncRepos;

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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** Prüft den Sync-Dialog: Nachricht, Identität, Start ohne Rückfrage, Erklärungen und mehrere Repos nacheinander. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = AllFilesAccessShadow.class)
public final class SyncDialogTest {

    private static final CommitIdentity IDENTITY = new CommitIdentity("Max", "max@example.invalid");

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final Application app = ApplicationProvider.getApplicationContext();
    private final AtomicInteger reported = new AtomicInteger(-1);
    private File workspace;
    private File repo;

    @Before
    public void setUp() throws Exception {
        // Robolectric setzt den Schalter des Ersatzes nicht zurück; ein früherer Test kann ihn ausgeschaltet haben.
        AllFilesAccessShadow.grant(true);
        // Ohne diese Freigabe wartet der Dialog vor dem ersten Vorgang auf die Antwort zu den Benachrichtigungen.
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS);
        workspace = folder.newFolder("arbeit");
        repo = SyncRepos.clone(folder.getRoot(), workspace, "projekt");
    }

    @Test
    public void theMessageIsPrefilledAndTheSyncCommitsAndPushes() throws Exception {
        ServiceLocator.from(app).identities().choose(repo, IDENTITY);
        SyncRepos.write(repo, "datei.txt", "neu\n");
        SyncRepos.write(repo, "weitere.txt", "neu\n");

        show(false, repo).onFragment(fragment -> {
            final AlertDialog dialog = awaitConfirmable();
            assertEquals("Update 2 files", message(dialog));
            assertEquals(app.getResources().getQuantityString(R.plurals.sync_info_commit, 2, 2), info(dialog));
            assertEquals(app.getString(R.string.sync_title, "projekt"), title(dialog));

            ((EditText) dialog.findViewById(R.id.message)).setText("Eigene Nachricht");
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();

            Screens.await(() -> reported.get() == 1);
            Screens.await(() -> SyncRepos.head(SyncRepos.server(folder.getRoot(), "projekt")).equals(SyncRepos.head(repo))
                    && finished() == 1);
            assertEquals("Eigene Nachricht", lastMessage());
        });
    }

    @Test
    public void aMissingIdentityIsAskedForBeforeTheSync() throws Exception {
        SyncRepos.write(repo, "datei.txt", "neu\n");

        show(false, repo).onFragment(fragment -> {
            final AlertDialog dialog = awaitConfirmable();
            assertEquals(app.getString(R.string.commit_identity_missing),
                    ((TextView) dialog.findViewById(R.id.identity)).getText().toString());

            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            Screens.await(() -> ShadowDialog.getLatestDialog() != dialog);
            final AlertDialog question = (AlertDialog) ShadowDialog.getLatestDialog();
            assertNotSame(dialog, question);
            ((EditText) question.findViewById(R.id.name_input)).setText("Max");
            ((EditText) question.findViewById(R.id.email_input)).setText("max@example.invalid");
            question.getButton(AlertDialog.BUTTON_POSITIVE).performClick();

            Screens.await(() -> finished() == 1);
            assertEquals(IDENTITY, ServiceLocator.from(app).identities().resolve(repo).orElseThrow());
            assertEquals("Update 1 file", lastMessage());
        });
    }

    @Test
    public void anEmptyMessageIsNotCommitted() throws Exception {
        ServiceLocator.from(app).identities().choose(repo, IDENTITY);
        SyncRepos.write(repo, "datei.txt", "neu\n");

        show(false, repo).onFragment(fragment -> {
            final AlertDialog dialog = awaitConfirmable();
            ((EditText) dialog.findViewById(R.id.message)).setText("  ");

            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();

            assertTrue(dialog.isShowing());
            assertEquals(app.getString(R.string.commit_message_error),
                    String.valueOf(((com.google.android.material.textfield.TextInputLayout)
                            dialog.findViewById(R.id.message_layout)).getError()));
            assertTrue(entries().isEmpty());
        });
    }

    @Test
    public void aCleanRepoStartsWithoutAQuestion() {
        show(false, repo).onFragment(fragment -> {
            Screens.await(() -> reported.get() == 1);
            Screens.await(() -> finished() == 1);
            assertEquals(OperationKind.SYNC, entries().get(0).kind());
            assertEquals(OperationState.SUCCEEDED, entries().get(0).state());
        });
    }

    @Test
    public void aCallFromOutsideAsksEvenForACleanRepo() {
        show(true, repo).onFragment(fragment -> {
            final AlertDialog dialog = awaitConfirmable();
            assertEquals(app.getString(R.string.sync_info_clean), info(dialog));
            assertEquals(View.GONE, dialog.findViewById(R.id.message_layout).getVisibility());
            assertTrue(entries().isEmpty());

            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();

            Screens.await(() -> finished() == 1);
        });
    }

    @Test
    public void aDetachedHeadIsExplained() throws Exception {
        try (Git git = Git.open(repo)) {
            git.checkout().setName(git.getRepository().resolve("HEAD").getName()).call();
        }

        show(false, repo).onFragment(fragment -> {
            final AlertDialog dialog = awaitDialog();
            Screens.await(() -> info(dialog).equals(app.getString(R.string.op_failure_detached_head)));

            assertEquals(View.GONE, dialog.getButton(AlertDialog.BUTTON_POSITIVE).getVisibility());
            assertEquals(app.getString(R.string.activity_close),
                    dialog.getButton(AlertDialog.BUTTON_NEGATIVE).getText().toString());
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
            Screens.await(() -> reported.get() == 0);
            assertTrue(entries().isEmpty());
        });
    }

    @Test
    public void severalReposComeOneAfterAnotherAndCanBeSkipped() throws Exception {
        final File second = SyncRepos.clone(folder.getRoot(), workspace, "zweites");
        ServiceLocator.from(app).identities().choose(second, IDENTITY);
        SyncRepos.write(repo, "datei.txt", "neu\n");
        SyncRepos.write(second, "datei.txt", "neu\n");
        final String untouched = SyncRepos.head(repo);

        show(false, repo, second).onFragment(fragment -> {
            final AlertDialog dialog = awaitConfirmable();
            assertEquals(app.getString(R.string.sync_title, "projekt") + " · 1/2", title(dialog));

            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
            Screens.await(() -> title(dialog).equals(app.getString(R.string.sync_title, "zweites") + " · 2/2")
                    && dialog.getButton(AlertDialog.BUTTON_POSITIVE).getVisibility() == View.VISIBLE);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();

            Screens.await(() -> reported.get() == 1);
            Screens.await(() -> finished() == 1);
            assertEquals(untouched, SyncRepos.head(repo));
            assertEquals(second.getAbsolutePath(), entries().get(0).directory());
        });
    }

    @Test
    @Config(sdk = 35, shadows = AllFilesAccessShadow.class, qualifiers = "de")
    public void theGermanDialogKeepsTheCommitMessageEnglish() throws Exception {
        SyncRepos.write(repo, "datei.txt", "neu\n");

        show(false, repo).onFragment(fragment -> {
            final AlertDialog dialog = awaitConfirmable();

            assertEquals("Update 1 file", message(dialog));
            assertEquals("1 Datei wird committet. Danach aktualisiert GitMax das Repo und pusht.", info(dialog));
            assertEquals("projekt synchronisieren", title(dialog));
        });
    }

    private FragmentScenario<Fragment> show(
            final boolean alwaysConfirm,
            final File... repos
    ) {
        final FragmentScenario<Fragment> host = Screens.launch(Fragment.class);
        host.onFragment(fragment -> {
            fragment.getChildFragmentManager().setFragmentResultListener(SyncDialogFragment.RESULT_KEY, fragment,
                    (key, result) -> reported.set(result.getInt(SyncDialogFragment.RESULT_STARTED)));
            SyncDialogFragment.show(fragment.getChildFragmentManager(), List.of(repos), alwaysConfirm);
        });
        return host;
    }

    private static AlertDialog awaitDialog() {
        Screens.await(() -> ShadowDialog.getLatestDialog() != null);
        return (AlertDialog) ShadowDialog.getLatestDialog();
    }

    private static AlertDialog awaitConfirmable() {
        final AlertDialog dialog = awaitDialog();
        Screens.await(() -> dialog.getButton(AlertDialog.BUTTON_POSITIVE) != null
                && dialog.getButton(AlertDialog.BUTTON_POSITIVE).getVisibility() == View.VISIBLE);
        assertNotNull(dialog);
        return dialog;
    }

    private static String message(
            final AlertDialog dialog
    ) {
        return ((EditText) dialog.findViewById(R.id.message)).getText().toString();
    }

    private static String info(
            final AlertDialog dialog
    ) {
        return ((TextView) dialog.findViewById(R.id.info)).getText().toString();
    }

    private static String title(
            final AlertDialog dialog
    ) {
        return ((TextView) dialog.findViewById(androidx.appcompat.R.id.alertTitle)).getText().toString();
    }

    private String lastMessage() {
        try {
            return SyncRepos.lastMessage(repo);
        } catch (final Exception failure) {
            throw new IllegalStateException(failure);
        }
    }

    private List<OperationEntry> entries() {
        final List<OperationEntry> entries = ServiceLocator.from(app).operations().entries().getValue();
        return entries == null ? new ArrayList<>() : entries;
    }

    private int finished() {
        return (int) entries().stream().filter(entry -> entry.state().isFinished()).count();
    }
}
