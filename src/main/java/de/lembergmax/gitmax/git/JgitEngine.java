package de.lembergmax.gitmax.git;

import android.annotation.SuppressLint;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.lembergmax.gitmax.domain.CloneJournal;
import de.lembergmax.gitmax.domain.GitFailureException;
import de.lembergmax.gitmax.domain.RemoteUrl;
import de.lembergmax.gitmax.domain.model.ChangedFile;
import de.lembergmax.gitmax.domain.model.CheckoutResult;
import de.lembergmax.gitmax.domain.model.CloneRequest;
import de.lembergmax.gitmax.domain.model.CommitRequest;
import de.lembergmax.gitmax.domain.model.DiscardOutcome;
import de.lembergmax.gitmax.domain.model.DiscardUndo;
import de.lembergmax.gitmax.domain.model.GitFailureKind;
import de.lembergmax.gitmax.domain.model.LfsMissing;
import de.lembergmax.gitmax.git.lfs.LfsContent;
import de.lembergmax.gitmax.git.lfs.LfsEndpoint;
import de.lembergmax.gitmax.git.signing.CommitSigning;
import de.lembergmax.gitmax.domain.model.PushRequest;
import de.lembergmax.gitmax.domain.model.RequestCheckout;
import de.lembergmax.gitmax.domain.model.UpdateOutcome;
import de.lembergmax.gitmax.domain.model.UpdateRequest;
import de.lembergmax.gitmax.domain.model.WorkingTree;

import org.eclipse.jgit.api.CloneCommand;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.GitCommand;
import org.eclipse.jgit.api.MergeCommand;
import org.eclipse.jgit.api.MergeResult;
import org.eclipse.jgit.api.PushCommand;
import org.eclipse.jgit.api.RebaseCommand;
import org.eclipse.jgit.api.RebaseResult;
import org.eclipse.jgit.api.ResetCommand;
import org.eclipse.jgit.api.Status;
import org.eclipse.jgit.api.TransportConfigCallback;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.api.errors.TransportException;
import org.eclipse.jgit.dircache.DirCache;
import org.eclipse.jgit.dircache.DirCacheEntry;
import org.eclipse.jgit.lib.BranchConfig;
import org.eclipse.jgit.lib.BranchTrackingStatus;
import org.eclipse.jgit.lib.ConfigConstants;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.lib.ProgressMonitor;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.lib.RepositoryState;
import org.eclipse.jgit.lib.StoredConfig;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.transport.CredentialItem;
import org.eclipse.jgit.transport.CredentialsProvider;
import org.eclipse.jgit.transport.FetchResult;
import org.eclipse.jgit.transport.PushResult;
import org.eclipse.jgit.transport.RefLeaseSpec;
import org.eclipse.jgit.transport.RefSpec;
import org.eclipse.jgit.transport.RemoteRefUpdate;
import org.eclipse.jgit.transport.URIish;
import org.eclipse.jgit.util.FileUtils;

import java.io.File;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * {@link GitEngine} auf Basis von JGit. Läuft ohne Android-Klassen und ist deshalb auf der JVM gegen
 * lokale Remotes testbar.
 */
public final class JgitEngine implements GitEngine {

    // Ein großer Server braucht vor dem ersten Byte oft Minuten, um das Paket zusammenzustellen.
    private static final int TIMEOUT_SECONDS = 300;
    private static final int MAX_CLONE_ATTEMPTS = 3;
    /** Abrufen, Aktualisieren und Pushen: so viele Versuche insgesamt, wenn die Verbindung abreißt. */
    private static final int MAX_NETWORK_ATTEMPTS = 3;
    private static final long RETRY_PAUSE_MS = 5_000L;
    private static final long PAUSE_SLICE_MS = 200L;
    private static final long MIN_FREE_BYTES = 256L * 1024 * 1024;
    private static final int SHORT_ID_LENGTH = 7;
    private static final String DEFAULT_REMOTE = "origin";
    private static final int MAX_SUBMODULE_DEPTH = 5;

    private final GitCredentials credentials;
    private final Predicate<File> sharedStorage;
    private final CloneJournal journal;
    private final Function<RemoteUrl, String> transportUrl;
    private final GitTransports transports;
    private final IdentityConfigurer identity;

    /** Ein Arbeitsschritt, der das Netz braucht und nach einem Netzfehler als Ganzes wiederholt werden darf. */
    private interface NetworkStep<T> {

        T run() throws Exception;
    }

    /**
     * @param credentials   Zugangsdaten je Host
     * @param sharedStorage sagt, ob ein Ordner auf dem Telefonspeicher liegt (dann Symlinks und Dateimodus aus)
     * @param journal       Buch über laufende Klone
     * @param identities    Commit-Identität je Repo; sie landet in der Repo-Konfiguration, damit Merges und
     *                      Rebases nicht den Android-Benutzernamen als Autor tragen
     */
    public JgitEngine(
            @NonNull final GitCredentials credentials,
            @NonNull final Predicate<File> sharedStorage,
            @NonNull final CloneJournal journal,
            @NonNull final IdentitySource identities
    ) {
        this(credentials, sharedStorage, journal, identities, RemoteUrl::toCanonicalUrl);
    }

    /**
     * Wie der andere Konstruktor, aber mit eigener Abbildung der Adresse auf das, was JGit zum Klonen öffnet
     * (Standard: die kanonische Adresse). So lässt sich eine Adresse auf einen Spiegel oder, in Tests, auf ein
     * lokales Bare-Repo umlenken.
     */
    public JgitEngine(
            @NonNull final GitCredentials credentials,
            @NonNull final Predicate<File> sharedStorage,
            @NonNull final CloneJournal journal,
            @NonNull final IdentitySource identities,
            @NonNull final Function<RemoteUrl, String> transportUrl
    ) {
        this(credentials, sharedStorage, journal, identities, transportUrl, GitTransports.NONE);
    }

    /** Alle Bausteine einzeln; die kürzeren Konstruktoren setzen Voreinstellungen. */
    public JgitEngine(
            @NonNull final GitCredentials credentials,
            @NonNull final Predicate<File> sharedStorage,
            @NonNull final CloneJournal journal,
            @NonNull final IdentitySource identities,
            @NonNull final Function<RemoteUrl, String> transportUrl,
            @NonNull final GitTransports transports
    ) {
        this.transports = Objects.requireNonNull(transports, "transports");
        this.credentials = Objects.requireNonNull(credentials, "credentials");
        this.sharedStorage = Objects.requireNonNull(sharedStorage, "sharedStorage");
        this.journal = Objects.requireNonNull(journal, "journal");
        this.identity = new IdentityConfigurer(Objects.requireNonNull(identities, "identities"));
        this.transportUrl = Objects.requireNonNull(transportUrl, "transportUrl");
    }

    /** {@code true} für Pfade im Telefonspeicher ({@code /storage/…} bzw. {@code /sdcard/…}). */
    @SuppressLint("SdCardPath") // Es wird nur das Präfix eines Pfads erkannt, kein Pfad fest eingebaut.
    public static boolean isSharedStoragePath(
            @NonNull final File file
    ) {
        final String path = file.getAbsolutePath();
        return path.startsWith("/storage/") || path.startsWith("/sdcard");
    }

    /* ------------------------------------------------------------------------------------------ */
    /* Klonen                                                                                     */
    /* ------------------------------------------------------------------------------------------ */

    /**
     * Klont in einen leeren Ordner oder setzt einen abgebrochenen Klon dort fort ({@link PartialClone}). Scheitert ein Klon in
     * Teilschritten, nachdem schon etwas geladen war, bleibt alles Geladene liegen und das Journal führt ihn als pausiert; ein
     * Klon, von dem nichts fortsetzbar ist, wird gelöscht.
     */
    @Override
    public void cloneRepository(
            @NonNull final CloneRequest request,
            @NonNull final GitProgress progress
    ) throws GitFailureException {
        final File target = request.target();
        if (!PartialClone.isPartial(target)) {
            requireEmptyTarget(target);
        }
        requireFreeSpace(target);
        journal.begin(request);
        final AtomicBoolean downloadFailed = new AtomicBoolean();
        GitFailureException failure = null;
        boolean completed = false;
        try {
            cloneWithRetries(request, progress, downloadFailed);
            completed = true;
        } catch (final GitFailureException failed) {
            failure = failed;
            throw failed;
        } finally {
            // Auch bei einem Error (zu wenig Speicher) darf kein halber Klon unverzeichnet liegen bleiben.
            if (completed) {
                journal.end(target);
            } else if (PartialClone.isResumable(target) && worthResuming(failure, downloadFailed.get())) {
                journal.pause(target);
            } else {
                removeQuietly(target);
                journal.end(target);
            }
        }
    }

