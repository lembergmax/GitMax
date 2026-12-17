package de.lembergmax.gitmax.ui.local;

import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Application;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.fragment.app.Fragment;
import androidx.fragment.app.testing.FragmentScenario;
import androidx.test.core.app.ApplicationProvider;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.bottomnavigation.BottomNavigationView;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.domain.GitFailureException;
import de.lembergmax.gitmax.domain.model.GitFailureKind;
import de.lembergmax.gitmax.git.GitEngine;
import de.lembergmax.gitmax.git.GitProgress;
import de.lembergmax.gitmax.ops.Operation;
import de.lembergmax.gitmax.ops.OperationEntry;
import de.lembergmax.gitmax.ops.OperationKind;
import de.lembergmax.gitmax.ops.OperationOutcome;
import de.lembergmax.gitmax.ui.AllFilesAccessShadow;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.SyncRepos;
import de.lembergmax.gitmax.ui.Taps;

import org.eclipse.jgit.api.Git;
import org.junit.rules.TemporaryFolder;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Gemeinsames der Tests zu „Lokal“: ein Arbeitsordner mit Repos, der Bildschirm, seine Zeilen und die Warteschlange. */
final class LocalScreen {

    private static final long WAIT_SECONDS = 10L;

    final Application app = ApplicationProvider.getApplicationContext();
    final ServiceLocator services = ServiceLocator.from(app);
    private final TemporaryFolder folder;
    private File workspace;

    LocalScreen(
            final TemporaryFolder folder
    ) {
        this.folder = folder;
    }

    /** Ohne diese Freigaben warteten die Abläufe auf eine Antwort, die im Test nie kommt. */
    void grantAccess() {
        AllFilesAccessShadow.grant(true);
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
    }

    /** Der Arbeitsordner; er wird beim ersten Aufruf angelegt und bei der App eingetragen. */
    File workspace() throws IOException {
        if (workspace == null) {
            workspace = folder.newFolder("arbeit");
            services.workspace().addRoot(workspace);
        }
        return workspace;
    }

    /** Ein Repo {@code name} im Arbeitsordner mit einem Commit und ohne Remote. */
    File repo(
            final String name
    ) throws Exception {
        final File repo = new File(workspace(), name);
        try (Git git = Git.init().setInitialBranch("main").setDirectory(repo).call()) {
            SyncRepos.write(repo, "datei.txt", "x\n");
            SyncRepos.commitAll(repo, "Start");
        }
        return repo;
    }

    /** Ein Klon {@code name} im Arbeitsordner samt Bare-Repo als Server. */
    File clone(
            final String name
    ) throws Exception {
        return SyncRepos.clone(folder.getRoot(), workspace(), name);
    }

    File server(
            final String name
    ) {
        return SyncRepos.server(folder.getRoot(), name);
    }

    /** Jemand anderes arbeitet an {@code name}: Ein zweiter Klon ändert {@code path} und pusht zum Server. */
    void pushFromElsewhere(
            final String name,
            final String path,
            final String content
    ) throws Exception {
        final File other = folder.newFolder(name + "-anderswo");
        Git.cloneRepository().setURI(server(name).getAbsolutePath()).setDirectory(other).call().close();
        SyncRepos.write(other, path, content);
        SyncRepos.commitAll(other, "Von anderswo");
        try (Git git = Git.open(other)) {
            git.push().setRemote("origin").add("main").call();
        }
    }

    /** Startet „Lokal“; {@code screen} läuft auf dem Hauptthread, danach wird der Bildschirm geschlossen. */
    void open(
            final Taps.Screen screen
    ) {
        try (FragmentScenario<LocalFragment> scenario = Screens.launch(LocalFragment.class)) {
            scenario.onFragment(fragment -> {
                awaitLoaded(fragment.requireView());
                Taps.run(screen, fragment, fragment.requireView());
            });
        }
    }

