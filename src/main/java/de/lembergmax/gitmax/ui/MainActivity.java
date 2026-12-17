package de.lembergmax.gitmax.ui;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.splashscreen.SplashScreen;
import androidx.fragment.app.Fragment;
import androidx.navigation.NavController;
import androidx.navigation.NavOptions;
import androidx.navigation.fragment.NavHostFragment;
import androidx.navigation.ui.NavigationUI;

import com.google.android.material.navigation.NavigationBarView;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.ui.backup.Backups;
import de.lembergmax.gitmax.domain.RemoteUrl;
import de.lembergmax.gitmax.domain.ShareTarget;
import de.lembergmax.gitmax.ui.ci.CiLink;
import de.lembergmax.gitmax.ui.common.Appearance;
import de.lembergmax.gitmax.ui.common.Tabs;
import de.lembergmax.gitmax.ui.crash.CrashHintDialogFragment;
import de.lembergmax.gitmax.ui.discover.DiscoverFragment;
import de.lembergmax.gitmax.ui.local.LocalFragment;
import de.lembergmax.gitmax.ui.lock.AppLock;
import de.lembergmax.gitmax.ui.lock.LockGate;
import de.lembergmax.gitmax.ui.repo.RepoDetailFragment;
import de.lembergmax.gitmax.ui.sync.SyncDialogFragment;
import de.lembergmax.gitmax.ui.update.UpdateDialogFragment;

import java.io.File;
import java.util.List;
import java.util.Optional;

/**
 * Die Activity mit dem Inhalt der App: hält die Navigationsleiste (kompakt unten, breit als Rail) und den
 * Navigationsbereich für die Fragmente. Jeder Einstieg von außen führt hierher; solange die App-Sperre greift
 * ({@link LockGate}), wartet er.
 */
public final class MainActivity extends AppCompatActivity {

    private static final String STATE_ENTRY = "pending_entry";
    /** Mehr geteilten Text nimmt {@link ShareTarget} ohnehin nicht an; der gemerkte Zustand bleibt so klein. */
    private static final int MAX_KEPT_TEXT = 4096;

    private AppLock lock;
    private LockGate gate;
    /** Was von außen kam (Teilen, Kurzbefehl, Meldung) und noch nicht ausgeführt ist. */
    @Nullable
    private Intent pendingEntry;
    private boolean updateFound;

    @Override
    protected void onCreate(
            @Nullable final Bundle savedInstanceState
    ) {
        SplashScreen.installSplashScreen(this);
        lock = ServiceLocator.from(this).appLock();
        // Vor onStart, das die Sperre auswertet.
        if (savedInstanceState == null) {
            lock.startFresh();
        } else {
            lock.restore(savedInstanceState);
        }
        Appearance.applySystemColors(this, ServiceLocator.from(this).settings());
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_main);