    /**
     * Fortsetzen lohnt sich, wenn das Laden abbrach oder der Grund vorübergehend ist (Netz, Abbruch, Speicher voll). Scheitert
     * dagegen das Auschecken an etwas, das beim nächsten Mal genauso scheitert (verbotener Dateiname), böte „Fortsetzen“ nur
     * einen Knopf, der nie zum Ziel führt; dann wird wie früher aufgeräumt. Ohne Ausnahme (ein Error) ist der Grund unbekannt.
     */
    private static boolean worthResuming(
            @Nullable final GitFailureException failure,
            final boolean downloadFailed
    ) {
        if (downloadFailed || failure == null) {
            return true;
        }
        final GitFailureKind kind = failure.kind();
        return kind == GitFailureKind.NETWORK || kind == GitFailureKind.CANCELLED || kind == GitFailureKind.DISK_FULL;
    }

    /**
     * Der normale Klon in einem Zug lässt sich nicht fortsetzen. Bricht dort nur die Verbindung ab (WLAN-Wechsel, VPN-Neuaufbau,
     * Server-Neustart), beginnt er deshalb von vorn, statt den ganzen Vorgang scheitern zu lassen.
     */
    private void cloneWithRetries(
            final CloneRequest request,
            final GitProgress progress,
            final AtomicBoolean stepwiseFailed
    ) throws GitFailureException {
        for (int attempt = 1; ; attempt++) {
            // Der Klon in Teilschritten wiederholt Pakete selbst; scheitert er trotzdem, würde ein Neubeginn nur Geladenes wegwerfen.
            try {
                doClone(request, progress, stepwiseFailed);
                return;
            } catch (final Exception failure) {
                final GitFailureException mapped = failure instanceof GitFailureException already
                        ? already : GitErrorMapper.map(failure, progress.isCancelled());
                if (mapped.kind() != GitFailureKind.NETWORK || attempt >= MAX_CLONE_ATTEMPTS || progress.isCancelled()
                        || stepwiseFailed.get()) {
                    throw mapped;
                }
                removeQuietly(request.target());
                pause(RETRY_PAUSE_MS * attempt, progress);
            }
        }
    }

    /** Wartet in kurzen Schritten, damit ein Abbruch während der Pause nicht erst nach ihr wirkt (und keinen neuen Versuch startet). */
    private static void pause(
            final long millis,
            final GitProgress progress
    ) throws GitFailureException {
        try {
            for (long waited = 0L; waited < millis; waited += PAUSE_SLICE_MS) {
                if (progress.isCancelled()) {
                    throw new GitFailureException(GitFailureKind.CANCELLED, "Cancelled", null);
                }
                Thread.sleep(Math.min(PAUSE_SLICE_MS, millis - waited));
            }
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new GitFailureException(GitFailureKind.CANCELLED, "Interrupted while waiting to retry", interrupted);
        }
    }

    /**
     * Führt {@code step} aus und wiederholt ihn nach einem Netzfehler (Verbindungsabbruch, Zeitüberschreitung, kurz kein Netz)
     * mit wachsender Pause, höchstens {@value #MAX_NETWORK_ATTEMPTS} Versuche insgesamt. Andere Fehler und ein Abbruch durch den
     * Nutzer gehen sofort durch; ein Abbruch beendet auch die Pause.
     */
    private static <T> T retryingNetworkFailures(
            final GitProgress progress,
            final NetworkStep<T> step
    ) throws GitFailureException {
        for (int attempt = 1; ; attempt++) {
            try {
                return step.run();
            } catch (final Exception failure) {
                final GitFailureException mapped = failure instanceof GitFailureException already
                        ? already : GitErrorMapper.map(failure, progress.isCancelled());
                if (mapped.kind() != GitFailureKind.NETWORK || attempt >= MAX_NETWORK_ATTEMPTS || progress.isCancelled()) {
                    throw mapped;
                }
                pause(RETRY_PAUSE_MS * attempt, progress);
            }
        }
    }

    /**
     * Ohne Platz für Paket und Arbeitsbaum scheitert ein Klon erst nach Stunden; das lässt sich vorher erkennen. Die Engine
     * kennt keinen Android-{@code StorageManager}; eine grobe Untergrenze genügt, die genaue Prüfung bleibt Sache des Dateisystems.
     */
    @SuppressLint("UsableSpace")
    private static void requireFreeSpace(
            final File target
    ) throws GitFailureException {
        File existing = target.getAbsoluteFile();
        while (existing != null && !existing.exists()) {
            existing = existing.getParentFile();
        }
        if (existing != null && existing.getUsableSpace() < MIN_FREE_BYTES) {
            throw new GitFailureException(GitFailureKind.DISK_FULL, "Less than " + MIN_FREE_BYTES / (1024 * 1024)
                    + " MiB free at " + existing.getAbsolutePath(), null);
        }
    }

    private void doClone(
            final CloneRequest request,
            final GitProgress progress,
            final AtomicBoolean stepwiseFailed
    ) throws GitAPIException, IOException, GitFailureException {
        final ProgressAdapter monitor = new ProgressAdapter(progress);
        final CredentialsProvider provider = credentials.forUrl(request.url());
        final TransportConfigCallback callback = transports.forUrl(request.url());
        try (Git git = openClone(request, provider, callback, monitor, stepwiseFailed)) {
            if (sharedStorage.test(request.target())) {
                final StoredConfig config = git.getRepository().getConfig();
                RepoConfigurator.applySharedStorageFlags(config);
                config.save();
            }
            identity.ensure(git.getRepository());
            checkoutHead(git, monitor);
            if (request.submodules()) {
                updateSubmodules(git, provider, callback, monitor, 0);
            }
            PartialClone.clear(request.target());
        }
    }

    /**
     * Bevorzugt der Klon in Teilschritten ({@link BatchedClone}), der große Repos übersteht; kennt der Server keine
     * Filter, läuft der normale Klon in einem Zug.
     */
    private Git openClone(
            final CloneRequest request,
            @Nullable final CredentialsProvider provider,
            @Nullable final TransportConfigCallback callback,
            final ProgressAdapter monitor,
            final AtomicBoolean stepwiseFailed
    ) throws GitAPIException, IOException, GitFailureException {
        final String uri = transportUrl.apply(request.url());
        final BatchedClone stepwise = new BatchedClone(uri, request.target(), request.branch(), request.shallow(),
                provider, callback, TIMEOUT_SECONDS, monitor);
        try {
            final Optional<Git> batched = stepwise.run();
            if (batched.isPresent()) {
                return batched.get();
            }
        } catch (final URISyntaxException invalid) {
            throw new IOException("Invalid remote address", invalid);
        } catch (final IOException | GitAPIException | GitFailureException | RuntimeException failure) {
            stepwiseFailed.set(true);
            throw withPosition(GitErrorMapper.map(failure, monitor.isCancelled()), stepwise);
        }
        removeQuietly(request.target());
        final CloneCommand command = Git.cloneRepository()
                .setURI(uri)
                .setDirectory(request.target())
                .setNoCheckout(true)
                .setCredentialsProvider(provider)
                .setTransportConfigCallback(callback)
                .setProgressMonitor(monitor)
                .setTimeout(TIMEOUT_SECONDS);
        if (request.branch() != null) {
            command.setBranch(Constants.R_HEADS + request.branch());
        }
        if (request.shallow()) {
            command.setDepth(1);
        }
        try {
            return command.call();
        } catch (final GitAPIException | RuntimeException failure) {
            // Sagt beim nächsten Fehler, dass der Server den fortsetzbaren Klon in Teilschritten nicht zuließ.
            final GitFailureException mapped = GitErrorMapper.map(failure, monitor.isCancelled());
            if (mapped.kind() == GitFailureKind.CANCELLED) {
                throw mapped;
            }
            throw new GitFailureException(mapped.kind(), "One-step clone (server refused filters or single objects): "
                    + mapped.getMessage(), mapped.paths(), failure);
        }
    }

