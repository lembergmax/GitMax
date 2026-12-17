package de.lembergmax.gitmax.ui.lock;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.app.Dialog;
import android.app.KeyguardManager;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.inspector.WindowInspector;
import android.widget.Checkable;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.PopupMenu;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.navigation.NavigationBarView;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.domain.model.LockTimeout;
import de.lembergmax.gitmax.provider.FakeServer;
import de.lembergmax.gitmax.provider.GithubReleases;
import de.lembergmax.gitmax.ui.AllFilesAccessShadow;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.MainActivity;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.ShortcutActions;
import de.lembergmax.gitmax.ui.common.Tabs;
import de.lembergmax.gitmax.ui.crash.CrashHintDialogFragment;
import de.lembergmax.gitmax.ui.local.NewRepoSheetFragment;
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
import org.robolectric.Robolectric;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowSystemClock;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Prüft, dass die Sperre vor jedem Einstieg steht (Symbol, Teilen, Kurzbefehl, Meldung), Dialoge verbirgt und nach dem Verlassen
 * zur eingestellten Zeit wieder fragt. Die Activities werden so geschaltet, wie Android es tut.
 */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = AllFilesAccessShadow.class)
public final class AppLockEntryTest {

    private static final String SHARED = "https://github.com/octo/demo";

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final Application app = ApplicationProvider.getApplicationContext();
    private final ServiceLocator services = ServiceLocator.from(app);
    private final AppLock lock = services.appLock();
    private final FakeUnlockPrompts prompts = new FakeUnlockPrompts();
    private final List<ActivityController<?>> screens = new ArrayList<>();

