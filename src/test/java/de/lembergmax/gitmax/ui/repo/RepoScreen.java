package de.lembergmax.gitmax.ui.repo;

import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Application;
import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;
import android.widget.TextView;

import androidx.fragment.app.Fragment;
import androidx.fragment.app.testing.FragmentScenario;
import androidx.test.core.app.ApplicationProvider;

import com.google.android.material.appbar.MaterialToolbar;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.domain.GitFailureException;
import de.lembergmax.gitmax.domain.model.CommitIdentity;
import de.lembergmax.gitmax.domain.model.GitFailureKind;
import de.lembergmax.gitmax.git.GitEngine;
import de.lembergmax.gitmax.git.GitProgress;
import de.lembergmax.gitmax.ops.Operation;
import de.lembergmax.gitmax.ops.OperationEntry;
import de.lembergmax.gitmax.ops.OperationKind;
import de.lembergmax.gitmax.ops.OperationOutcome;
import de.lembergmax.gitmax.ops.OperationState;
import de.lembergmax.gitmax.ui.AllFilesAccessShadow;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.SyncRepos;
import de.lembergmax.gitmax.ui.Taps;

import org.eclipse.jgit.api.Git;
import org.junit.rules.TemporaryFolder;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/** Gemeinsames der Tests zum Repo-Detail: Repos auf der Platte, der Bildschirm, seine Zeilen und die Warteschlange. */
final class RepoScreen {

    static final long WAIT_SECONDS = 10L;
    static final CommitIdentity IDENTITY = new CommitIdentity("Max", "max@example.invalid");

    final Application app = ApplicationProvider.getApplicationContext();
    final ServiceLocator services = ServiceLocator.from(app);
    private final TemporaryFolder folder;

    RepoScreen(
            final TemporaryFolder folder
    ) {
        this.folder = folder;
    }

    /** Ohne diese Freigaben warteten die Abläufe auf eine Antwort, die im Test nie kommt. */
    void grantAccess() {
        AllFilesAccessShadow.grant(true);
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
    }

    /** Ein Repo „projekt“ ohne Remote, mit {@code datei.txt} in einem Commit. */
    File localRepo() throws Exception {
        final File repo = folder.newFolder("projekt");
        try (Git git = Git.init().setInitialBranch("main").setDirectory(repo).call()) {
            write(repo, "datei.txt", "original\n");
            SyncRepos.commitAll(repo, "Start");
        }
        services.identities().choose(repo, IDENTITY);
        return repo;
    }

    /** Ein Klon „projekt“ im Arbeitsordner samt Bare-Repo als Server; die Commit-Identität ist gewählt. */
    File clonedRepo() throws Exception {
        final File workspace = folder.newFolder("arbeit");
        services.workspace().addRoot(workspace);
        final File repo = SyncRepos.clone(folder.getRoot(), workspace, "projekt");
        services.identities().choose(repo, IDENTITY);
        return repo;
    }

    File server() {
        return SyncRepos.server(folder.getRoot(), "projekt");
    }

    /** Jemand anderes arbeitet: Ein zweiter Klon ändert {@code path} und pusht zum Server. */
    void pushFromElsewhere(
            final String path,
            final String content
    ) throws Exception {
        final File other = folder.newFolder("anderswo");
        Git.cloneRepository().setURI(server().getAbsolutePath()).setDirectory(other).call().close();
        write(other, path, content);
        SyncRepos.commitAll(other, "Von anderswo");
        try (Git git = Git.open(other)) {
            git.push().setRemote("origin").add("main").call();
        }
    }

    /** Startet das Repo-Detail; {@code screen} läuft auf dem Hauptthread, danach wird der Bildschirm geschlossen. */
    void open(
            final File repo,
            final Taps.Screen screen
    ) {
        try (FragmentScenario<RepoDetailFragment> scenario = Screens.launch(RepoDetailFragment.class, arguments(repo))) {
            scenario.onFragment(fragment -> {
                awaitLoaded(fragment.requireView());
                Taps.run(screen, fragment, fragment.requireView());
            });
        }
    }