    /** Hängt an die technische Meldung, wie weit der Klon in Teilschritten kam: Das zeigt beim nächsten Fehler, wo es hakt. */
    private static GitFailureException withPosition(
            final GitFailureException failure,
            final BatchedClone stepwise
    ) {
        if (failure.kind() == GitFailureKind.CANCELLED) {
            return failure;
        }
        return new GitFailureException(failure.kind(), "Stepwise clone stopped " + stepwise.position() + ": "
                + failure.getMessage(), failure.paths(), failure.getCause());
    }

    private static void checkoutHead(
            final Git git,
            final ProgressAdapter monitor
    ) throws GitAPIException, IOException {
        if (git.getRepository().resolve(Constants.HEAD) == null) {
            return;
        }
        git.reset()
                .setMode(ResetCommand.ResetType.HARD)
                .setRef(Constants.HEAD)
                .setProgressMonitor(monitor)
                .call();
    }

    private static void updateSubmodules(
            final Git git,
            @Nullable final CredentialsProvider provider,
            @Nullable final TransportConfigCallback callback,
            final ProgressAdapter monitor,
            final int depth
    ) throws GitAPIException, IOException {
        if (depth >= MAX_SUBMODULE_DEPTH) {
            return;
        }
        git.submoduleInit().call();
        final Collection<String> updated = git.submoduleUpdate()
                .setCredentialsProvider(provider)
                .setTransportConfigCallback(callback)
                .setProgressMonitor(monitor)
                .call();
        for (final String path : updated) {
            final File submodule = new File(git.getRepository().getWorkTree(), path);
            if (new File(submodule, ".git").exists()) {
                try (Git inner = Git.open(submodule)) {
                    updateSubmodules(inner, provider, callback, monitor, depth + 1);
                }
            }
        }
    }

    @Override
    public void updateSubmodules(
            @NonNull final File repo,
            @NonNull final GitProgress progress
    ) throws GitFailureException {
        try (Git git = open(repo)) {
            final ProgressAdapter monitor = new ProgressAdapter(progress);
            monitor.beginTask("Submodule", ProgressMonitor.UNKNOWN);
            final String remote = remoteOf(git.getRepository());
            updateSubmodules(git, credentialsFor(git.getRepository(), remote), transportFor(git.getRepository(), remote), monitor, 0);
        } catch (final GitFailureException failure) {
            throw failure;
        } catch (final Exception failure) {
            throw GitErrorMapper.map(failure, progress.isCancelled());
        }
    }

    private static void requireEmptyTarget(
            final File target
    ) throws GitFailureException {
        if (!target.exists()) {
            return;
        }
        final String[] content = target.list();
        if (!target.isDirectory() || content == null || content.length > 0) {
            throw new GitFailureException(GitFailureKind.ALREADY_EXISTS,
                    "The target folder already exists and is not empty: " + target.getAbsolutePath(), null);
        }
    }

    private static void removeQuietly(
            final File target
    ) {
        try {
            FileUtils.delete(target, FileUtils.RECURSIVE | FileUtils.SKIP_MISSING | FileUtils.IGNORE_ERRORS);
        } catch (final IOException cannotDelete) {
            // Der Ordner bleibt liegen; das Klon-Journal räumt ihn beim nächsten Start auf.
        }
    }

    /* ------------------------------------------------------------------------------------------ */
    /* Abrufen und Aktualisieren                                                                  */
    /* ------------------------------------------------------------------------------------------ */

    @Override
    public void fetch(
            @NonNull final File repo,
            @NonNull final GitProgress progress
    ) throws GitFailureException {
        try (Git git = open(repo)) {
            final String remote = remoteOf(git.getRepository());
            retryingNetworkFailures(progress, () -> fetchRemote(git, remote, progress));
            SeenRemoteState.forget(git.getRepository());
        } catch (final GitFailureException failure) {
            throw failure;
        } catch (final Exception failure) {
            throw GitErrorMapper.map(failure, progress.isCancelled());
        }
    }

    @NonNull
    @Override
    public CheckoutResult checkoutRequest(
            @NonNull final RequestCheckout request,
            @NonNull final GitProgress progress
    ) throws GitFailureException {
        try (Git git = open(request.repo())) {
            if (git.getRepository().getRepositoryState() != RepositoryState.SAFE) {
                throw new GitFailureException(GitFailureKind.CONFLICT, "A merge or rebase is still in progress in the repo", null);
            }
            return retryingNetworkFailures(progress, () -> request.fromFork()
                    ? checkoutForeignRequest(git, request, progress)
                    : checkoutRequestBranch(git, request, progress));
        } catch (final GitFailureException failure) {
            throw failure;
        } catch (final Exception failure) {
            throw GitErrorMapper.map(failure, progress.isCancelled());
        }
    }

    private CheckoutResult checkoutRequestBranch(
            final Git git,
            final RequestCheckout request,
            final GitProgress progress
    ) throws GitAPIException, IOException, GitFailureException {
        final Repository repository = git.getRepository();
        fetchRemote(git, Constants.DEFAULT_REMOTE_NAME, progress);
        SeenRemoteState.forget(repository);
        final String branch = request.sourceBranch();
        // Den Namen nennt der Server; ausgecheckt wird nur, was nach dem Abruf wirklich da ist.
        final Ref tracking = repository.exactRef(Constants.R_REMOTES + Constants.DEFAULT_REMOTE_NAME + "/" + branch);
        if (tracking == null) {
            throw new GitFailureException(GitFailureKind.REQUEST_OUTDATED, "The branch of the request is gone: " + branch, null);
        }
        if (repository.exactRef(Constants.R_HEADS + branch) == null) {
            BranchOperations.checkoutNewTrackingBranch(git, branch, Constants.DEFAULT_REMOTE_NAME + "/" + branch);
            return CheckoutResult.BRANCH;
        }
        git.checkout().setName(Constants.R_HEADS + branch).call();
        final MergeResult result = git.merge()
                .include(tracking)
                .setFastForward(MergeCommand.FastForwardMode.FF_ONLY)
                .call();
        switch (result.getMergeStatus()) {
            case ALREADY_UP_TO_DATE:
            case FAST_FORWARD:
                return CheckoutResult.BRANCH;
            case ABORTED:
                return CheckoutResult.OWN_COMMITS;
            default:
                throw new GitFailureException(GitFailureKind.DIRTY_TREE, "Local changes would be overwritten", null);
        }
    }

    /**
     * Holt nur die Referenz des Requests, ohne ein Ziel anzulegen: Die Tracking-Refs bleiben, wie sie sind, und damit auch, was
     * als vom Nutzer gesehen gilt.
     */
    private CheckoutResult checkoutForeignRequest(
            final Git git,
            final RequestCheckout request,
            final GitProgress progress
    ) throws GitAPIException, IOException, GitFailureException {
        final Repository repository = git.getRepository();
        final String remote = Constants.DEFAULT_REMOTE_NAME;
        final FetchResult fetched;
        try {
            fetched = git.fetch()
                    .setRemote(remote)
                    .setRefSpecs(new RefSpec(request.requestRef()))
                    .setTimeout(TIMEOUT_SECONDS)
                    .setProgressMonitor(new ProgressAdapter(progress))
                    .setCredentialsProvider(credentialsFor(repository, remote))
                    .setTransportConfigCallback(transportFor(repository, remote))
                    .call();
        } catch (final TransportException failure) {
            // JGit meldet eine fehlende Referenz als Übertragungsfehler.
            if (failure.getMessage() != null && failure.getMessage().contains(request.requestRef())) {
                throw new GitFailureException(GitFailureKind.REQUEST_OUTDATED, "The server has no " + request.requestRef(), failure);
            }
            throw failure;
        }
        final Ref head = fetched.getAdvertisedRef(request.requestRef());
        if (head == null) {
            throw new GitFailureException(GitFailureKind.REQUEST_OUTDATED, "The server has no " + request.requestRef(), null);
        }
        final String sha = head.getObjectId().getName();
        if (!request.expectedSha().isEmpty() && !sha.equalsIgnoreCase(request.expectedSha())) {
            throw new GitFailureException(GitFailureKind.REQUEST_OUTDATED, "The request moved while it was shown", null);
        }
        git.checkout().setName(sha).call();
        return CheckoutResult.DETACHED;
    }

