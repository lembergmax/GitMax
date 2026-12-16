package de.lembergmax.gitmax.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.content.Intent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ListView;
import android.widget.TextView;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.domain.model.UpdateRequest;
import de.lembergmax.gitmax.ops.OperationHistory;
import de.lembergmax.gitmax.ops.OperationQueue;
import de.lembergmax.gitmax.ops.Operations;
import de.lembergmax.gitmax.storage.MemoryKeyValueStore;
import de.lembergmax.gitmax.ui.AllFilesAccessShadow;
import de.lembergmax.gitmax.ui.MainActivity;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.ShortcutActions;
import de.lembergmax.gitmax.ui.SyncRepos;

import org.eclipse.jgit.api.Git;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAppWidgetManager;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Prüft das Widget „Repos mit Arbeit“: welche Repos es zeigt, seine Zähler in beiden Sprachen und wann es sich erneuert. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = AllFilesAccessShadow.class)
public final class RepoWidgetTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private final Application app = ApplicationProvider.getApplicationContext();
    private File workspace;

    /** Den eigenen Schalter des Ersatzes setzt Robolectric nicht zurück; sonst wirkte „ohne Freigabe“ in späteren Tests nach. */
    @After
    public void restoreAccess() {
        AllFilesAccessShadow.resetAccess();
    }

    @Before
    public void setUp() throws Exception {
        // Robolectric setzt den Schalter des Ersatzes nicht zurück; ein früherer Test kann ihn ausgeschaltet haben.
        AllFilesAccessShadow.grant(true);
        workspace = folder.newFolder("arbeit");
        ServiceLocator.from(app).workspace().addRoot(workspace);
        SyncRepos.clone(folder.getRoot(), workspace, "sauber");
        final File changed = SyncRepos.clone(folder.getRoot(), workspace, "geaendert");
        SyncRepos.write(changed, "datei.txt", "neu\n");
        SyncRepos.write(changed, "zweite.txt", "neu\n");
        final File ahead = SyncRepos.clone(folder.getRoot(), workspace, "voraus");
        SyncRepos.write(ahead, "datei.txt", "lokal\n");
        SyncRepos.commitAll(ahead, "Lokal");
        behind("zurueck");
    }

    @Test
    public void onlyReposWithWorkAreShownWithShortCounters() {
        final View widget = addWidget();

        awaitRows(widget, 3);

        assertEquals(List.of("geaendert: 2 changed", "voraus: ↑ 1", "zurueck: ↓ 1"), rows(widget));
        assertEquals(app.getString(R.string.local_update_all), text(widget, R.id.widget_update_all));
        assertEquals("GitMax", text(widget, R.id.widget_title));
    }

    @Test
    @Config(sdk = 35, shadows = AllFilesAccessShadow.class, qualifiers = "de")
    public void theCountersSpeakGerman() {
        final View widget = addWidget();

        awaitRows(widget, 3);

        assertEquals("geaendert: 2 geändert", rows(widget).get(0));
        assertEquals("Alle aktualisieren", text(widget, R.id.widget_update_all));
        final View row = list(widget).getAdapter().getView(0, null, list(widget));
        assertEquals("geaendert, 2 geänderte Dateien", row.findViewById(R.id.widget_row).getContentDescription().toString());
        assertEquals("geaendert synchronisieren",
                row.findViewById(R.id.widget_row_sync).getContentDescription().toString());
    }

    @Test
    public void updateAllStartsTheShortcutAction() {
        final View widget = addWidget();
        awaitRows(widget, 3);

        widget.findViewById(R.id.widget_update_all).performClick();

        final Intent started = shadowOf(app).getNextStartedActivity();
        assertNotNull(started);
        assertEquals(ShortcutActions.UPDATE_ALL, started.getAction());
        assertEquals(MainActivity.class.getName(), started.getComponent().getClassName());
    }

    @Test
    public void aTapOnARowOpensTheRepoAndItsButtonAsksToSync() {
        final View widget = addWidget();
        awaitRows(widget, 3);
        final ListView list = list(widget);
        list.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, 1080, 2000);
        final View row = list.getChildAt(1);

        row.findViewById(R.id.widget_row_sync).performClick();
        assertStarted(ShortcutActions.SYNC_REPO, "voraus");

        list.performItemClick(row, 1, list.getItemIdAtPosition(1));
        assertStarted(ShortcutActions.OPEN_REPO, "voraus");
    }

    @Test
    public void withTheAppLockNoRepoIsNamed() {
        ServiceLocator.from(app).settings().setAppLock(true);

        final View widget = addWidget();

        Screens.await(() -> text(widget, R.id.widget_empty).equals(app.getString(R.string.widget_locked)));
        assertTrue(rows(widget).isEmpty());
    }

    @Test
    public void withoutAnyWorkItSaysSo() throws Exception {
        final File other = folder.newFolder("leer");
        ServiceLocator.from(app).workspace().removeRoot(workspace);
        ServiceLocator.from(app).workspace().addRoot(other);

        final View widget = addWidget();

        Screens.await(() -> text(widget, R.id.widget_empty).equals(app.getString(R.string.widget_empty)));
        assertTrue(rows(widget).isEmpty());
    }

    @Test
    public void withoutFileAccessItAsksToSetUpTheApp() {
        AllFilesAccessShadow.grant(false);

        final View widget = addWidget();

        Screens.await(() -> text(widget, R.id.widget_empty).equals(app.getString(R.string.widget_setup)));
        assertEquals(View.GONE, widget.findViewById(R.id.widget_update_all).getVisibility());
    }

    @Test
    public void aFinishedOperationRefreshesTheWidget() {
        final View widget = addWidget();
        awaitRows(widget, 3);

        ServiceLocator.from(app).operations().enqueue(Operations.sync(new File(workspace, "voraus"),
                UpdateRequest.Strategy.MERGE, null));

        Screens.await(() -> rows(widget).equals(List.of("geaendert: 2 changed", "zurueck: ↓ 1")));
    }

    @Test
    public void aRepoWithARunningOperationKeepsItsLastState() throws Exception {
        final ServiceLocator services = ServiceLocator.from(app);
        final OperationQueue queue = new OperationQueue(services.engine(), Runnable::run, System::currentTimeMillis,
                new OperationHistory(new MemoryKeyValueStore()));
        final WidgetRepoReader reader = new WidgetRepoReader(services.workspace(), services.localRepos(), queue);
        final File busy = new File(workspace, "geaendert");
        assertEquals(2, changedOf(reader, "geaendert"));
        assertTrue(new File(busy, "zweite.txt").delete());

        // Wie beim Abruf im Hintergrund: Der Ordner ist belegt, der Leser fasst ihn nicht an und behält den letzten Stand.
        assertTrue(queue.tryReserve(busy));
        assertEquals(2, changedOf(reader, "geaendert"));

        queue.release(busy);
        assertEquals(1, changedOf(reader, "geaendert"));
        // Danach ist der Ordner wieder frei.
        assertTrue(queue.tryReserve(busy));
    }

    @Test
    public void manyReposEndInACountOfTheRest() {
        final List<WidgetRepo> repos = new ArrayList<>();
        for (int index = 0; index < WidgetRenderer.MAX_ROWS + 2; index += 1) {
            repos.add(new WidgetRepo("/arbeit/r" + index, "r" + index, 1, 0, 0, false));
        }

        final View widget = WidgetRenderer.render(app, new WidgetContent(true, false, repos))
                .apply(app, new AppWidgetHostView(app));

        final ListView list = list(widget);
        assertEquals(WidgetRenderer.MAX_ROWS + 1, list.getAdapter().getCount());
        final View last = list.getAdapter().getView(WidgetRenderer.MAX_ROWS, null, list);
        assertEquals("2 more repos", text(last, R.id.widget_row_name));
        assertEquals(View.GONE, last.findViewById(R.id.widget_row_sync).getVisibility());
    }

    @Test
    public void aConflictIsNamedFirst() {
        final View row = WidgetRenderer.row(app, new WidgetRepo("/arbeit/a", "a", 2, 1, 3, true))
                .apply(app, new FrameLayout(app));

        assertEquals("Conflict · 2 changed · ↑ 1 · ↓ 3", text(row, R.id.widget_row_counts));
    }

    private static int changedOf(
            final WidgetRepoReader reader,
            final String name
    ) {
        return reader.read().repos().stream()
                .filter(repo -> repo.name().equals(name))
                .findFirst()
                .orElseThrow()
                .changed();
    }

    private void assertStarted(
            final String action,
            final String repo
    ) {
        final Intent started = shadowOf(app).getNextStartedActivity();
        assertNotNull(started);
        assertEquals(action, started.getAction());
        assertEquals(new File(workspace, repo).getAbsolutePath(), started.getStringExtra(ShortcutActions.EXTRA_REPO));
        assertEquals(MainActivity.class.getName(), started.getComponent().getClassName());
    }

    private void behind(
            final String name
    ) throws Exception {
        final File work = SyncRepos.clone(folder.getRoot(), workspace, name);
        final File other = new File(folder.getRoot(), name + "-other");
        Git.cloneRepository().setURI(SyncRepos.server(folder.getRoot(), name).getAbsolutePath()).setDirectory(other).call()
                .close();
        SyncRepos.write(other, "fern.txt", "fern\n");
        SyncRepos.commitAll(other, "Fern");
        try (Git git = Git.open(other)) {
            git.push().setRemote("origin").add("main").call();
        }
        try (Git git = Git.open(work)) {
            git.fetch().setRemote("origin").call();
        }
    }

    private View addWidget() {
        final ShadowAppWidgetManager manager = shadowOf(AppWidgetManager.getInstance(app));
        final int id = manager.createWidget(RepoWidgetProvider.class, R.layout.widget_repos);
        final View widget = manager.getViewFor(id);
        // Die Zeilen einer Liste setzt Android nur in einem AppWidgetHostView, wie auf dem Startbildschirm.
        new AppWidgetHostView(app).addView(widget);
        ServiceLocator.from(app).widgets().refreshNow();
        ShadowLooper.idleMainLooper();
        return widget;
    }

    private static ListView list(
            final View widget
    ) {
        return widget.findViewById(R.id.widget_list);
    }

    private static void awaitRows(
            final View widget,
            final int count
    ) {
        Screens.await(() -> list(widget).getAdapter() != null && list(widget).getAdapter().getCount() == count);
    }

    /** Je Zeile „Name: Zähler“. */
    private static List<String> rows(
            final View widget
    ) {
        final List<String> rows = new ArrayList<>();
        final ListView list = list(widget);
        if (list.getAdapter() == null) {
            return rows;
        }
        for (int index = 0; index < list.getAdapter().getCount(); index += 1) {
            final View row = list.getAdapter().getView(index, null, list);
            rows.add(text(row, R.id.widget_row_name) + ": " + text(row, R.id.widget_row_counts));
        }
        assertFalse(rows.contains(null));
        return rows;
    }

    private static String text(
            final View view,
            final int id
    ) {
        return ((TextView) view.findViewById(id)).getText().toString();
    }
}