    /**
     * Wartet, bis nichts mehr lädt. Beim Öffnen wird zweimal geladen (ViewModel und {@code onResume}); ein Test, der schon nach
     * dem ersten Ergebnis am Repo umbaut, änderte sonst, was das zweite gerade liest.
     */
    private static void awaitLoaded(
            final View root
    ) {
        Screens.await(() -> root.findViewById(R.id.progress).getVisibility() == View.INVISIBLE);
    }

    static Bundle arguments(
            final File repo
    ) {
        final Bundle arguments = new Bundle();
        arguments.putString(RepoDetailFragment.ARG_DIRECTORY, repo.getAbsolutePath());
        return arguments;
    }

    /* Zeilen --------------------------------------------------------------------------------------- */

    static View header(
            final View root
    ) {
        final List<View> items = Taps.items(root, R.id.list);
        return items.isEmpty() ? null : items.get(0);
    }

    /** Die Kopfzeile, sobald der Stand gelesen ist und kein Vorgang mehr läuft (die Hauptaktionen sind dann bedienbar). */
    static View awaitHeader(
            final View root
    ) {
        Screens.await(() -> header(root) != null && header(root).findViewById(R.id.action_commit).isEnabled());
        return header(root);
    }

    static void awaitSummary(
            final View root,
            final String summary
    ) {
        Screens.await(() -> header(root) != null && Taps.text(header(root), R.id.summary).equals(summary));
    }

    static void awaitBanner(
            final View root
    ) {
        Screens.await(() -> header(root) != null && header(root).findViewById(R.id.failure).getVisibility() == View.VISIBLE);
    }

    static String bannerText(
            final View root
    ) {
        return Taps.text(header(root), R.id.failure_text);
    }

    static String bannerAction(
            final View root
    ) {
        final TextView action = header(root).findViewById(R.id.failure_action);
        return action.getVisibility() == View.VISIBLE ? action.getText().toString() : "";
    }

    /** Die Zeile einer Datei (nie die Kopfzeile, die unter derselben Kennung den Repo-Namen zeigt) oder {@code null}. */
    static View row(
            final View root,
            final String name
    ) {
        final List<View> items = Taps.items(root, R.id.list);
        for (int index = 1; index < items.size(); index += 1) {
            final TextView title = items.get(index).findViewById(R.id.name);
            if (title != null && title.getText().toString().equals(name)) {
                return items.get(index);
            }
        }
        return null;
    }

    static View awaitRow(
            final View root,
            final String name
    ) {
        Screens.await(() -> row(root, name) != null);
        return row(root, name);
    }

    /** Die Überschrift eines Abschnitts mit dieser Beschriftung oder {@code null}. */
    static View section(
            final View root,
            final String title
    ) {
        for (final View item : Taps.items(root, R.id.list)) {
            final TextView view = item.findViewById(R.id.title);
            if (view != null && view.getText().toString().equals(title)) {
                return item;
            }
        }
        return null;
    }

    static View awaitSection(
            final View root,
            final String title
    ) {
        Screens.await(() -> section(root, title) != null);
        return section(root, title);
    }

    /* Kopfleiste ----------------------------------------------------------------------------------- */

    static MaterialToolbar toolbar(
            final View root
    ) {
        return root.findViewById(R.id.toolbar);
    }

    static boolean offers(
            final View root,
            final int itemId
    ) {
        final MenuItem item = toolbar(root).getMenu().findItem(itemId);
        return item.isVisible();
    }

    /** Tippt auf einen Eintrag des Menüs; er muss sichtbar sein, sonst käme der Nutzer nicht an ihn. */
    static void menu(
            final View root,
            final int itemId
    ) {
        Screens.await(() -> offers(root, itemId));
        assertTrue(toolbar(root).getMenu().performIdentifierAction(itemId, 0));
        ShadowLooper.idleMainLooper();
    }

    /* Warteschlange -------------------------------------------------------------------------------- */