    @NonNull
    @Override
    public LfsMissing lfsMissing(
            @NonNull final File repo
    ) throws GitFailureException {
        try (Git git = open(repo)) {
            return LfsContent.missing(git.getRepository());
        } catch (final GitFailureException failure) {
            throw failure;
        } catch (final Exception failure) {
            throw GitErrorMapper.map(failure, false);
        }
    }

    @Override
    public void downloadLfs(
            @NonNull final File repo,
            @NonNull final GitProgress progress
    ) throws GitFailureException {
        try (Git git = open(repo)) {
            final Repository repository = git.getRepository();
            final String remote = remoteOf(repository);
            retryingNetworkFailures(progress, () -> {
                LfsContent.download(repository, () -> lfsEndpoint(repository, remote), progress);
                return null;
            });
        } catch (final GitFailureException failure) {
            throw failure;
        } catch (final Exception failure) {
            throw GitErrorMapper.map(failure, progress.isCancelled());
        }
    }

    /**
     * Wo die LFS-Inhalte eines Remotes liegen: {@code lfs.url} der Repo-Konfiguration, sonst neben der Remote-Adresse, bei SSH
     * über die Webadresse desselben Servers. Die Anmeldung kommt vom Konto genau dieses Hosts.
     */
    private Optional<LfsEndpoint> lfsEndpoint(
            final Repository repository,
            final String remote
    ) throws GitFailureException {
        final String configured = repository.getConfig().getString("lfs", null, ConfigConstants.CONFIG_KEY_URL);
        final Optional<RemoteUrl> parsed = RemoteUrl.parse(configured != null ? configured : repository.getConfig()
                .getString(ConfigConstants.CONFIG_REMOTE_SECTION, remote, ConfigConstants.CONFIG_KEY_URL));
        if (parsed.isEmpty()) {
            return Optional.empty();
        }
        final RemoteUrl url = parsed.get();
        final String web;
        if (configured != null) {
            web = configured.endsWith("/") ? configured.substring(0, configured.length() - 1) : configured;
        } else {
            final RemoteUrl.Scheme scheme = url.scheme() == RemoteUrl.Scheme.SSH ? credentials.webScheme(url) : url.scheme();
            web = url.toWebUrl(scheme == RemoteUrl.Scheme.HTTPS) + "/info/lfs";
        }
        final Optional<RemoteUrl> webUrl = RemoteUrl.parse(web);
        if (webUrl.isEmpty() || webUrl.get().scheme() == RemoteUrl.Scheme.SSH) {
            return Optional.empty();
        }
        return Optional.of(new LfsEndpoint(web, authorization(webUrl.get(), web)));
    }

    @Nullable
    private String authorization(
            final RemoteUrl url,
            final String address
    ) throws GitFailureException {
        final CredentialsProvider provider = credentials.forUrl(url);
        if (provider == null) {
            return null;
        }
        final CredentialItem.Username user = new CredentialItem.Username();
        final CredentialItem.Password password = new CredentialItem.Password();
        try {
            if (!provider.get(new URIish(address), user, password)) {
                return null;
            }
            final String pair = user.getValue() + ":" + new String(password.getValue());
            return "Basic " + Base64.getEncoder().encodeToString(pair.getBytes(StandardCharsets.UTF_8));
        } catch (final URISyntaxException unreadable) {
            return null;
        } finally {
            password.clear();
        }
    }

    /** Schickt vor einem Push die LFS-Inhalte der Commits, die der Server noch nicht kennt. */
    private void uploadLfs(
            final Repository repository,
            final String remote,
            final List<ObjectId> tips,
            final GitProgress progress
    ) throws IOException, GitFailureException {
        LfsContent.upload(repository, () -> lfsEndpoint(repository, remote), remote, tips, progress);
    }

    @Override
    public void fetchInBackground(
            @NonNull final File repo,
            @NonNull final GitProgress progress
    ) throws GitFailureException {
        try (Git git = open(repo)) {
            // Vor dem Abruf, damit auch ein abgebrochener nichts als „gesehen“ hinterlässt.
            SeenRemoteState.keep(git.getRepository());
            final String remote = remoteOf(git.getRepository());
            retryingNetworkFailures(progress, () -> fetchRemote(git, remote, progress));
        } catch (final GitFailureException failure) {
            throw failure;
        } catch (final Exception failure) {
            throw GitErrorMapper.map(failure, progress.isCancelled());
        }
    }

    @NonNull
    @Override
    public UpdateOutcome update(
            @NonNull final UpdateRequest request,
            @NonNull final GitProgress progress
    ) throws GitFailureException {
        try (Git git = open(request.repo())) {
            // Bricht die Verbindung beim Abrufen ab, hat sich im Repo noch nichts geändert: Ein neuer Versuch ist gefahrlos.
            return retryingNetworkFailures(progress, () -> doUpdate(git, request, progress));
        } catch (final GitFailureException failure) {
            throw failure;
        } catch (final Exception failure) {
            throw GitErrorMapper.map(failure, progress.isCancelled());
        }
    }

    private UpdateOutcome doUpdate(
            final Git git,
            final UpdateRequest request,
            final GitProgress progress
    ) throws GitAPIException, IOException, GitFailureException {
        final Repository repository = git.getRepository();
        if (repository.getRepositoryState() != RepositoryState.SAFE) {
            throw new GitFailureException(GitFailureKind.CONFLICT, "A merge or rebase is still in progress in the repo", null);
        }
        AutoStash.forget(repository);
        final Ref head = repository.exactRef(Constants.HEAD);
        if (head == null || !head.isSymbolic()) {
            return UpdateOutcome.SKIPPED_DETACHED;
        }
        final String branch = repository.getBranch();
        final BranchConfig branchConfig = new BranchConfig(repository.getConfig(), branch);
        final String trackingRef = branchConfig.getRemoteTrackingBranch();
        if (trackingRef == null) {
            return UpdateOutcome.SKIPPED_NO_UPSTREAM;
        }
        fetchRemote(git, branchConfig.getRemote(), progress);
        SeenRemoteState.forget(repository);

        final BranchTrackingStatus tracking = BranchTrackingStatus.of(repository, branch);
        if (tracking == null || tracking.getBehindCount() == 0) {
            return UpdateOutcome.UP_TO_DATE;
        }
        progress.onProgress(GitProgress.Phase.MERGING, GitProgress.UNKNOWN);
        identity.ensure(repository);
        return integrate(git, request, tracking, trackingRef);
    }

    private UpdateOutcome integrate(
            final Git git,
            final UpdateRequest request,
            final BranchTrackingStatus tracking,
            final String trackingRef
    ) throws GitAPIException, IOException, GitFailureException {
        // Nur ein Merge oder Rebase legt Commits an; ein Vorspulen braucht keinen Schlüssel. Geprüft wird vor dem Wegstellen.
        final boolean createsCommits = tracking.getAheadCount() > 0
                && request.strategy() != UpdateRequest.Strategy.FAST_FORWARD_ONLY;
        try (CommitSigning.Session ignored = createsCommits ? CommitSigning.begin(git.getRepository()) : null) {
            return integrateWithStash(git, request, tracking, trackingRef);
        }
    }

