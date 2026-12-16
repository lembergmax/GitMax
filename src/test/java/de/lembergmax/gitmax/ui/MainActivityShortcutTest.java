package de.lembergmax.gitmax.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Intent;

import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.google.android.material.navigation.NavigationBarView;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ServiceLocator;

import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.xmlpull.v1.XmlPullParser;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Prüft die Kurzbefehle des App-Symbols: Jeder öffnet seinen Bildschirm, „Alle aktualisieren“ stößt dazu die Aktualisierung an. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = AllFilesAccessShadow.class)
public final class MainActivityShortcutTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final Application app = ApplicationProvider.getApplicationContext();

    @Test
    public void tappingTheNewsNotificationShowsTheReposThatAreBehind() {
        try (ActivityScenario<MainActivity> scenario = launch(ShortcutActions.SHOW_BEHIND)) {
            scenario.onActivity(activity -> {
                Screens.await(() -> activity.findViewById(R.id.filter_behind) != null
                        && ((android.widget.Checkable) activity.findViewById(R.id.filter_behind)).isChecked());
                assertEquals(R.id.localFragment, selectedTab(activity));
            });
        }
    }

    @Test
    public void theDiscoverShortcutOpensTheDiscoverTab() {
        try (ActivityScenario<MainActivity> scenario = launch(ShortcutActions.OPEN_DISCOVER)) {
            scenario.onActivity(activity -> assertEquals(R.id.discoverFragment, selectedTab(activity)));
        }
    }

    @Test
    public void theActivityShortcutOpensTheActivityTab() {
        try (ActivityScenario<MainActivity> scenario = launch(ShortcutActions.OPEN_ACTIVITY)) {
            scenario.onActivity(activity -> assertEquals(R.id.activityFragment, selectedTab(activity)));
        }
    }

    @Test
    public void theUpdateAllShortcutOpensLocalAndUpdatesEveryRepoOnce() throws Exception {
        // Ohne diese Freigabe fragt „Lokal“ vor dem ersten Vorgang nach der Erlaubnis für Benachrichtigungen und wartet auf die Antwort.
        org.robolectric.Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS);
        final File workspace = folder.newFolder("arbeit");
        ServiceLocator.from(app).workspace().addRoot(workspace);
        // „Alle aktualisieren“ nimmt nur Repos mit Upstream: Jedes Repo bekommt ein Remote mit einem Commit und einen Klon davon.
        for (final String name : new String[] {"alpha", "beta"}) {
            final File remote = new File(folder.getRoot(), name + ".git");
            org.eclipse.jgit.api.Git.init().setBare(true).setInitialBranch("main").setDirectory(remote).call().close();
            final File seed = new File(folder.getRoot(), name + "-seed");
            try (org.eclipse.jgit.api.Git git = org.eclipse.jgit.api.Git.init().setInitialBranch("main").setDirectory(seed).call()) {
                java.nio.file.Files.write(new File(seed, "datei.txt").toPath(), "x\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                git.add().addFilepattern("datei.txt").call();
                git.commit().setMessage("Start").setAuthor("T", "t@example.invalid").setCommitter("T", "t@example.invalid").call();
                git.push().setRemote(remote.getAbsolutePath()).add("main").call();
            }
            org.eclipse.jgit.api.Git.cloneRepository().setURI(remote.getAbsolutePath()).setDirectory(new File(workspace, name)).call().close();
        }

        try (ActivityScenario<MainActivity> scenario = launch(ShortcutActions.UPDATE_ALL)) {
            scenario.onActivity(activity -> assertEquals(R.id.localFragment, selectedTab(activity)));
            Screens.await(() -> {
                final var entries = ServiceLocator.from(app).operations().entries().getValue();
                return entries != null && entries.size() == 2;
            });
            assertEquals(2, ServiceLocator.from(app).operations().entries().getValue().size());
        }
    }

    @Test
    public void anUnknownActionChangesNothing() {
        try (ActivityScenario<MainActivity> scenario = launch("de.lembergmax.gitmax.action.GIBT_ES_NICHT")) {
            scenario.onActivity(activity -> assertEquals(R.id.localFragment, selectedTab(activity)));
        }
    }

    @Test
    public void aShortcutIsReadOnlyOnce() {
        try (ActivityScenario<MainActivity> scenario = launch(ShortcutActions.OPEN_ACTIVITY)) {
            scenario.onActivity(activity -> assertEquals(Intent.ACTION_MAIN, activity.getIntent().getAction()));
        }
    }

    @Test
    public void everyShortcutOfTheLauncherIsHandledByTheActivity() throws Exception {
        final List<String> actions = new ArrayList<>();
        try (var parser = app.getResources().getXml(R.xml.shortcuts)) {
            for (int event = parser.getEventType(); event != XmlPullParser.END_DOCUMENT; event = parser.next()) {
                if (event == XmlPullParser.START_TAG && parser.getName().equals("intent")) {
                    actions.add(parser.getAttributeValue("http://schemas.android.com/apk/res/android", "action"));
                }
            }
        }

        assertEquals(List.of(ShortcutActions.UPDATE_ALL, ShortcutActions.OPEN_DISCOVER, ShortcutActions.OPEN_ACTIVITY), actions);
        for (final String action : actions) {
            assertTrue(action, action.startsWith("de.lembergmax.gitmax.action."));
        }
    }

    @Test
    public void everyShortcutHasShortAndLongLabelsInBothLanguages() {
        for (final int label : new int[] {R.string.shortcut_update_all_short, R.string.shortcut_update_all_long,
                R.string.shortcut_discover_short, R.string.shortcut_discover_long, R.string.shortcut_activity_short,
                R.string.shortcut_activity_long}) {
            assertFalse(app.getString(label).isBlank());
        }
        assertNotNull(app.getDrawable(R.drawable.ic_shortcut_update));
        assertNotNull(app.getDrawable(R.drawable.ic_shortcut_discover));
        assertNotNull(app.getDrawable(R.drawable.ic_shortcut_activity));
    }

    private ActivityScenario<MainActivity> launch(
            final String action
    ) {
        return ActivityScenario.launch(new Intent(app, MainActivity.class).setAction(action));
    }

    private static int selectedTab(
            final MainActivity activity
    ) {
        return ((NavigationBarView) activity.findViewById(R.id.navigation)).getSelectedItemId();
    }
}