    List<OperationEntry> entries() {
        ShadowLooper.idleMainLooper();
        return services.operations().entries().getValue();
    }

    OperationEntry awaitEntry(
            final OperationKind kind,
            final OperationState state
    ) {
        Screens.await(() -> entries().stream().anyMatch(entry -> entry.kind() == kind && entry.state() == state));
        return entries().stream().filter(entry -> entry.kind() == kind && entry.state() == state).findFirst().orElseThrow();
    }

    /** Beendet alles, was noch läuft, bevor der Ordner des Tests verschwindet. */
    void stopOperations() {
        services.operations().cancelAll();
        Screens.await(() -> entries().stream().allMatch(entry -> entry.state().isFinished()));
    }

    /**
     * Führt einen Vorgang aus, der zu Ende ist, ehe der Hauptthread von ihm erfährt, wie ein sehr schneller Vorgang oder ein
     * beschäftigter Hauptthread: Die Oberfläche sieht ihn nie laufen.
     */
    void runUnseen(
            final File repo,
            final Callable<?> change
    ) throws InterruptedException {
        final AtomicBoolean done = new AtomicBoolean();
        services.operations().enqueue(operation(repo, OperationKind.FETCH, (engine, progress) -> {
            try {
                change.call();
                return OperationOutcome.FETCHED;
            } catch (final GitFailureException failure) {
                throw failure;
            } catch (final Exception failure) {
                throw new GitFailureException(GitFailureKind.UNKNOWN, "Change failed", failure);
            } finally {
                done.set(true);
            }
        }));
        final long deadline = System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(WAIT_SECONDS);
        while (!done.get() || services.operations().hasActive(repo)) {
            assertTrue("Der Vorgang lief nicht zu Ende", System.currentTimeMillis() < deadline);
            Thread.sleep(5L);
        }
    }

    /** Ein Vorgang dieser Art, der jedes Mal mit diesem Fehler scheitert; {@code runs} zählt die Versuche. */
    static Operation failing(
            final File repo,
            final OperationKind kind,
            final GitFailureKind failure,
            final List<String> paths,
            final AtomicInteger runs
    ) {
        return operation(repo, kind, (engine, progress) -> {
            runs.incrementAndGet();
            throw new GitFailureException(failure, "Scripted failure", paths, null);
        });
    }

    /** Ein Vorgang, der seinen Fortschritt meldet und läuft, bis {@code release} fällt. */
    static Operation blocking(
            final File repo,
            final OperationKind kind,
            final float fraction,
            final CountDownLatch release
    ) {
        return operation(repo, kind, (engine, progress) -> {
            progress.onProgress(GitProgress.Phase.RECEIVING, fraction);
            try {
                if (!release.await(WAIT_SECONDS, TimeUnit.SECONDS)) {
                    throw new GitFailureException(GitFailureKind.UNKNOWN, "Never released", null);
                }
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new GitFailureException(GitFailureKind.CANCELLED, "Cancelled", interrupted);
            }
            return OperationOutcome.FETCHED;
        });
    }

    /** Was ein Test-Vorgang tut. */
    private interface Body {

        OperationOutcome run(
                GitEngine engine,
                GitProgress progress
        ) throws GitFailureException;
    }

    private static Operation operation(
            final File repo,
            final OperationKind kind,
            final Body body
    ) {
        return new Operation() {
            @Override
            public OperationKind kind() {
                return kind;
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
                return body.run(engine, progress);
            }
        };
    }

    /* Dateien und Git ------------------------------------------------------------------------------ */

    static void write(
            final File repo,
            final String path,
            final String content
    ) throws Exception {
        final File file = new File(repo, path);
        Files.createDirectories(file.getParentFile().toPath());
        Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    /** Leer, solange es die Datei nicht gibt. */
    static String read(
            final File repo,
            final String path
    ) {
        try {
            return new String(Files.readAllBytes(new File(repo, path).toPath()), StandardCharsets.UTF_8);
        } catch (final IOException missing) {
            return "";
        }
    }
}