    private UpdateOutcome integrateWithStash(
            final Git git,
            final UpdateRequest request,
            final BranchTrackingStatus tracking,
            final String trackingRef
    ) throws GitAPIException, IOException, GitFailureException {
        RevCommit stash = null;
        if (request.autoStash() && git.status().call().hasUncommittedChanges()) {
            stash = git.stashCreate().call();
        }
        boolean keepStash = false;
        try {
            return mergeOrRebase(git, request, tracking, trackingRef);
        } catch (final GitFailureException failure) {
            // Bleibt das Repo mitten im Konflikt stehen, kommt die Wegstellung erst nach Fortsetzen oder Abbrechen zurück.
            keepStash = git.getRepository().getRepositoryState() != RepositoryState.SAFE;
            if (keepStash && stash != null) {
                AutoStash.remember(git.getRepository(), stash);
            }
            throw failure;
        } finally {
            if (stash != null && !keepStash) {
                restoreStash(git, stash);
            }
        }
    }

    private UpdateOutcome mergeOrRebase(
            final Git git,
            final UpdateRequest request,
            final BranchTrackingStatus tracking,
            final String trackingRef
    ) throws GitAPIException, IOException, GitFailureException {
        final ObjectId target = git.getRepository().resolve(trackingRef);
        if (tracking.getAheadCount() == 0) {
            return fastForward(git, target);
        }
        switch (request.strategy()) {
            case FAST_FORWARD_ONLY:
                throw new GitFailureException(GitFailureKind.NOT_FAST_FORWARD,
                        "Local and remote have diverged; a fast-forward is not possible", null);
            case REBASE:
                return rebase(git, request, trackingRef);
            case MERGE:
            default:
                return merge(git, request, target, trackingRef);
        }
    }

    private static UpdateOutcome fastForward(
            final Git git,
            final ObjectId target
    ) throws GitAPIException, GitFailureException {
        final MergeResult result = git.merge()
                .include(target)
                .setFastForward(MergeCommand.FastForwardMode.FF_ONLY)
                .call();
        if (result.getMergeStatus().isSuccessful()) {
            return UpdateOutcome.FAST_FORWARDED;
        }
        throw mergeFailure(result);
    }

    private UpdateOutcome merge(
            final Git git,
            final UpdateRequest request,
            final ObjectId target,
            final String trackingRef
    ) throws GitAPIException, IOException, GitFailureException {
        // Ein Konflikt wird mit "reset --hard" zurückgenommen; das risse auch Änderungen mit, die mit dem Merge nichts zu tun
        // haben. Darum beginnt ein echter Merge nur bei sauberem Arbeitsbaum (oder nach dem Wegstellen mit autoStash).
        if (git.status().call().hasUncommittedChanges()) {
            throw new GitFailureException(GitFailureKind.DIRTY_TREE,
                    "Local changes prevent the merge", null);
        }
        final MergeResult result = callSigned(git.merge()
                .include(target)
                .setFastForward(MergeCommand.FastForwardMode.FF)
                .setCommit(true)
                .setMessage("Merge remote-tracking branch '" + Repository.shortenRefName(trackingRef) + "'"),
                () -> resetMergeState(git));
        if (result.getMergeStatus() == MergeResult.MergeStatus.MERGED
                || result.getMergeStatus() == MergeResult.MergeStatus.FAST_FORWARD) {
            return UpdateOutcome.MERGED;
        }
        if (result.getMergeStatus() == MergeResult.MergeStatus.CONFLICTING) {
            final List<String> paths = new ArrayList<>(new TreeSet<>(result.getConflicts().keySet()));
            if (request.onConflict() == UpdateRequest.ConflictPolicy.ABORT) {
                resetMergeState(git);
            }
            throw new GitFailureException(GitFailureKind.CONFLICT,
                    "Conflicts in " + paths.size() + " file(s)", paths, null);
        }
        throw mergeFailure(result);
    }

    private UpdateOutcome rebase(
            final Git git,
            final UpdateRequest request,
            final String trackingRef
    ) throws GitAPIException, IOException, GitFailureException {
        final RebaseResult result = callSigned(git.rebase().setUpstream(trackingRef),
                () -> git.rebase().setOperation(RebaseCommand.Operation.ABORT).call());
        switch (result.getStatus()) {
            case OK:
            case UP_TO_DATE:
            case FAST_FORWARD:
                return UpdateOutcome.REBASED;
            case UNCOMMITTED_CHANGES:
                throw new GitFailureException(GitFailureKind.DIRTY_TREE,
                        "Local changes prevent the rebase", null);
            case CONFLICTS:
            case STOPPED:
                final List<String> paths = result.getConflicts() == null ? List.of() : new ArrayList<>(result.getConflicts());
                if (request.onConflict() == UpdateRequest.ConflictPolicy.ABORT) {
                    git.rebase().setOperation(RebaseCommand.Operation.ABORT).call();
                }
                throw new GitFailureException(GitFailureKind.CONFLICT,
                        "Conflicts while rebasing in " + paths.size() + " file(s)", paths, null);
            default:
                throw new GitFailureException(GitFailureKind.UNKNOWN, "Rebase not possible: " + result.getStatus(), null);
        }
    }

    private static GitFailureException mergeFailure(
            final MergeResult result
    ) {
        final Set<String> paths = new TreeSet<>();
        if (result.getCheckoutConflicts() != null) {
            paths.addAll(result.getCheckoutConflicts());
        }
        if (result.getFailingPaths() != null) {
            paths.addAll(result.getFailingPaths().keySet());
        }
        if (result.getMergeStatus() == MergeResult.MergeStatus.CHECKOUT_CONFLICT
                || result.getMergeStatus() == MergeResult.MergeStatus.FAILED) {
            return new GitFailureException(GitFailureKind.DIRTY_TREE,
                    "Local changes would be overwritten", new ArrayList<>(paths), null);
        }
        return new GitFailureException(GitFailureKind.UNKNOWN, "Merge not possible: " + result.getMergeStatus(), null);
    }

    private static void restoreStash(
            final Git git,
            final RevCommit stash
    ) throws GitAPIException, GitFailureException {
        try {
            git.stashApply().setStashRef(stash.getName()).call();
            git.stashDrop().setStashRef(0).call();
        } catch (final GitAPIException failure) {
            throw new GitFailureException(GitFailureKind.CONFLICT,
                    "The stashed changes could not be restored; they remain in the stash", failure);
        }
    }

    /* ------------------------------------------------------------------------------------------ */
    /* Status, Stagen, Commit                                                                     */
    /* ------------------------------------------------------------------------------------------ */

    @NonNull
    @Override
    public WorkingTree status(
            @NonNull final File repo
    ) throws GitFailureException {
        try (Git git = open(repo)) {
            final Status status = git.status().call();
            return new WorkingTree(
                    files(status.getConflicting(), ChangedFile.Kind.CONFLICT),
                    merge(files(status.getAdded(), ChangedFile.Kind.ADDED),
                            files(status.getChanged(), ChangedFile.Kind.MODIFIED),
                            files(status.getRemoved(), ChangedFile.Kind.DELETED)),
                    merge(files(status.getModified(), ChangedFile.Kind.MODIFIED),
                            files(status.getMissing(), ChangedFile.Kind.DELETED)),
                    files(status.getUntracked(), ChangedFile.Kind.UNTRACKED),
                    git.getRepository().getRepositoryState() != RepositoryState.SAFE
            );
        } catch (final GitFailureException failure) {
            throw failure;
        } catch (final Exception failure) {
            throw GitErrorMapper.map(failure, false);
        }
    }

    @Override
    public void stage(
            @NonNull final File repo,
            @NonNull final Collection<String> paths
    ) throws GitFailureException {
        if (paths.isEmpty()) {
            return;
        }
        try (Git git = open(repo)) {
            final var add = git.add();
            final var remove = git.rm().setCached(true);
            boolean anyAdd = false;
            boolean anyRemove = false;
            for (final String path : paths) {
                if (new File(repo, path).exists()) {
                    add.addFilepattern(path);
                    anyAdd = true;
                } else {
                    remove.addFilepattern(path);
                    anyRemove = true;
                }
            }
            if (anyAdd) {
                add.call();
            }
            if (anyRemove) {
                remove.call();
            }
        } catch (final GitFailureException failure) {
            throw failure;
        } catch (final Exception failure) {
            throw GitErrorMapper.map(failure, false);
        }
    }