        final NavController navController = findNavController();
        final NavigationBarView navigation = findViewById(R.id.navigation);
        NavigationUI.setupWithNavController(navigation, navController);
        // Unterseiten (Konto verbinden, Detail …) haben einen Zurück-Pfeil und brauchen die Leiste nicht.
        navController.addOnDestinationChangedListener((controller, destination, arguments) ->
                navigation.setVisibility(isTopLevel(destination.getId()) ? View.VISIBLE : View.GONE));
        gate = new LockGate(this, lock);
        getSupportFragmentManager().setFragmentResultListener(SyncDialogFragment.RESULT_KEY, this, (key, result) -> {
            // Nur der Dialog aus dem Widget meldet sich hier; die Bildschirme zeigen ihre Dialoge in eigenen Managern.
            final int started = result.getInt(SyncDialogFragment.RESULT_STARTED);
            if (started > 0) {
                Toast.makeText(this, getString(R.string.clone_started, started), Toast.LENGTH_LONG).show();
            }
        });
        if (savedInstanceState == null) {
            keepEntry(getIntent());
            searchForUpdate();
        } else {
            pendingEntry = savedInstanceState.getParcelable(STATE_ENTRY, Intent.class);
        }
        gate.cover();
        // Auch bei gemerktem Zustand: Android kann die Activity nach einem Absturz mit ihm wiederherstellen.
        announceCrash();
    }

    @Override
    protected void onStart() {
        super.onStart();
        // Nach dem Start der Fragmente: Ihre Dialoge sind jetzt offen.
        gate.cover();
    }

    @Override
    protected void onPostResume() {
        super.onPostResume();
        if (gate.enter()) {
            openPendingEntry();
            offerUpdate();
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        gate.leave();
        if (!isChangingConfigurations()) {
            Backups.saveInBackground(this);
        }
    }

    @Override
    public void onWindowFocusChanged(
            final boolean hasFocus
    ) {
        super.onWindowFocusChanged(hasFocus);
        gate.onWindowFocusChanged();
    }

    @Override
    protected void onSaveInstanceState(
            @NonNull final Bundle outState
    ) {
        super.onSaveInstanceState(outState);
        lock.save(outState);
        if (pendingEntry != null) {
            outState.putParcelable(STATE_ENTRY, compact(pendingEntry));
        }
    }

    @Override
    protected void onNewIntent(
            @NonNull final Intent intent
    ) {
        super.onNewIntent(intent);
        setIntent(intent);
        // Ausgeführt wird erst in onPostResume, das immer folgt: Vorher steht nicht fest, ob gesperrt ist.
        keepEntry(intent);
    }

    /** Merkt einen Auftrag von außen; ein bloßer Start über das Symbol verdrängt keinen wartenden. */
    private void keepEntry(
            @Nullable final Intent intent
    ) {
        if (intent != null && intent.getAction() != null && !Intent.ACTION_MAIN.equals(intent.getAction())) {
            pendingEntry = intent;
        }
    }

    private void openPendingEntry() {
        final Intent entry = pendingEntry;
        if (entry != null) {
            pendingEntry = null;
            handleShare(entry);
            handleShortcut(entry);
            handleCiRun(entry);
        }
    }

    /** Nur, was zum Ausführen nötig ist: Fremde Apps können beliebig große Anhänge mitschicken. */
    private static Intent compact(
            @NonNull final Intent entry
    ) {
        final Intent compact = new Intent(entry.getAction()).setType(entry.getType());
        final CharSequence text = entry.getCharSequenceExtra(Intent.EXTRA_TEXT);
        if (text != null) {
            compact.putExtra(Intent.EXTRA_TEXT, text.subSequence(0, Math.min(text.length(), MAX_KEPT_TEXT)).toString());
        }
        final String repo = entry.getStringExtra(ShortcutActions.EXTRA_REPO);
        if (repo != null && repo.length() <= MAX_KEPT_TEXT) {
            compact.putExtra(ShortcutActions.EXTRA_REPO, repo);
        }
        CiLink.copy(entry, compact);
        return compact;
    }

    /** Sagt einmal je Absturz, dass GitMax zuletzt unerwartet beendet wurde. */
    private void announceCrash() {
        if (ServiceLocator.from(this).crashReports().claimAnnouncement()) {
            CrashHintDialogFragment.show(getSupportFragmentManager());
        }
    }

    /** Sucht höchstens einmal am Tag nach einer neuen Version und bietet sie an. */
    private void searchForUpdate() {
        final ServiceLocator services = ServiceLocator.from(this);
        services.io().execute(() -> services.updates().searchOnStart().ifPresent(release -> runOnUiThread(() -> {
            updateFound = true;
            offerUpdate();
        })));
    }

    /**
     * Bietet eine gefundene Version an, sobald die Activity einen Dialog zeigen kann: Unter dem Sperrbildschirm ist ihr Zustand
     * schon gemerkt, ein Dialog ließe die App dort abstürzen.
     */
    private void offerUpdate() {
        if (updateFound && !isFinishing() && !isDestroyed() && !getSupportFragmentManager().isStateSaved() && !lock.isLocked()) {
            updateFound = false;
            UpdateDialogFragment.show(getSupportFragmentManager(), true);
        }
    }

    /**
     * Setzt einen Kurzbefehl, eine angetippte Meldung oder einen Tipp im Widget um: Bildschirm öffnen, „Alle aktualisieren“,
     * filtern oder ein Repo bzw. seinen Sync-Dialog zeigen.
     */
    private void handleShortcut(
            @Nullable final Intent intent
    ) {
        final String action = intent == null ? null : intent.getAction();
        if (action == null) {
            return;
        }
        final int tab;
        switch (action) {
            case ShortcutActions.UPDATE_ALL:
            case ShortcutActions.SHOW_BEHIND:
                tab = R.id.localFragment;
                break;
            case ShortcutActions.OPEN_DISCOVER:
                tab = R.id.discoverFragment;
                break;
            case ShortcutActions.OPEN_ACTIVITY:
                tab = R.id.activityFragment;
                break;
            case ShortcutActions.OPEN_REPO:
            case ShortcutActions.SYNC_REPO:
                openRepoFromOutside(intent, action.equals(ShortcutActions.SYNC_REPO));
                return;
            default:
                return;
        }
        // Der Auftrag ist gelesen; eine Drehung oder ein Neustart der Activity soll ihn nicht wiederholen.
        intent.setAction(Intent.ACTION_MAIN);
        Tabs.open(this, tab);
        if (tab == R.id.localFragment) {
            final Fragment host = getSupportFragmentManager().findFragmentById(R.id.nav_host);
            if (host != null) {
                // Das Ergebnis bleibt im Fragment-Manager liegen, bis „Lokal“ darauf wartet (auch bei kaltem Start).
                final String request = action.equals(ShortcutActions.SHOW_BEHIND)
                        ? LocalFragment.RESULT_SHOW_BEHIND : LocalFragment.RESULT_UPDATE_ALL;
                host.getChildFragmentManager().setFragmentResult(request, new Bundle());
            }
        }
    }

    /**
     * Öffnet ein Repo oder seinen Sync-Dialog (Widget). Der Pfad kommt von außen: Er gilt nur, wenn er genau ein Repo der
     * Arbeitsordner nennt, sonst geschieht nichts weiter.
     */
    private void openRepoFromOutside(
            @NonNull final Intent intent,
            final boolean sync
    ) {
        final String path = intent.getStringExtra(ShortcutActions.EXTRA_REPO);
        // Der Auftrag ist gelesen; eine Drehung oder ein Neustart der Activity soll ihn nicht wiederholen.
        intent.setAction(Intent.ACTION_MAIN);
        Tabs.open(this, R.id.localFragment);
        if (path == null) {
            return;
        }
        final ServiceLocator services = ServiceLocator.from(this);
        services.io().execute(() -> services.localRepos().find(path).ifPresent(repo ->
                runOnUiThread(() -> showRepo(repo.directory(), sync))));
    }

    private void showRepo(
            @NonNull final File directory,
            final boolean sync
    ) {
        // Ist die App inzwischen weg oder wieder gesperrt, gilt der Tipp nicht mehr; Fragmente lassen sich dann auch nicht mehr
        // ändern.
        if (isFinishing() || isDestroyed() || getSupportFragmentManager().isStateSaved() || lock.isLocked()) {
            return;
        }
        if (sync) {
            SyncDialogFragment.show(getSupportFragmentManager(), List.of(directory), true);
            return;
        }
        final NavController navController = findNavController();
        navController.popBackStack(R.id.localFragment, false);
        final Bundle arguments = new Bundle();
        arguments.putString(RepoDetailFragment.ARG_DIRECTORY, directory.getAbsolutePath());
        navController.navigate(R.id.repoDetailFragment, arguments);
    }

    /** Öffnet, was eine angetippte Meldung über rote CI-Läufe nennt: den Lauf oder die Liste, sonst nichts. */
    private void handleCiRun(
            @NonNull final Intent intent
    ) {
        final Optional<CiLink.Destination> destination = CiLink.read(intent);
        if (destination.isEmpty()) {
            return;
        }
        // Der Auftrag ist gelesen; eine Drehung oder ein Neustart der Activity soll ihn nicht wiederholen.
        intent.setAction(Intent.ACTION_MAIN);
        Tabs.open(this, R.id.localFragment);
        findNavController().navigate(destination.get().destination(), destination.get().arguments());
    }

    /** Nimmt geteilten Text entgegen und öffnet „Entdecken“ mit dem Klon-Sheet, wenn er eine brauchbare Adresse enthält. */
    private void handleShare(
            @Nullable final Intent intent
    ) {
        if (intent == null || !Intent.ACTION_SEND.equals(intent.getAction()) || !"text/plain".equals(intent.getType())) {
            return;
        }
        final CharSequence text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
        final Optional<RemoteUrl> url = ShareTarget.extract(text == null ? null : text.toString());
        // Der Auftrag ist gelesen; eine Drehung oder ein Neustart der Activity soll ihn nicht wiederholen.
        intent.setAction(Intent.ACTION_MAIN);
        if (url.isEmpty()) {
            Toast.makeText(this, R.string.share_no_url, Toast.LENGTH_LONG).show();
            return;
        }
        final Bundle arguments = new Bundle();
        arguments.putString(DiscoverFragment.ARG_CLONE_URL, url.get().toHttpsUrl());
        final NavController navController = findNavController();
        // Wie ein Tipp auf die Leiste (Tabs): Was über „Lokal“ liegt, wird als Stand seines Tabs gemerkt, sonst hielte die
        // Leiste „Entdecken“ danach für den Inhalt von „Lokal“. Den gemerkten Stand von „Entdecken“ aber nicht zurückholen:
        // Er überginge die neue Adresse.
        navController.navigate(R.id.discoverFragment, arguments, new NavOptions.Builder()
                .setLaunchSingleTop(true)
                .setPopUpTo(navController.getGraph().getStartDestinationId(), false, true)
                .build());
    }

    private static boolean isTopLevel(
            final int destinationId
    ) {
        return destinationId == R.id.localFragment
                || destinationId == R.id.discoverFragment
                || destinationId == R.id.activityFragment
                || destinationId == R.id.settingsFragment;
    }

    private NavController findNavController() {
        final Fragment host = getSupportFragmentManager().findFragmentById(R.id.nav_host);
        if (!(host instanceof NavHostFragment navHost)) {
            throw new IllegalStateException("Navigation host not found");
        }
        return navHost.getNavController();
    }
}
