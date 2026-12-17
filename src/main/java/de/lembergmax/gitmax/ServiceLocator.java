package de.lembergmax.gitmax;

import android.app.KeyguardManager;
import android.content.Context;
import android.os.Environment;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.VisibleForTesting;

import de.lembergmax.gitmax.crash.CrashRecorder;
import de.lembergmax.gitmax.crash.CrashReportStore;
import de.lembergmax.gitmax.domain.RemoteUrl;
import de.lembergmax.gitmax.domain.model.AccountEndpoint;
import de.lembergmax.gitmax.domain.model.LocalRepo;
import de.lembergmax.gitmax.download.AssetDownload;
import de.lembergmax.gitmax.download.MediaStoreDownloads;
import de.lembergmax.gitmax.download.ReleaseDownloadService;
import de.lembergmax.gitmax.download.ReleaseDownloads;
import de.lembergmax.gitmax.git.AccountCredentials;
import de.lembergmax.gitmax.git.GitAdvanced;
import de.lembergmax.gitmax.git.GitEngine;
import de.lembergmax.gitmax.git.JgitAdvanced;
import de.lembergmax.gitmax.git.JgitEngine;
import de.lembergmax.gitmax.git.PartialClone;
import de.lembergmax.gitmax.git.RepoStatusReader;
import de.lembergmax.gitmax.git.signing.CommitSigning;
import de.lembergmax.gitmax.git.signing.StoredSigningKeys;
import de.lembergmax.gitmax.git.ssh.KnownHostsStore;
import de.lembergmax.gitmax.git.ssh.SshKeyStore;
import de.lembergmax.gitmax.git.ssh.SshTransports;
import de.lembergmax.gitmax.ops.OperationHistory;
import de.lembergmax.gitmax.ops.AndroidNetworkPolicy;
import de.lembergmax.gitmax.ops.BackgroundFetch;
import de.lembergmax.gitmax.ops.CiAlerts;
import de.lembergmax.gitmax.provider.ForgeClient;
import de.lembergmax.gitmax.provider.GithubReleases;
import de.lembergmax.gitmax.provider.ReleaseClient;
import de.lembergmax.gitmax.update.AndroidApkInspector;
import de.lembergmax.gitmax.update.ApkDownload;
import de.lembergmax.gitmax.update.UpdateService;
import de.lembergmax.gitmax.ops.OperationQueue;
import de.lembergmax.gitmax.ops.OperationRepository;
import de.lembergmax.gitmax.provider.ProviderClients;
import de.lembergmax.gitmax.repository.AccountRepository;
import de.lembergmax.gitmax.repository.AutoBackup;
import de.lembergmax.gitmax.repository.CiRepository;
import de.lembergmax.gitmax.repository.ForgeRepository;
import de.lembergmax.gitmax.repository.IdentityResolver;
import de.lembergmax.gitmax.repository.LocalRepoRepository;
import de.lembergmax.gitmax.repository.ReleaseRepository;
import de.lembergmax.gitmax.repository.RemoteRepoRepository;
import de.lembergmax.gitmax.repository.RepoRemover;
import de.lembergmax.gitmax.repository.RepoCreator;
import de.lembergmax.gitmax.repository.SettingsTransfer;
import de.lembergmax.gitmax.storage.JsonFileStore;
import de.lembergmax.gitmax.storage.KeystoreSecretCipher;
import de.lembergmax.gitmax.storage.PersistentCloneJournal;
import de.lembergmax.gitmax.storage.RepoScanner;
import de.lembergmax.gitmax.storage.RepoSettingsStore;
import de.lembergmax.gitmax.storage.SecretVault;
import de.lembergmax.gitmax.storage.SettingsBackupFile;
import de.lembergmax.gitmax.storage.AppSettings;
import de.lembergmax.gitmax.storage.SharedPreferencesKeyValueStore;
import de.lembergmax.gitmax.storage.StoragePermission;
import de.lembergmax.gitmax.storage.WorkspaceStore;
import de.lembergmax.gitmax.ui.lock.AppLock;
import de.lembergmax.gitmax.ui.lock.BiometricUnlockPrompts;
import de.lembergmax.gitmax.widget.WidgetUpdater;

import java.io.File;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Hält die gemeinsam genutzten Bausteine der App und reicht sie über den Konstruktor weiter. Bewusst
 * kein DI-Framework: ein paar Objekte, einmal beim Start gebaut.
 */
public final class ServiceLocator {

    private static final String STATE_FILE = "gitmax_state";
    private static final String SECRETS_FILE = "gitmax_secrets";
    private static final String CACHE_DIRECTORY = "cache";
    private static final String SSH_HOME = "ssh-home";
    private static final String UPDATE_DIRECTORY = "updates";
    /** Unter diesem Punkt hängt Android auch Wechselspeicher ein. */
    private static final String STORAGE_MOUNT = "/storage";