    @Override
    public void unstage(
            @NonNull final File repo,
            @NonNull final Collection<String> paths
    ) throws GitFailureException {
        if (paths.isEmpty()) {
            return;
        }
        try (Git git = open(repo)) {
            if (git.getRepository().resolve(Constants.HEAD) == null) {
                final var remove = git.rm().setCached(true);
                paths.forEach(remove::addFilepattern);
                remove.call();
                return;
            }
            final ResetCommand reset = git.reset().setRef(Constants.HEAD);
            paths.forEach(reset::addPath);
            reset.call();
        } catch (final GitFailureException failure) {
            throw failure;
        } catch (final Exception failure) {
            throw GitErrorMapper.map(failure, false);
        }
    }

    @NonNull
    @Override
    public DiscardOutcome discard(
            @NonNull final File repo,
            @NonNull final Collection<String> paths
    ) throws GitFailureException {
        if (paths.isEmpty()) {
            return DiscardOutcome.NOTHING;
        }
        try (Git git = open(repo)) {
            final DiscardWork work = planDiscard(repo, git.status().call(), paths);
            // Erst sichern, dann löschen: Scheitert das Sichern, ist noch nichts verloren.
            DiscardBackup.save(git.getRepository(), work.plan());
            if (!work.restore().isEmpty()) {
                unstage(repo, work.restore());
            }
            for (final String path : work.delete()) {
                FileUtils.delete(new File(repo, path), FileUtils.RECURSIVE | FileUtils.SKIP_MISSING);
            }
            final List<String> tracked = new ArrayList<>(work.restore());
            tracked.removeAll(work.delete());
            if (!tracked.isEmpty()) {
                final var checkout = git.checkout();
                tracked.forEach(checkout::addPath);
                checkout.call();
            }
            return new DiscardOutcome(work.paths(), work.plan().saved().size(), work.plan().unsaved());
        } catch (final GitFailureException failure) {
            throw failure;
        } catch (final Exception failure) {
            throw GitErrorMapper.map(failure, false);
        }
    }

    @NonNull
    @Override
    public List<String> unsavedByDiscard(
            @NonNull final File repo,
            @NonNull final Collection<String> paths
    ) throws GitFailureException {
        if (paths.isEmpty()) {
            return List.of();
        }
        try (Git git = open(repo)) {
            return planDiscard(repo, git.status().call(), paths).plan().unsaved();
        } catch (final GitFailureException failure) {
            throw failure;
        } catch (final Exception failure) {
            throw GitErrorMapper.map(failure, false);
        }
    }

    @NonNull
    @Override
    public DiscardUndo undoDiscard(
            @NonNull final File repo
    ) throws GitFailureException {
        try (Git git = open(repo)) {
            return DiscardBackup.restoreLatest(git);
        } catch (final GitFailureException failure) {
            throw failure;
        } catch (final Exception failure) {
            throw GitErrorMapper.map(failure, false);
        }
    }

    @Override
    public boolean canUndoDiscard(
            @NonNull final File repo
    ) throws GitFailureException {
        try (Git git = open(repo)) {
            return DiscardBackup.exists(git.getRepository());
        } catch (final GitFailureException failure) {
            throw failure;
        } catch (final Exception failure) {
            throw GitErrorMapper.map(failure, false);
        }
    }

    /**
     * Was beim Verwerfen geschieht.
     *
     * @param paths   Zahl der betroffenen Dateien
     * @param restore Pfade, die auf den letzten Commit zurückgesetzt werden
     * @param delete  Pfade, die gelöscht werden (neue Dateien)
     * @param plan    was davon eine Sicherung bekommt
     */
    private record DiscardWork(
            int paths,
            List<String> restore,
            List<String> delete,
            DiscardBackup.Plan plan
    ) {
    }

    private static DiscardWork planDiscard(
            final File repo,
            final Status status,
            final Collection<String> paths
    ) {
        final List<String> restore = new ArrayList<>();
        final List<String> delete = new ArrayList<>();
        final Set<String> acted = new LinkedHashSet<>();
        for (final String path : new LinkedHashSet<>(paths)) {
            if (isNestedRepo(repo, path)) {
                // Ein eigenes Repo im Ordner (nicht verfolgt) hätte das Löschen samt .git und ungepushten Commits entfernt;
                // git clean verweigert das ebenso. Es bleibt stehen.
                continue;
            }
            acted.add(path);
            if (status.getUntracked().contains(path)) {
                delete.add(path);
            } else if (status.getAdded().contains(path)) {
                delete.add(path);
                restore.add(path);
            } else {
                restore.add(path);
            }
        }
        final DiscardBackup.Plan plan = DiscardBackup.plan(repo, DiscardBackup.candidates(repo, status, acted));
        return new DiscardWork(acted.size(), restore, delete, plan);
    }

    @NonNull
    @Override
    public String commit(
            @NonNull final CommitRequest request
    ) throws GitFailureException {
        if (request.message().isBlank()) {
            throw new IllegalArgumentException("The commit message must not be empty");
        }
        try (Git git = open(request.repo())) {
            final Set<String> conflicts = git.status().call().getConflicting();
            if (!conflicts.isEmpty()) {
                throw new GitFailureException(GitFailureKind.CONFLICT,
                        "There are unresolved conflicts", new ArrayList<>(new TreeSet<>(conflicts)), null);
            }
            final PersonIdent author = new PersonIdent(request.identity().name(), request.identity().email());
            final RevCommit commit;
            try (CommitSigning.Session ignored = CommitSigning.begin(git.getRepository())) {
                commit = git.commit()
                        .setMessage(request.message().strip())
                        .setAuthor(author)
                        .setCommitter(author)
                        .setAmend(request.amend())
                        .setAllowEmpty(request.amend())
                        .call();
            }
            // Schließt dieser Commit einen Merge nach „Zwischenspeichern und aktualisieren“ ab, kommt die Wegstellung zurück.
            AutoStash.restoreAfterSuccess(git);
            return commit.abbreviate(SHORT_ID_LENGTH).name();
        } catch (final GitFailureException failure) {
            throw failure;
        } catch (final Exception failure) {
            throw GitErrorMapper.map(failure, false);
        }
    }

    /* ------------------------------------------------------------------------------------------ */
    /* Push                                                                                       */
    /* ------------------------------------------------------------------------------------------ */

    @Override
    public void push(
            @NonNull final PushRequest request,
            @NonNull final GitProgress progress
    ) throws GitFailureException {
        try (Git git = open(request.repo())) {
            // Vor dem Abruf festhalten, was der Nutzer zuletzt vom Server kannte: Der Abruf im Push verschiebt den Tracking-Ref,
            // und eine Lease darauf ginge danach immer durch.
            final ObjectId lastFetched = request.force() ? lastFetchedState(git.getRepository()).orElse(null) : null;
            // Jeder Versuch ruft zuerst neu ab. Kam der erste Push beim Server an und riss nur die Antwort ab, meldet der
            // zweite „aktuell“, auch mit Absicherung (Lease), statt den Stand ein zweites Mal zu senden.
            retryingNetworkFailures(progress, () -> doPush(git, request, lastFetched, progress));
        } catch (final GitFailureException failure) {
            throw failure;
        } catch (final Exception failure) {
            throw GitErrorMapper.map(failure, progress.isCancelled());
        }
    }

    /** Der Stand des Remote-Branches beim letzten Abruf, leer ohne Upstream. */
    private static Optional<ObjectId> lastFetchedState(
            final Repository repository
    ) throws IOException {
        final String trackingRef = new BranchConfig(repository.getConfig(), repository.getBranch()).getRemoteTrackingBranch();
        return trackingRef == null ? Optional.empty() : SeenRemoteState.lastSeen(repository, trackingRef);
    }