    /** Wartet, bis nichts mehr lädt: Sonst läse ein noch laufendes Laden, was der Test gerade umbaut. */
    private static void awaitLoaded(
            final View root
    ) {
        Screens.await(() -> root.findViewById(R.id.progress).getVisibility() == View.INVISIBLE);
    }

    /* Zeilen und Kopfleiste ------------------------------------------------------------------------ */

    static List<String> names(
            final View root
    ) {
        final List<String> names = new ArrayList<>();
        for (final View item : Taps.items(root, R.id.list)) {
            names.add(Taps.text(item, R.id.name));
        }
        return names;
    }

    static View row(
            final View root,
            final String name
    ) {
        return Taps.item(root, R.id.list, R.id.name, name);
    }

    static View awaitRow(
            final View root,
            final String name
    ) {
        Screens.await(() -> row(root, name) != null);
        return row(root, name);
    }

    static void awaitNames(
            final View root,
            final String... expected
    ) {
        Screens.await(() -> names(root).equals(List.of(expected)));
    }

    /** Eine Angabe der Zeile (Branch, voraus, zurück, geändert) oder leer, wenn sie nicht gezeigt wird. */
    static String fact(
            final View row,
            final int id
    ) {
        final TextView view = row.findViewById(id);
        return view.getVisibility() == View.VISIBLE ? view.getText().toString() : "";
    }

    static MaterialToolbar toolbar(
            final View root
    ) {
        return root.findViewById(R.id.toolbar);
    }

    static String title(
            final View root
    ) {
        return String.valueOf(toolbar(root).getTitle());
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

    /** Wie {@link #menu}, aber ohne den Hauptthread weiterlaufen zu lassen. */
    static void tap(
            final View root,
            final int itemId
    ) {
        assertTrue(offers(root, itemId));
        assertTrue(toolbar(root).getMenu().performIdentifierAction(itemId, 0));
    }

    /** Die App schaltet auf „Aktivität“ oder „Entdecken“ um; in einer Test-Activity braucht es dafür eine Leiste. */
    static BottomNavigationView navigationBar(
            final Fragment fragment
    ) {
        final BottomNavigationView bar = new BottomNavigationView(fragment.requireContext());
        bar.setId(R.id.navigation);
        bar.inflateMenu(R.menu.menu_main_nav);
        ((ViewGroup) fragment.requireActivity().findViewById(android.R.id.content)).addView(bar);
        return bar;
    }

    /* Warteschlange -------------------------------------------------------------------------------- */

    List<OperationEntry> entries() {
        ShadowLooper.idleMainLooper();
        return services.operations().entries().getValue();
    }

    void awaitAllFinished(
            final int count
    ) {
        Screens.await(() -> entries().size() == count && entries().stream().allMatch(entry -> entry.state().isFinished()));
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
            final Runnable change
    ) throws InterruptedException {
        final CountDownLatch changed = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(0);
        final Operation fetch = blocking(repo, GitProgress.UNKNOWN, release);
        services.operations().enqueue(new Operation() {
            @Override
            public OperationKind kind() {
                return fetch.kind();
            }

            @Override
            public String title() {
                return fetch.title();
            }

            @Override
            public File directory() {
                return fetch.directory();
            }

            @Override
            public OperationOutcome execute(
                    final GitEngine engine,
                    final GitProgress progress
            ) throws GitFailureException {
                change.run();
                changed.countDown();
                return fetch.execute(engine, progress);
            }
        });
        assertTrue(changed.await(WAIT_SECONDS, TimeUnit.SECONDS));
        final long deadline = System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(WAIT_SECONDS);
        while (services.operations().hasActive(repo)) {
            assertTrue("Der Vorgang lief nicht zu Ende", System.currentTimeMillis() < deadline);
            Thread.sleep(5L);
        }
    }

    /** Ein Abruf für {@code repo}, der seinen Fortschritt meldet und läuft, bis {@code release} fällt. */
    static Operation blocking(
            final File repo,
            final float fraction,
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
            }
        };
    }
}