    private final ExecutorService io;
    private AccountRepository accounts;
    private RemoteRepoRepository remoteRepos;
    private final WorkspaceStore workspace;
    private final LocalRepoRepository localRepos;
    private final PersistentCloneJournal cloneJournal;
    private final GitEngine engine;
    private final GitAdvanced advanced;
    private final OperationRepository operations;
    private final BackgroundFetch backgroundFetch;
    private final WidgetUpdater widgets;
    private final CiAlerts ciAlerts;
    private ForgeRepository forge;
    private UpdateService updates;
    private ReleaseRepository releases;
    private ReleaseDownloads releaseDownloads;
    private final RepoSettingsStore repoSettings;
    private final AppSettings settings;
    private final SettingsTransfer settingsTransfer;
    private final AutoBackup autoBackup;
    private final RepoCreator repoCreator;
    private final RepoRemover repoRemover;
    private SshKeyStore sshKeys;
    private final KnownHostsStore knownHosts;
    private final IdentityResolver identities;
    private final CrashReportStore crashReports;
    private final AppLock appLock;

    ServiceLocator(
            @NonNull final Context context,
            @NonNull final CrashRecorder crashes
    ) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(crashes, "crashes");
        final Context app = context.getApplicationContext();
        this.crashReports = crashes.reports();
        this.io = Executors.newFixedThreadPool(3, WorkerThreads.named("gitmax-io", crashes::recordBackground));
        final SecretVault vault = new SecretVault(
                new SharedPreferencesKeyValueStore(app, SECRETS_FILE),
                new KeystoreSecretCipher()
        );
        this.accounts = new AccountRepository(
                new SharedPreferencesKeyValueStore(app, STATE_FILE),
                vault,
                ProviderClients::forProvider,
                () -> UUID.randomUUID().toString()
        );
        this.remoteRepos = new RemoteRepoRepository(
                new JsonFileStore(new File(app.getFilesDir(), CACHE_DIRECTORY)),
                accounts,
                ProviderClients::forProvider,
                System::currentTimeMillis
        );
        this.workspace = new WorkspaceStore(new SharedPreferencesKeyValueStore(app, STATE_FILE));
        this.localRepos = new LocalRepoRepository(workspace, new RepoStatusReader());