    /**
     * @param lastFetched beim erzwungenen Push der Server-Stand, den der Nutzer vor dem Push kannte; {@code null} ohne Upstream
     * @return die Antworten des Servers
     */
    private Iterable<PushResult> doPush(
            final Git git,
            final PushRequest request,
            @Nullable final ObjectId lastFetched,
            final GitProgress progress
    ) throws GitAPIException, IOException, GitFailureException {
        final Repository repository = git.getRepository();
        final Ref head = repository.exactRef(Constants.HEAD);
        if (head == null || !head.isSymbolic()) {
            throw new GitFailureException(GitFailureKind.NO_UPSTREAM, "HEAD is detached; there is no branch to push", null);
        }
        final String branch = repository.getBranch();
        final BranchConfig branchConfig = new BranchConfig(repository.getConfig(), branch);
        final boolean hasUpstream = branchConfig.getRemoteTrackingBranch() != null;
        final String remote = hasUpstream ? branchConfig.getRemote() : remoteOf(repository);

        // Vorab abrufen: steht das Remote vor dem lokalen Stand, ist Pushen der falsche Weg.
        fetchRemote(git, remote, progress);
        SeenRemoteState.forget(repository);
        final BranchTrackingStatus tracking = BranchTrackingStatus.of(repository, branch);
        if (!request.force() && tracking != null && tracking.getBehindCount() > 0) {
            throw new GitFailureException(GitFailureKind.NOT_FAST_FORWARD,
                    "The remote has " + tracking.getBehindCount() + " new commit(s); update first", null);
        }
        if (request.force() && lastFetched != null) {
            requireUnchangedSince(repository, branchConfig.getRemoteTrackingBranch(), lastFetched);
        }

        final String refName = Constants.R_HEADS + branch;
        final List<ObjectId> tips = new ArrayList<>();
        tips.add(repository.resolve(refName));
        if (request.tags()) {
            for (final Ref tag : repository.getRefDatabase().getRefsByPrefix(Constants.R_TAGS)) {
                tips.add(tag.getObjectId());
            }
        }
        uploadLfs(repository, remote, tips, progress);
        final PushCommand command = git.push()
                .setRemote(remote)
                .setRefSpecs(new RefSpec(refName + ":" + refName))
                .setForce(request.force())
                .setCredentialsProvider(credentialsFor(repository, remote))
                .setTransportConfigCallback(transportFor(repository, remote))
                .setProgressMonitor(new ProgressAdapter(progress))
                .setTimeout(TIMEOUT_SECONDS);
        if (request.tags()) {
            command.setPushTags();
        }
        if (request.force() && tracking != null) {
            // Schützt das kurze Fenster zwischen dem Abruf eben und dem Push; was davor kam, prüft requireUnchangedSince.
            command.setRefLeaseSpecs(new RefLeaseSpec(refName, branchConfig.getRemoteTrackingBranch()));
        }

        final Iterable<PushResult> results = command.call();
        for (final PushResult result : results) {
            checkPushResult(result);
        }
        if (!hasUpstream) {
            setUpstream(repository, branch, remote);
        }
        return results;
    }

    /**
     * Ein erzwungener Push überschreibt nur, was der Nutzer kannte: Liegen auf dem Server seit seinem letzten Abruf neue Commits
     * (etwa vom PC gepusht), bricht er ab. Steht der Server schon auf dem lokalen Stand, kam ein früherer Versuch an.
     */
    private static void requireUnchangedSince(
            final Repository repository,
            final String trackingRef,
            final ObjectId lastFetched
    ) throws IOException, GitFailureException {
        final ObjectId remoteNow = repository.resolve(trackingRef);
        final ObjectId local = repository.resolve(Constants.HEAD);
        if (remoteNow != null && !remoteNow.equals(lastFetched) && !remoteNow.equals(local)) {
            throw new GitFailureException(GitFailureKind.REMOTE_CHANGED,
                    "The remote has commits that were not fetched before the force push", null);
        }
    }

    @Override
    public void pushRef(
            @NonNull final File repo,
            @NonNull final String remote,
            @NonNull final String refSpec,
            @NonNull final GitProgress progress
    ) throws GitFailureException {
        try (Git git = open(repo)) {
            // Beim Löschen ist die Quelle leer; sonst zeigt sie auf das, was mit seinen LFS-Inhalten hochgeht.
            final String source = new RefSpec(refSpec).getSource();
            final ObjectId tip = source == null || source.isEmpty() ? null : git.getRepository().resolve(source);
            if (tip != null) {
                uploadLfs(git.getRepository(), remote, List.of(tip), progress);
            }
            final PushCommand command = git.push()
                    .setRemote(remote)
                    .setRefSpecs(new RefSpec(refSpec))
                    .setCredentialsProvider(credentialsFor(git.getRepository(), remote))
                    .setTransportConfigCallback(transportFor(git.getRepository(), remote))
                    .setProgressMonitor(new ProgressAdapter(progress))
                    .setTimeout(TIMEOUT_SECONDS);
            for (final PushResult result : command.call()) {
                checkPushResult(result);
            }
        } catch (final GitFailureException failure) {
            throw failure;
        } catch (final Exception failure) {
            throw GitErrorMapper.map(failure, progress.isCancelled());
        }
    }

    private static void checkPushResult(
            final PushResult result
    ) throws GitFailureException {
        for (final RemoteRefUpdate update : result.getRemoteUpdates()) {
            switch (update.getStatus()) {
                case OK:
                case UP_TO_DATE:
                    break;
                case REJECTED_NONFASTFORWARD:
                    throw new GitFailureException(GitFailureKind.NOT_FAST_FORWARD,
                            "The remote rejected the change: newer commits exist", null);
                case REJECTED_REMOTE_CHANGED:
                    // Die Lease eines erzwungenen Pushs: zwischen Abruf und Push kam etwas dazu.
                    throw new GitFailureException(GitFailureKind.REMOTE_CHANGED,
                            "The remote changed between the fetch and the force push", null);
                case REJECTED_OTHER_REASON:
                case REJECTED_NODELETE:
                    throw new GitFailureException(GitFailureKind.REJECTED,
                            update.getMessage() == null ? "The remote rejected the push" : update.getMessage(), null);
                default:
                    throw new GitFailureException(GitFailureKind.UNKNOWN,
                            "Push not completed: " + update.getStatus()
                                    + (update.getMessage() == null ? "" : " (" + update.getMessage() + ")"), null);
            }
        }
    }

    private static void setUpstream(
            final Repository repository,
            final String branch,
            final String remote
    ) throws IOException {
        final StoredConfig config = repository.getConfig();
        config.setString(ConfigConstants.CONFIG_BRANCH_SECTION, branch, ConfigConstants.CONFIG_KEY_REMOTE, remote);
        config.setString(ConfigConstants.CONFIG_BRANCH_SECTION, branch, ConfigConstants.CONFIG_KEY_MERGE, Constants.R_HEADS + branch);
        config.save();
    }

    /* ------------------------------------------------------------------------------------------ */
    /* Synchronisieren                                                                            */
    /* ------------------------------------------------------------------------------------------ */

    @Override
    public void requireSyncable(
            @NonNull final File repo
    ) throws GitFailureException {
        try (Git git = open(repo)) {
            final Repository repository = git.getRepository();
            if (repository.getRepositoryState() != RepositoryState.SAFE) {
                throw new GitFailureException(GitFailureKind.MERGE_IN_PROGRESS,
                        "A merge or rebase is still in progress in the repo", null);
            }
            // Ein Stash, der mit Konflikten zurückkam, lässt den Zustand „sicher“, aber Konfliktmarken in den Dateien.
            final Set<String> unmerged = unmergedPaths(repository);
            if (!unmerged.isEmpty()) {
                throw new GitFailureException(GitFailureKind.CONFLICT,
                        "There are unresolved conflicts", new ArrayList<>(unmerged), null);
            }
            final Ref head = repository.exactRef(Constants.HEAD);
            if (head == null || !head.isSymbolic()) {
                throw new GitFailureException(GitFailureKind.DETACHED_HEAD, "HEAD is detached", null);
            }
            if (repository.getRemoteNames().isEmpty()) {
                throw new GitFailureException(GitFailureKind.NO_UPSTREAM, "The repo has no remote", null);
            }
        } catch (final GitFailureException failure) {
            throw failure;
        } catch (final Exception failure) {
            throw GitErrorMapper.map(failure, false);
        }
    }

