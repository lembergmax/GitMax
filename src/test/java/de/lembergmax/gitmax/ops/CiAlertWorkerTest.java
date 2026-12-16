package de.lembergmax.gitmax.ops;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.Intent;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.work.ListenableWorker;
import androidx.work.testing.TestWorkerBuilder;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.domain.model.AccountEndpoint;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.provider.FakeServer;
import de.lembergmax.gitmax.provider.ForgeClient;
import de.lembergmax.gitmax.provider.ProviderClients;
import de.lembergmax.gitmax.repository.AccountRepository;
import de.lembergmax.gitmax.repository.ForgeRepository;
import de.lembergmax.gitmax.repository.RemoteRepoRepository;
import de.lembergmax.gitmax.storage.AppSettings;
import de.lembergmax.gitmax.storage.JsonFileStore;
import de.lembergmax.gitmax.storage.MemoryKeyValueStore;
import de.lembergmax.gitmax.storage.SecretCipher;
import de.lembergmax.gitmax.storage.SecretVault;
import de.lembergmax.gitmax.ui.AllFilesAccessShadow;
import de.lembergmax.gitmax.ui.ci.CiLink;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.transport.URIish;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.io.File;
import java.util.concurrent.Executors;

/** Prüft die Meldung über rote Läufe im Abruf im Hintergrund, gegen einen Test-Server. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = AllFilesAccessShadow.class)
public final class CiAlertWorkerTest {

    private static final String RUNS = "/repos/max/app/actions/runs";

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private final Application app = ApplicationProvider.getApplicationContext();
    private final ServiceLocator services = ServiceLocator.from(app);
    private final NotificationManager notifications = app.getSystemService(NotificationManager.class);
    private FakeServer server;
    private File repo;

    @Before
    public void setUp() throws Exception {
        server = new FakeServer();
        server.on("/user", FakeServer.Reply.ok("{\"login\":\"max\",\"id\":1}"));
        final AccountRepository accounts = new AccountRepository(new MemoryKeyValueStore(),
                new SecretVault(new MemoryKeyValueStore(), new PlainCipher()), ProviderClients::forProvider, () -> "konto");
        accounts.connect(new AccountEndpoint(ProviderType.GITHUB, "127.0.0.1", server.url()), "token");
        final RemoteRepoRepository remoteRepos = new RemoteRepoRepository(new JsonFileStore(folder.newFolder("cache")), accounts,
                ProviderClients::forProvider, System::currentTimeMillis);
        services.replaceForge(new ForgeRepository(accounts, remoteRepos, services.localRepos(), ForgeClient::forProvider));

        final File root = folder.newFolder("arbeit");
        services.workspace().addRoot(root);
        repo = new File(root, "app");
        try (Git git = Git.init().setInitialBranch("main").setDirectory(repo).call()) {
            git.remoteAdd().setName("origin").setUri(new URIish("http://127.0.0.1/max/app.git")).call();
        }
        services.settings().setBackgroundFetch(AppSettings.FetchInterval.SIX_HOURS);
        // Die CI wird auch für ein Repo geprüft, das vom Abrufen ausgenommen ist; so geht hier auch nichts ins Netz.
        services.repoSettings().setBackgroundFetch(repo, false);
        services.ciAlerts().enable(repo);
    }

    @After
    public void tearDown() {
        server.close();
    }

    @Test
    public void aFailedRunIsReportedOnceAndItsTapOpensIt() {
        serve(failed(900, "Fix the list", "main"));

        assertEquals(ListenableWorker.Result.success(), runWorker());

        final Notification news = shadowOf(notifications).getNotification(tag(900), NotificationFactory.ID_CI);
        assertEquals(app.getString(R.string.notification_ci_title, "app"), news.extras.getString(Notification.EXTRA_TITLE));
        assertEquals("Fix the list · main", String.valueOf(news.extras.getCharSequence(Notification.EXTRA_TEXT)));
        final Intent tap = shadowOf(news.contentIntent).getSavedIntent();
        assertEquals(R.id.ciRunFragment, CiLink.read(tap).orElseThrow().destination());

        notifications.cancelAll();
        runWorker();

        assertNull(shadowOf(notifications).getNotification(tag(900), NotificationFactory.ID_CI));
    }

    @Test
    public void severalNewFailuresComeAsOneMessageThatOpensTheList() {
        serve(failed(901, "Second", "") + "," + failed(900, "First", "main"));

        runWorker();

        final Notification news = shadowOf(notifications).getNotification(tag(901), NotificationFactory.ID_CI);
        assertEquals(app.getResources().getQuantityString(R.plurals.notification_ci_many_title, 2, 2, "app"),
                news.extras.getString(Notification.EXTRA_TITLE));
        assertEquals("Second\nFirst · main", String.valueOf(news.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)));
        assertEquals(R.id.ciRunsFragment,
                CiLink.read(shadowOf(news.contentIntent).getSavedIntent()).orElseThrow().destination());
    }

    @Test
    public void laterFailuresGetTheirOwnMessageAndKeepTheEarlierOne() {
        serve(failed(900, "First", "main"));
        runWorker();
        serve(failed(901, "Second", "main") + "," + failed(900, "First", "main"));

        runWorker();

        final Notification first = shadowOf(notifications).getNotification(tag(900), NotificationFactory.ID_CI);
        final Notification second = shadowOf(notifications).getNotification(tag(901), NotificationFactory.ID_CI);
        final Intent opensFirst = shadowOf(first.contentIntent).getSavedIntent();
        final Intent opensSecond = shadowOf(second.contentIntent).getSavedIntent();
        assertEquals(900L, opensFirst.getLongExtra("de.lembergmax.gitmax.extra.CI_RUN", 0L));
        assertEquals(901L, opensSecond.getLongExtra("de.lembergmax.gitmax.extra.CI_RUN", 0L));
    }

    @Test
    public void withoutPermissionToNotifyNothingIsAskedOrForgotten() {
        serve(failed(900, "Fix", "main"));
        shadowOf(notifications).setNotificationsEnabled(false);

        runWorker();

        assertTrue(server.requests().stream().noneMatch(request -> request.pathAndQuery().startsWith(RUNS)));
        assertTrue(services.repoSettings().seenCiRuns(repo).isEmpty());
    }

    @Test
    public void withTheBackgroundFetchOffNothingIsChecked() {
        serve(failed(900, "Fix", "main"));
        services.settings().setBackgroundFetch(AppSettings.FetchInterval.OFF);

        runWorker();

        assertTrue(server.requests().stream().noneMatch(request -> request.pathAndQuery().startsWith(RUNS)));
    }

    private ListenableWorker.Result runWorker() {
        return TestWorkerBuilder.from(app, BackgroundFetchWorker.class, Executors.newSingleThreadExecutor()).build().doWork();
    }

    private String tag(
            final long run
    ) {
        return repo.getAbsolutePath() + "#" + run;
    }

    private void serve(
            final String runs
    ) {
        server.on(RUNS, FakeServer.Reply.ok("{\"workflow_runs\":[" + runs + "]}"));
    }

    /** Ein Lauf, der in jedem Fall erst nach dem Einschalten gescheitert ist. */
    private static String failed(
            final long id,
            final String title,
            final String branch
    ) {
        return "{\"id\":" + id + ",\"display_title\":\"" + title + "\",\"head_branch\":\"" + branch + "\",\"status\":\"completed\","
                + "\"conclusion\":\"failure\",\"updated_at\":\"2100-01-01T00:00:00Z\"}";
    }

    /** Speichert unverschlüsselt: Unter Robolectric gibt es weder Keystore noch {@code KeyGenerator} für AES. */
    private static final class PlainCipher implements SecretCipher {

        @Override
        public byte[] encrypt(
                final byte[] plain,
                final byte[] aad
        ) {
            return plain.clone();
        }

        @Override
        public byte[] decrypt(
                final byte[] sealed,
                final byte[] aad
        ) {
            return sealed.clone();
        }
    }
}