        this.cloneJournal = new PersistentCloneJournal(new SharedPreferencesKeyValueStore(app, STATE_FILE));
        this.repoSettings = new RepoSettingsStore(new SharedPreferencesKeyValueStore(app, STATE_FILE));
        this.settings = new AppSettings(new SharedPreferencesKeyValueStore(app, STATE_FILE));
        this.appLock = new AppLock(settings, app.getSystemService(KeyguardManager.class)::isDeviceSecure,
                SystemClock::elapsedRealtime, new BiometricUnlockPrompts());
        this.identities = new IdentityResolver(accounts, repoSettings);
        this.settingsTransfer = new SettingsTransfer(settings, workspace, accounts, repoSettings,
                roots -> RepoScanner.scan(roots, () -> false).stream().map(LocalRepo::directory).toList(),
                List.of(StoragePermission.primaryStorageRoot(), new File(STORAGE_MOUNT)), System::currentTimeMillis);
        this.autoBackup = new AutoBackup(
                new SettingsBackupFile(new File(StoragePermission.primaryStorageRoot(), Environment.DIRECTORY_DOCUMENTS)),
                settingsTransfer, settings, new SharedPreferencesKeyValueStore(app, STATE_FILE),
                StoragePermission::isGranted, () -> UUID.randomUUID().toString(), System::currentTimeMillis);
        this.repoCreator = new RepoCreator(accounts, ProviderClients::forProvider);
        this.repoRemover = new RepoRemover(workspace, repoSettings);
        this.sshKeys = new SshKeyStore(new SharedPreferencesKeyValueStore(app, STATE_FILE), vault,
                System::currentTimeMillis, () -> UUID.randomUUID().toString());
        CommitSigning.install(new StoredSigningKeys(settings, sshKeys));
        this.knownHosts = new KnownHostsStore(new SharedPreferencesKeyValueStore(app, STATE_FILE), System::currentTimeMillis);
        final SshTransports transports = new SshTransports(new File(app.getFilesDir(), SSH_HOME), sshKeys, knownHosts);
        this.engine = new JgitEngine(new AccountCredentials(accounts), JgitEngine::isSharedStoragePath, cloneJournal,
                identities::resolve, RemoteUrl::toCanonicalUrl, transports);
        this.advanced = new JgitAdvanced(identities::resolve);
        // Ein Klon, dazu zwei andere Vorgänge: so viele Threads braucht die Warteschlange gleichzeitig.
        final ExecutorService workers = Executors.newFixedThreadPool(
                OperationQueue.MAX_CLONES + OperationQueue.MAX_OTHERS,
                WorkerThreads.named("gitmax-git", crashes::recordBackground));
        final OperationQueue queue = new OperationQueue(
                engine,
                workers,
                System::currentTimeMillis,
                new OperationHistory(new SharedPreferencesKeyValueStore(app, STATE_FILE)),
                new AndroidNetworkPolicy(app, settings)
        );
        this.operations = new OperationRepository(app, queue, cloneJournal, io);
        this.widgets = new WidgetUpdater(app, workspace, localRepos, queue,
                Executors.newSingleThreadExecutor(WorkerThreads.named("gitmax-widget", crashes::recordBackground)),
                settings::appLock);
        queue.addListener(widgets::onOperations);
        this.forge = new ForgeRepository(accounts, remoteRepos, localRepos, ForgeClient::forProvider);
        this.backgroundFetch = new BackgroundFetch(localRepos, repoSettings, engine, advanced, queue,
                new SharedPreferencesKeyValueStore(app, STATE_FILE));
        this.ciAlerts = new CiAlerts(localRepos, repoSettings, this::ci, System::currentTimeMillis);
        this.updates = new UpdateService(new GithubReleases(GithubReleases.LATEST), new ApkDownload(ApkDownload.GITHUB_ONLY),
                new AndroidApkInspector(app), settings, BuildConfig.VERSION_NAME, UpdateService.RELEASE_CERTIFICATE,
                new File(app.getCacheDir(), UPDATE_DIRECTORY), System::currentTimeMillis);
        this.releases = new ReleaseRepository(accounts, ReleaseClient::forProvider,
                type -> AccountEndpoint.fromHostInput(type, null).orElseThrow());
        this.releaseDownloads = new ReleaseDownloads(new AssetDownload(),
                new MediaStoreDownloads(app.getContentResolver(), new SharedPreferencesKeyValueStore(app, STATE_FILE)),
                new AndroidNetworkPolicy(app, settings),
                Executors.newSingleThreadExecutor(WorkerThreads.named("gitmax-download", crashes::recordBackground)),
                Executors.newSingleThreadExecutor(WorkerThreads.named("gitmax-download-close", crashes::recordBackground)),
                () -> ReleaseDownloadService.start(app));
    }

    /**
     * Räumt auf, was ein Prozess-Tod mitten im Klon hinterlassen hat: Fortsetzbare Klone bleiben als pausiert liegen, alle
     * anderen halben Ordner werden gelöscht. Blockiert; gehört auf einen Hintergrund-Thread und vor den ersten neuen Vorgang.
     */
    void cleanUpInterruptedClones() {
        cloneJournal.cleanUpInterrupted(PartialClone::isResumable);
    }

    /** Der {@code ServiceLocator} der laufenden App. */
    @NonNull
    public static ServiceLocator from(
            @NonNull final Context context
    ) {
        return ((GitMaxApplication) context.getApplicationContext()).services();
    }

    /** Hintergrund-Threads für blockierende Arbeit (Netzwerk, Dateien, Git). */
    @NonNull
    public ExecutorService io() {
        return io;
    }

    @NonNull
    public synchronized AccountRepository accounts() {
        return accounts;
    }

    /**
     * Ersetzt die Konten der Bildschirme in Tests: Sie verschlüsseln dann ohne den Android-Keystore. Git-Engine und Anbieter-Listen
     * behalten die ursprüngliche Instanz.
     */
    @VisibleForTesting
    public synchronized void replaceAccounts(
            @NonNull final AccountRepository replacement
    ) {
        accounts = Objects.requireNonNull(replacement, "replacement");
    }

    @NonNull
    public synchronized RemoteRepoRepository remoteRepos() {
        return remoteRepos;
    }

    /** Ersetzt die Repo-Listen der Bildschirme in Tests: Sie lesen dann mit einem Test-Konto von einem Test-Server. */
    @VisibleForTesting
    public synchronized void replaceRemoteRepos(
            @NonNull final RemoteRepoRepository replacement
    ) {
        remoteRepos = Objects.requireNonNull(replacement, "replacement");
    }

    @NonNull
    public WorkspaceStore workspace() {
        return workspace;
    }

    @NonNull
    public LocalRepoRepository localRepos() {
        return localRepos;
    }

    /** Die Git-Engine für kurze, direkte Aufrufe (Status, Stagen, Commit); lange Vorgänge gehen über {@link #operations()}. */
    @NonNull
    public GitEngine engine() {
        return engine;
    }

    /** Verlauf, Diff, Branches, Stash, Tags und Remotes. */
    @NonNull
    public GitAdvanced advanced() {
        return advanced;
    }

    /** Klonen, Aktualisieren, Abrufen und Pushen als Vorgänge mit Warteschlange. */
    @NonNull
    public OperationRepository operations() {
        return operations;
    }

    /** Pull-/Merge-Requests und Issues bei den Anbietern. */
    @NonNull
    public synchronized ForgeRepository forge() {
        return forge;
    }

    /** Ersetzt die Anbindung in Tests: Sie nutzt dann ein Test-Konto statt des Android-Keystores. */
    @VisibleForTesting
    public synchronized void replaceForge(
            @NonNull final ForgeRepository replacement
    ) {
        forge = Objects.requireNonNull(replacement, "replacement");
    }

    /** CI-Läufe, Jobs und Protokolle bei den Anbietern; nutzt dieselben Konten wie {@link #forge()}. */
    @NonNull
    public CiRepository ci() {
        return new CiRepository(forge());
    }

    /** Die Meldungen über rote CI-Läufe. */
    @NonNull
    public CiAlerts ciAlerts() {
        return ciAlerts;
    }

    /** Releases der Repos bei den Anbietern. */
    @NonNull
    public synchronized ReleaseRepository releases() {
        return releases;
    }

    /** Ersetzt die Anbindung in Tests: Sie nutzt dann ein Test-Konto und einen Test-Server. */
    @VisibleForTesting
    public synchronized void replaceReleases(
            @NonNull final ReleaseRepository replacement
    ) {
        releases = Objects.requireNonNull(replacement, "replacement");
    }

    /** Die laufenden Downloads aus Releases. */
    @NonNull
    public synchronized ReleaseDownloads releaseDownloads() {
        return releaseDownloads;
    }

    /** Ersetzt die Downloads in Tests: Sie speichern dann in einen Ordner statt in den MediaStore. */
    @VisibleForTesting
    public synchronized void replaceReleaseDownloads(
            @NonNull final ReleaseDownloads replacement
    ) {
        releaseDownloads = Objects.requireNonNull(replacement, "replacement");
    }

    /** Sucht, lädt und prüft neue Versionen der App. */
    @NonNull
    public synchronized UpdateService updates() {
        return updates;
    }

    /** Ersetzt die Update-Suche in Tests: Sie fragt dann einen Test-Server statt GitHub. */
    @VisibleForTesting
    public synchronized void replaceUpdates(
            @NonNull final UpdateService replacement
    ) {
        updates = Objects.requireNonNull(replacement, "replacement");
    }

    /** Ein Durchgang „Abruf im Hintergrund“. */
    @NonNull
    public BackgroundFetch backgroundFetch() {
        return backgroundFetch;
    }

    /** Hält das Widget auf dem Startbildschirm aktuell. */
    @NonNull
    public WidgetUpdater widgets() {
        return widgets;
    }

    /** Bestimmt die Commit-Identität je Repo. */
    @NonNull
    public IdentityResolver identities() {
        return identities;
    }

    /** Legt neue Repos an (Anbieter, lokaler Ordner, erster Push). */
    @NonNull
    public RepoCreator repoCreator() {
        return repoCreator;
    }

    /** Löscht Repos vom Gerät. */
    @NonNull
    public RepoRemover repoRemover() {
        return repoRemover;
    }

    /** Die SSH-Schlüssel der App. */
    @NonNull
    public synchronized SshKeyStore sshKeys() {
        return sshKeys;
    }

    /**
     * Ersetzt die SSH-Schlüssel der Bildschirme in Tests: Sie verschlüsseln dann ohne den Android-Keystore. Verbindungen und
     * Signaturen behalten die ursprüngliche Instanz.
     */
    @VisibleForTesting
    public synchronized void replaceSshKeys(
            @NonNull final SshKeyStore replacement
    ) {
        sshKeys = Objects.requireNonNull(replacement, "replacement");
    }

    /** Die SSH-Server, denen die App vertraut. */
    @NonNull
    public KnownHostsStore knownHosts() {
        return knownHosts;
    }

    /** Einstellungen je Repo (Update-Strategie, gewählte Identität). */
    @NonNull
    public RepoSettingsStore repoSettings() {
        return repoSettings;
    }

    /** Darstellung und Netzwerk der App. */
    @NonNull
    public AppSettings settings() {
        return settings;
    }

    @NonNull
    public SettingsTransfer settingsTransfer() {
        return settingsTransfer;
    }

    @NonNull
    public AutoBackup autoBackup() {
        return autoBackup;
    }

    /** Die App-Sperre per Fingerabdruck oder Bildschirmsperre. */
    @NonNull
    public AppLock appLock() {
        return appLock;
    }

    /** Das letzte Absturzprotokoll. */
    @NonNull
    public CrashReportStore crashReports() {
        return crashReports;
    }
}