    @Override
    public boolean hasUnpushedCommits(
            @NonNull final File repo
    ) throws GitFailureException {
        try (Git git = open(repo); RevWalk walk = new RevWalk(git.getRepository())) {
            final Repository repository = git.getRepository();
            final ObjectId head = repository.resolve(Constants.HEAD);
            if (head == null) {
                return false;
            }
            final BranchTrackingStatus tracking = BranchTrackingStatus.of(repository, repository.getBranch());
            if (tracking != null) {
                return tracking.getAheadCount() > 0;
            }
            // Ohne Upstream, oder sein Branch ist auf dem Server gelöscht: Nur eigene Commits legen ihn (wieder) an.
            walk.markStart(walk.parseCommit(head));
            for (final Ref remote : repository.getRefDatabase().getRefsByPrefix(Constants.R_REMOTES)) {
                if (remote.getObjectId() != null) {
                    walk.markUninteresting(walk.parseCommit(remote.getObjectId()));
                }
            }
            return walk.next() != null;
        } catch (final GitFailureException failure) {
            throw failure;
        } catch (final Exception failure) {
            throw GitErrorMapper.map(failure, false);
        }
    }

    private static Set<String> unmergedPaths(
            final Repository repository
    ) throws IOException {
        final DirCache index = repository.readDirCache();
        final Set<String> paths = new TreeSet<>();
        for (int position = 0; position < index.getEntryCount(); position += 1) {
            if (index.getEntry(position).getStage() != DirCacheEntry.STAGE_0) {
                paths.add(index.getEntry(position).getPathString());
            }
        }
        return paths;
    }

    /* ------------------------------------------------------------------------------------------ */
    /* Neues Repo                                                                                 */
    /* ------------------------------------------------------------------------------------------ */

    @Override
    public void initRepository(
            @NonNull final File repo,
            @NonNull final String branch,
            @Nullable final String originUrl
    ) throws GitFailureException {
        requireEmptyTarget(repo);
        final String clean = originUrl == null ? null : RemoteOperations.cleanUrl(originUrl);
        try (Git git = Git.init().setDirectory(repo).setInitialBranch(branch).call()) {
            final StoredConfig config = git.getRepository().getConfig();
            if (sharedStorage.test(repo)) {
                RepoConfigurator.applySharedStorageFlags(config);
                config.save();
            }
            if (clean != null) {
                git.remoteAdd().setName(DEFAULT_REMOTE).setUri(new URIish(clean)).call();
            }
            identity.ensure(git.getRepository());
        } catch (final Exception failure) {
            removeQuietly(repo);
            throw GitErrorMapper.map(failure, false);
        }
    }

    /* ------------------------------------------------------------------------------------------ */
    /* Merge abbrechen                                                                            */
    /* ------------------------------------------------------------------------------------------ */

    @Override
    public void abortMerge(
            @NonNull final File repo
    ) throws GitFailureException {
        try (Git git = open(repo)) {
            if (git.getRepository().getRepositoryState().isRebasing()) {
                git.rebase().setOperation(RebaseCommand.Operation.ABORT).call();
            } else {
                resetMergeState(git);
            }
            AutoStash.restoreIfDone(git);
        } catch (final GitFailureException failure) {
            throw failure;
        } catch (final Exception failure) {
            throw GitErrorMapper.map(failure, false);
        }
    }

    /** Nimmt einen angefangenen Vorgang zurück. */
    interface Rollback {

        void run() throws GitAPIException, IOException;
    }

    /**
     * Führt {@code command} aus. Konnte dabei ein Commit nicht signiert werden, obwohl der Schlüssel eben noch taugte, nimmt
     * {@code rollback} das Angefangene zurück, damit das Repo nicht mitten im Vorgang stehen bleibt.
     */
    static <T> T callSigned(
            @NonNull final GitCommand<T> command,
            @NonNull final Rollback rollback
    ) throws GitAPIException, IOException {
        try {
            return command.call();
        } catch (final GitAPIException | RuntimeException failure) {
            if (CommitSigning.causedBySigning(failure)) {
                rollback.run();
            }
            throw failure;
        }
    }

    static void resetMergeState(
            final Git git
    ) throws GitAPIException, IOException {
        final Repository repository = git.getRepository();
        repository.writeMergeHeads(null);
        repository.writeMergeCommitMsg(null);
        repository.writeCherryPickHead(null);
        repository.writeRevertHead(null);
        if (repository.resolve(Constants.HEAD) != null) {
            git.reset().setMode(ResetCommand.ResetType.HARD).setRef(Constants.HEAD).call();
        }
    }

    /* ------------------------------------------------------------------------------------------ */
    /* Hilfen                                                                                     */
    /* ------------------------------------------------------------------------------------------ */

    private static boolean isNestedRepo(
            final File repo,
            final String path
    ) {
        return new File(new File(repo, path), Constants.DOT_GIT).exists();
    }

    static Git open(
            final File repo
    ) throws GitFailureException {
        try {
            final Git git = Git.open(repo);
            // Was ein abgestürzter Vorgang gesperrt zurückließ, blockierte sonst jeden weiteren Vorgang in diesem Repo.
            StaleLocks.removeOnce(git.getRepository().getDirectory());
            LfsContent.settle(git.getRepository());
            return git;
        } catch (final IOException notARepo) {
            throw new GitFailureException(GitFailureKind.NOT_A_REPO,
                    "Not a Git repo: " + repo.getAbsolutePath(), notARepo);
        }
    }

    private FetchResult fetchRemote(
            final Git git,
            final String remote,
            final GitProgress progress
    ) throws GitAPIException, GitFailureException {
        return git.fetch()
                .setRemote(remote)
                .setRemoveDeletedRefs(git.getRepository().getConfig().getBoolean("fetch", null, "prune", true))
                .setTimeout(TIMEOUT_SECONDS)
                .setProgressMonitor(new ProgressAdapter(progress))
                .setCredentialsProvider(credentialsFor(git.getRepository(), remote))
                .setTransportConfigCallback(transportFor(git.getRepository(), remote))
                .call();
    }

    @Nullable
    private CredentialsProvider credentialsFor(
            final Repository repository,
            final String remote
    ) throws GitFailureException {
        final String url = repository.getConfig().getString(
                ConfigConstants.CONFIG_REMOTE_SECTION, remote, ConfigConstants.CONFIG_KEY_URL);
        final Optional<RemoteUrl> parsed = RemoteUrl.parse(url);
        return parsed.isEmpty() ? null : credentials.forUrl(parsed.get());
    }

    @Nullable
    private TransportConfigCallback transportFor(
            final Repository repository,
            final String remote
    ) throws GitFailureException {
        final String url = repository.getConfig().getString(
                ConfigConstants.CONFIG_REMOTE_SECTION, remote, ConfigConstants.CONFIG_KEY_URL);
        final Optional<RemoteUrl> parsed = RemoteUrl.parse(url);
        return parsed.isEmpty() ? null : transports.forUrl(parsed.get());
    }

    /** Das Remote des Repos: {@code origin}, sonst das erste vorhandene. */
    private static String remoteOf(
            final Repository repository
    ) throws GitFailureException {
        final Set<String> remotes = repository.getRemoteNames();
        if (remotes.contains(DEFAULT_REMOTE)) {
            return DEFAULT_REMOTE;
        }
        return remotes.stream().findFirst().orElseThrow(() ->
                new GitFailureException(GitFailureKind.NO_UPSTREAM, "The repo has no remote", null));
    }

    private static List<ChangedFile> files(
            final Set<String> paths,
            final ChangedFile.Kind kind
    ) {
        final List<ChangedFile> files = new ArrayList<>();
        for (final String path : paths) {
            files.add(new ChangedFile(path, kind));
        }
        files.sort(Comparator.comparing(ChangedFile::path));
        return files;
    }

    @SafeVarargs
    private static List<ChangedFile> merge(
            final List<ChangedFile>... groups
    ) {
        final List<ChangedFile> merged = new ArrayList<>();
        for (final List<ChangedFile> group : groups) {
            merged.addAll(group);
        }
        merged.sort(Comparator.comparing(ChangedFile::path));
        return merged;
    }
}