    @Before
    public void turnTheLockOn() {
        shadowOf(app.getSystemService(KeyguardManager.class)).setIsDeviceSecure(true);
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS);
        services.settings().setAppLock(true);
        lock.replacePrompts(prompts);
    }

    /** Schließt jede Activity: Sonst baut ein späterer Test sie neu auf, etwa beim Wechsel auf ein dunkles Design. */
    @After
    public void closeTheScreens() {
        screens.forEach(ActivityController::close);
    }

    private <T extends Activity> ActivityController<T> build(
            final Class<T> type,
            final Intent intent
    ) {
        final ActivityController<T> screen = Robolectric.buildActivity(type, intent);
        screens.add(screen);
        return screen;
    }

    @Test
    public void aStartShowsNothingButTheLockScreen() {
        final ActivityController<MainActivity> main = open(launcher());

        assertTrue(contentHidden(main.get()));
        unlockThroughLockScreen(main);

        assertFalse(contentHidden(main.get()));
        assertNull(shadowOf(app).getNextStartedActivity());
    }

    @Test
    public void withoutTheLockNothingChanges() {
        services.settings().setAppLock(false);

        final ActivityController<MainActivity> main = open(launcher());

        assertFalse(contentHidden(main.get()));
        assertNull(shadowOf(app).getNextStartedActivity());
    }

    @Test
    public void sharingWaitsForTheUnlock() {
        final ActivityController<MainActivity> main = open(share());

        assertEquals(R.id.localFragment, selectedTab(main.get()));
        assertEquals(Intent.ACTION_SEND, main.get().getIntent().getAction());
        unlockThroughLockScreen(main);

        assertEquals(R.id.discoverFragment, selectedTab(main.get()));
        assertEquals(Intent.ACTION_MAIN, main.get().getIntent().getAction());
    }

    @Test
    public void theNewsNotificationWaitsForTheUnlock() {
        final ActivityController<MainActivity> main = open(launcher().setAction(ShortcutActions.SHOW_BEHIND));

        assertFalse(((Checkable) main.get().findViewById(R.id.filter_behind)).isChecked());
        unlockThroughLockScreen(main);

        Screens.await(() -> ((Checkable) main.get().findViewById(R.id.filter_behind)).isChecked());
    }

    @Test
    public void updateAllFromTheShortcutRunsOnlyAfterTheUnlock() throws Exception {
        addRepoWithUpstream();

        final ActivityController<MainActivity> main = open(launcher().setAction(ShortcutActions.UPDATE_ALL));
        ShadowLooper.idleMainLooper();
        assertTrue(operations() == 0);
        unlockThroughLockScreen(main);

        Screens.await(() -> operations() == 1);
    }

    @Test
    public void aShareArrivingAfterTheTimeoutWaitsEvenWhenItComesBeforeTheReturn() {
        final ActivityController<MainActivity> main = unlocked();
        leave(main);
        later(Duration.ofMinutes(6));

        main.newIntent(share());
        main.restart().resume();

        assertTrue(contentHidden(main.get()));
        assertEquals(R.id.localFragment, selectedTab(main.get()));
        unlockThroughLockScreen(main);
        assertEquals(R.id.discoverFragment, selectedTab(main.get()));
    }

    @Test
    public void aTapOnTheAppIconDoesNotDropAWaitingShare() {
        final ActivityController<MainActivity> main = open(share());

        main.newIntent(launcher());
        unlockThroughLockScreen(main);

        assertEquals(R.id.discoverFragment, selectedTab(main.get()));
    }

    @Test
    public void afterFiveMinutesAwayItAsksAgainByDefault() {
        final ActivityController<MainActivity> main = unlocked();

        leave(main);
        later(Duration.ofMinutes(4));
        main.restart().resume();
        assertFalse(contentHidden(main.get()));
        assertNull(shadowOf(app).getNextStartedActivity());

        leave(main);
        later(Duration.ofMinutes(5));
        main.restart().resume();
        assertTrue(contentHidden(main.get()));
        assertLockScreenStarted();
    }

    @Test
    public void immediatelyAsksAfterEveryExit() {
        services.settings().setLockTimeout(LockTimeout.IMMEDIATELY);
        final ActivityController<MainActivity> main = unlocked();

        leave(main);
        main.restart().resume();

        assertTrue(contentHidden(main.get()));
        assertLockScreenStarted();
    }

    @Test
    public void onlyAtAppStartNeverAsksAfterAnExit() {
        services.settings().setLockTimeout(LockTimeout.APP_START);
        final ActivityController<MainActivity> main = unlocked();

        leave(main);
        later(Duration.ofDays(3));
        main.restart().resume();

        assertFalse(contentHidden(main.get()));
        assertNull(shadowOf(app).getNextStartedActivity());
    }

    @Test
    public void turningTheDeviceIsNotLeaving() {
        services.settings().setLockTimeout(LockTimeout.IMMEDIATELY);
        final ActivityController<MainActivity> main = unlocked();

        main.recreate();

        assertFalse(contentHidden(main.get()));
        assertNull(shadowOf(app).getNextStartedActivity());
    }

    @Test
    public void aPauseBehindASystemQuestionIsNotLeaving() {
        services.settings().setLockTimeout(LockTimeout.IMMEDIATELY);
        final ActivityController<MainActivity> main = unlocked();

        main.pause().resume();

        assertFalse(contentHidden(main.get()));
        assertNull(shadowOf(app).getNextStartedActivity());
    }

    @Test
    public void anOpenDialogIsHiddenWhileLockedAndComesBack() {
        final ActivityController<MainActivity> main = unlocked();
        final AlertDialog dialog = new MaterialAlertDialogBuilder(main.get()).setTitle("Secret").show();

        leave(main);
        assertFalse(visible(dialog));
        later(Duration.ofMinutes(6));
        main.restart().resume();
        assertFalse(visible(dialog));
        unlockThroughLockScreen(main);

        assertTrue(visible(dialog));
        assertTrue(dialog.isShowing());
    }

    @Test
    public void anOpenBottomSheetAndAnOpenMenuAreHiddenToo() {
        final ActivityController<MainActivity> main = unlocked();
        final MainActivity activity = main.get();
        NewRepoSheetFragment.show(activity.getSupportFragmentManager());
        ShadowLooper.idleMainLooper();
        final PopupMenu menu = new PopupMenu(activity, activity.findViewById(R.id.navigation));
        menu.getMenu().add("Secret entry");
        menu.show();
        ShadowLooper.idleMainLooper();
        assertEquals(2, visibleWindows(activity));

        leave(main);
        later(Duration.ofMinutes(6));
        main.restart().resume();

        assertEquals(0, visibleWindows(activity));
        assertTrue(contentHidden(activity));
    }

    @Test
    public void aShortTripShowsTheOpenDialogAgain() {
        final ActivityController<MainActivity> main = unlocked();
        final AlertDialog dialog = new MaterialAlertDialogBuilder(main.get()).setTitle("Secret").show();

        leave(main);
        later(Duration.ofMinutes(1));
        main.restart().resume();

        assertTrue(visible(dialog));
    }

    /** Dialog-Fragmente zeigen ihren Dialog beim Start selbst wieder; die Sperre muss ihn danach verbergen. */
    @Test
    public void aDialogFragmentStaysHiddenWhenTheActivityStartsAgain() {
        final ActivityController<MainActivity> main = unlocked();
        CrashHintDialogFragment.show(main.get().getSupportFragmentManager());
        ShadowLooper.idleMainLooper();
        final Dialog dialog = ShadowDialog.getLatestDialog();

        leave(main);
        later(Duration.ofMinutes(6));
        main.restart().resume();

        assertFalse(visible(dialog));
        unlockThroughLockScreen(main);
        assertTrue(visible(dialog));
    }

    @Test
    public void aDialogThatAppearsWhileLockedIsHiddenAtOnce() {
        final ActivityController<MainActivity> main = open(launcher());

        final AlertDialog late = new MaterialAlertDialogBuilder(main.get()).setTitle("Late").show();
        main.windowFocusChanged(false);

        assertFalse(visible(late));
    }

    @Test
    public void theLockScreenItselfStaysVisible() {
        final ActivityController<MainActivity> main = open(launcher());
        assertLockScreenStarted();
        main.pause();
        final ActivityController<LockActivity> screen = build(LockActivity.class, lockScreen()).setup();

        main.stop();
        main.windowFocusChanged(false);

        assertEquals(View.VISIBLE, screen.get().getWindow().getDecorView().getVisibility());
        assertEquals(View.VISIBLE, screen.get().findViewById(R.id.unlock).getVisibility());
    }

    /** Ein neuer Start der Oberfläche fragt auch dann, wenn der Prozess noch lief (App weggewischt). */
    @Test
    public void aNewStartOfTheScreenAsksAgain() {
        final ActivityController<MainActivity> first = unlocked();
        leave(first);
        first.destroy();

        final ActivityController<MainActivity> second = open(launcher());

        assertTrue(contentHidden(second.get()));
        assertLockScreenStarted();
    }

    @Test
    public void afterAProcessDeathAShortTripDoesNotAskAgain() {
        final Bundle state = leaveAndDie(Duration.ofMinutes(2));

        final ActivityController<MainActivity> restored = restore(state);

        assertFalse(contentHidden(restored.get()));
        assertNull(shadowOf(app).getNextStartedActivity());
    }

    @Test
    public void afterAProcessDeathALongTripAsksAgain() {
        final Bundle state = leaveAndDie(Duration.ofMinutes(6));

        final ActivityController<MainActivity> restored = restore(state);

        assertTrue(contentHidden(restored.get()));
        assertLockScreenStarted();
    }

    @Test
    public void aWaitingShareSurvivesAProcessDeathAndStillWaits() {
        final ActivityController<MainActivity> main = unlocked();
        leave(main);
        later(Duration.ofMinutes(6));
        main.newIntent(share());
        main.restart().resume();
        assertLockScreenStarted();
        final Bundle state = new Bundle();
        main.pause().stop().saveInstanceState(state).destroy();
        lock.forgetProcess();

        final ActivityController<MainActivity> restored = restore(state);
        assertEquals(R.id.localFragment, selectedTab(restored.get()));
        unlockThroughLockScreen(restored);

        assertEquals(R.id.discoverFragment, selectedTab(restored.get()));
    }

    @Test
    public void aRemovedScreenLockTurnsTheLockOffAndSaysSo() {
        shadowOf(app.getSystemService(KeyguardManager.class)).setIsDeviceSecure(false);

        final ActivityController<MainActivity> main = open(launcher());
        ShadowLooper.idleMainLooper();

        assertFalse(contentHidden(main.get()));
        assertNull(shadowOf(app).getNextStartedActivity());
        assertFalse(services.settings().appLock());
        final Dialog notice = ShadowDialog.getLatestDialog();
        assertNotNull(notice);
        assertEquals(app.getString(R.string.lock_lost_title),
                ((TextView) notice.findViewById(androidx.appcompat.R.id.alertTitle)).getText().toString());
        assertFalse(services.settings().appLockLost());
    }

    /** Ein Dialog auf der gemerkten Activity ließe die App abstürzen: Das Angebot wartet, bis entsperrt ist. */
    @Test
    public void aFoundUpdateWaitsForTheUnlock() throws Exception {
        try (FakeServer server = new FakeServer()) {
            server.on("/latest", FakeServer.Reply.ok("{\"tag_name\":\"v9.0.0\",\"assets\":[{\"name\":\"GitMax.apk\","
                    + "\"browser_download_url\":\"" + server.url() + "/apk\",\"size\":1}]}"));
            useUpdatesFrom(server);

            final ActivityController<MainActivity> main = open(launcher());
            assertLockScreenStarted();
            main.pause();
            final ActivityController<LockActivity> screen = build(LockActivity.class, lockScreen()).setup();
            main.stop().saveInstanceState(new Bundle());
            Screens.await(() -> services.updates().found().isPresent());
            // Das Ergebnis steht; bis zur Übergabe an den Hauptthread fehlen nur noch wenige Anweisungen.
            Thread.sleep(200L);
            ShadowLooper.idleMainLooper();
            assertNull(ShadowDialog.getLatestDialog());

            prompts.succeed();
            screen.pause();
            main.restart().resume();
            screen.stop().destroy();

            Screens.await(() -> ShadowDialog.getLatestDialog() != null && ShadowDialog.getLatestDialog().isShowing());
        }
    }

    private ActivityController<MainActivity> open(
            final Intent intent
    ) {
        return build(MainActivity.class, intent).setup();
    }

    private ActivityController<MainActivity> unlocked() {
        final ActivityController<MainActivity> main = open(launcher());
        unlockThroughLockScreen(main);
        return main;
    }

    /** Legt den echten Sperrbildschirm darüber, entsperrt und kehrt zurück. */
    private void unlockThroughLockScreen(
            final ActivityController<MainActivity> main
    ) {
        assertLockScreenStarted();
        main.pause();
        final ActivityController<LockActivity> screen = build(LockActivity.class, lockScreen()).setup();
        main.stop().saveInstanceState(new Bundle());
        prompts.succeed();
        assertTrue(screen.get().isFinishing());
        screen.pause();
        main.restart().resume();
        screen.stop().destroy();
        ShadowLooper.idleMainLooper();
    }

    private static void leave(
            final ActivityController<MainActivity> main
    ) {
        main.pause().stop();
    }

    private Bundle leaveAndDie(
            final Duration away
    ) {
        final ActivityController<MainActivity> main = unlocked();
        final Bundle state = new Bundle();
        main.pause().stop().saveInstanceState(state).destroy();
        lock.forgetProcess();
        later(away);
        return state;
    }

    private ActivityController<MainActivity> restore(
            final Bundle state
    ) {
        return build(MainActivity.class, new Intent(Intent.ACTION_MAIN))
                .create(state).start().postCreate(state).resume().visible();
    }

    private static void later(
            final Duration duration
    ) {
        ShadowSystemClock.advanceBy(duration);
    }

    private void assertLockScreenStarted() {
        final Intent next = shadowOf(app).getNextStartedActivity();
        assertNotNull("lock screen", next);
        assertEquals(LockActivity.class.getName(), next.getComponent().getClassName());
        while (shadowOf(app).getNextStartedActivity() != null) {
            // Mehrfach verlangt ist derselbe Sperrbildschirm (launchMode singleTop).
        }
    }

    private Intent lockScreen() {
        return new Intent(app, LockActivity.class);
    }

    private Intent launcher() {
        return new Intent(app, MainActivity.class).setAction(Intent.ACTION_MAIN);
    }

    private Intent share() {
        return new Intent(app, MainActivity.class).setAction(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, SHARED);
    }

    private static boolean contentHidden(
            final Activity activity
    ) {
        return activity.findViewById(android.R.id.content).getVisibility() != View.VISIBLE;
    }

    /** Sichtbare Fenster der App außer dem der Activity selbst. */
    private static long visibleWindows(
            final Activity activity
    ) {
        return WindowInspector.getGlobalWindowViews().stream()
                .filter(window -> window != activity.getWindow().getDecorView() && window.getVisibility() == View.VISIBLE)
                .count();
    }

    private static boolean visible(
            final Dialog dialog
    ) {
        return dialog.getWindow().getDecorView().getVisibility() == View.VISIBLE;
    }

    private static int selectedTab(
            final MainActivity activity
    ) {
        return ((NavigationBarView) activity.findViewById(R.id.navigation)).getSelectedItemId();
    }

    private int operations() {
        ShadowLooper.idleMainLooper();
        final var entries = services.operations().entries().getValue();
        return entries == null ? 0 : entries.size();
    }

    /** „Alle aktualisieren“ nimmt nur Repos mit Upstream: ein Remote mit einem Commit und ein Klon davon. */
    private void addRepoWithUpstream() throws Exception {
        final File workspace = folder.newFolder("arbeit");
        services.workspace().addRoot(workspace);
        final File remote = new File(folder.getRoot(), "alpha.git");
        org.eclipse.jgit.api.Git.init().setBare(true).setInitialBranch("main").setDirectory(remote).call().close();
        final File seed = new File(folder.getRoot(), "alpha-seed");
        try (org.eclipse.jgit.api.Git git = org.eclipse.jgit.api.Git.init().setInitialBranch("main").setDirectory(seed).call()) {
            Files.write(new File(seed, "datei.txt").toPath(), "x\n".getBytes(StandardCharsets.UTF_8));
            git.add().addFilepattern("datei.txt").call();
            git.commit().setMessage("Start").setAuthor("T", "t@example.invalid").setCommitter("T", "t@example.invalid").call();
            git.push().setRemote(remote.getAbsolutePath()).add("main").call();
        }
        org.eclipse.jgit.api.Git.cloneRepository().setURI(remote.getAbsolutePath())
                .setDirectory(new File(workspace, "alpha")).call().close();
    }

    private void useUpdatesFrom(
            final FakeServer server
    ) {
        final ApkInspector inspector = new ApkInspector() {
            @Override
            public Optional<Apk> installed() {
                return Optional.of(new Apk(app.getPackageName(), 2L, Set.of("c0ffee")));
            }

            @Override
            public Optional<Apk> read(
                    final File file
            ) {
                return Optional.empty();
            }
        };
        services.replaceUpdates(new UpdateService(new GithubReleases(server.url() + "/latest"),
                new ApkDownload(url -> url.getHost().equals("127.0.0.1")), inspector, services.settings(), "0.2.0", "c0ffee",
                new File(app.getCacheDir(), "updates"), System::currentTimeMillis));
    }
}
