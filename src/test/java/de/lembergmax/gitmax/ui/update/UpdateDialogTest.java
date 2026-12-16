package de.lembergmax.gitmax.ui.update;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Intent;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.databinding.FragmentSettingsBinding;
import de.lembergmax.gitmax.provider.FakeServer;
import de.lembergmax.gitmax.provider.GithubReleases;
import de.lembergmax.gitmax.ui.AllFilesAccessShadow;
import de.lembergmax.gitmax.ui.FileUriShadow;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.MainActivity;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.settings.SettingsFragment;
import de.lembergmax.gitmax.update.ApkDownload;
import de.lembergmax.gitmax.update.ApkInspector;
import de.lembergmax.gitmax.update.UpdateService;

import org.junit.After;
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
import java.util.Optional;
import java.util.Set;

/** Prüft die Aktualisierung in der Oberfläche: Zeile in den Einstellungen, Dialog, Installation und die Suche beim Start. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = {AllFilesAccessShadow.class, FileUriShadow.class}, instrumentedPackages = "androidx.core.content")
public final class UpdateDialogTest {

    private static final String CERTIFICATE = "c0ffee";
    private static final String CONTENT = "apk-bytes";

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final Application app = ApplicationProvider.getApplicationContext();
    private final ServiceLocator services = ServiceLocator.from(app);
    private FakeServer server;
    private Set<String> installedSigners = Set.of(CERTIFICATE);

    @Before
    public void setUp() throws Exception {
        server = new FakeServer();
        server.on("/apk", FakeServer.Reply.ok(CONTENT));
        publish("v9.0.0");
    }

    @After
    public void tearDown() {
        server.close();
    }

    @Test
    public void aFoundVersionIsDownloadedAndHandedToTheInstaller() throws Exception {
        shadowOf(app.getPackageManager()).setCanRequestPackageInstalls(true);
        useTestServer();

        Screens.launch(SettingsFragment.class).onFragment(fragment -> {
            FragmentSettingsBinding.bind(fragment.requireView()).rowUpdate.getRoot().performClick();
            Screens.await(() -> message().startsWith("Version 9.0.0 "));

            button(AlertDialog.BUTTON_POSITIVE).performClick();

            Screens.await(() -> button(AlertDialog.BUTTON_POSITIVE).getText().toString()
                    .equals(app.getString(R.string.update_action_install)));
            final Intent install = shadowOf(app).getNextStartedActivity();
            assertNotNull(install);
            assertEquals(Intent.ACTION_VIEW, install.getAction());
            assertEquals("application/vnd.android.package-archive", install.getType());
            assertTrue(install.getData().toString().endsWith("GitMax-9.0.0.apk"));
            assertTrue((install.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0);
        });
    }

    @Test
    public void withoutThePermissionToInstallTheDialogLeadsToIt() throws Exception {
        shadowOf(app.getPackageManager()).setCanRequestPackageInstalls(false);
        useTestServer();

        Screens.launch(SettingsFragment.class).onFragment(fragment -> {
            FragmentSettingsBinding.bind(fragment.requireView()).rowUpdate.getRoot().performClick();
            Screens.await(() -> message().startsWith("Version 9.0.0 "));
            button(AlertDialog.BUTTON_POSITIVE).performClick();
            Screens.await(() -> message().equals(app.getString(R.string.update_permission)));

            button(AlertDialog.BUTTON_POSITIVE).performClick();

            final Intent settings = shadowOf(app).getNextStartedActivity();
            assertEquals(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, settings.getAction());
            assertEquals("package:" + app.getPackageName(), settings.getData().toString());
        });
    }

    @Test
    public void theNewestVersionIsSaidToBeTheNewest() throws Exception {
        publish("v0.0.1");
        useTestServer();

        Screens.launch(SettingsFragment.class).onFragment(fragment -> {
            FragmentSettingsBinding.bind(fragment.requireView()).rowUpdate.getRoot().performClick();

            Screens.await(() -> message().equals(app.getString(R.string.update_up_to_date, "0.2.0")));
        });
    }

    @Test
    public void aBuildWithAnotherKeyIsSentToGithubInstead() throws Exception {
        installedSigners = Set.of("debug");
        useTestServer();

        Screens.launch(SettingsFragment.class).onFragment(fragment -> {
            FragmentSettingsBinding.bind(fragment.requireView()).rowUpdate.getRoot().performClick();
            Screens.await(() -> message().equals(app.getString(R.string.update_unsupported)));

            button(AlertDialog.BUTTON_POSITIVE).performClick();

            assertEquals(UpdateService.RELEASES_PAGE, shadowOf(app).getNextStartedActivity().getDataString());
        });
        assertTrue(server.requests().isEmpty());
    }

    @Test
    public void aFailedSearchCanBeRepeated() throws Exception {
        server.on("/latest", FakeServer.Reply.status(403, "{}"));
        useTestServer();

        Screens.launch(SettingsFragment.class).onFragment(fragment -> {
            FragmentSettingsBinding.bind(fragment.requireView()).rowUpdate.getRoot().performClick();
            Screens.await(() -> message().equals(app.getString(R.string.update_failed_rate)));
            publish("v9.0.0");

            button(AlertDialog.BUTTON_POSITIVE).performClick();

            Screens.await(() -> message().startsWith("Version 9.0.0 "));
        });
    }

    @Test
    public void theStartOfTheAppOffersANewVersion() throws Exception {
        useTestServer();

        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> Screens.await(() -> message().startsWith("Version 9.0.0 ")));
        }
    }

    @Test
    public void aTestBuildNeverAsksGithubOnItsOwn() {
        assertFalse(services.updates().canSelfUpdate());
    }

    private void useTestServer() throws Exception {
        final File directory = new File(app.getCacheDir(), "updates");
        final ApkInspector inspector = new ApkInspector() {
            @Override
            public Optional<Apk> installed() {
                return Optional.of(new Apk(app.getPackageName(), 2L, installedSigners));
            }

            @Override
            public Optional<Apk> read(
                    final File file
            ) {
                return Optional.of(new Apk(app.getPackageName(), 3L, Set.of(CERTIFICATE)));
            }
        };
        services.replaceUpdates(new UpdateService(new GithubReleases(server.url() + "/latest"),
                new ApkDownload(url -> url.getHost().equals("127.0.0.1")), inspector, services.settings(), "0.2.0", CERTIFICATE,
                directory, System::currentTimeMillis));
    }

    private void publish(
            final String tag
    ) {
        server.on("/latest", FakeServer.Reply.ok("{\"tag_name\":\"" + tag + "\",\"assets\":[{\"name\":\"GitMax.apk\","
                + "\"browser_download_url\":\"" + server.url() + "/apk\",\"size\":" + CONTENT.length() + "}]}"));
    }

    private static String message() {
        ShadowLooper.idleMainLooper();
        final AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
        if (dialog == null) {
            return "";
        }
        final View view = dialog.findViewById(R.id.message);
        return view == null ? "" : ((TextView) view).getText().toString();
    }

    private static Button button(
            final int which
    ) {
        ShadowLooper.idleMainLooper();
        return ((AlertDialog) ShadowDialog.getLatestDialog()).getButton(which);
    }
}
