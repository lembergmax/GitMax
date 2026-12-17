package de.lembergmax.gitmax.provider;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.model.AccountEndpoint;
import de.lembergmax.gitmax.domain.model.CiJob;
import de.lembergmax.gitmax.domain.model.CiRun;
import de.lembergmax.gitmax.domain.model.ForgeItem;
import de.lembergmax.gitmax.domain.model.ForgeProject;
import de.lembergmax.gitmax.domain.model.ProviderType;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/**
 * Die CI eines Anbieters: Läufe (GitHub Actions, GitLab-Pipelines), ihre Jobs und Protokolle, und das Neustarten. Alle Methoden
 * blockieren; der Token geht nur an die API-Adresse des Kontos, auch wenn ein Protokoll von woanders kommt. Es wird je Liste
 * höchstens eine Seite gelesen. Schreibende Zugriffe werden weder wiederholt noch weitergeleitet.
 */
public interface CiClient {

    /** So viel vom Ende eines Protokolls wird behalten. */
    int LOG_BYTES = 500 * 1024;

    /** Größere Protokolle werden nicht geladen; das schont Datenvolumen und Zeit. */
    long LOG_LIMIT = 200L * 1024L * 1024L;

    @NonNull
    static CiClient forProvider(
            @NonNull final ProviderType provider
    ) {
        Objects.requireNonNull(provider, "provider");
        return provider == ProviderType.GITHUB ? new GithubCi() : new GitlabCi();
    }

    /** Die letzten Läufe des Projekts, neueste zuerst. */
    @NonNull
    List<CiRun> runs(
            @NonNull AccountEndpoint endpoint,
            @NonNull String token,
            @NonNull ForgeProject project
    ) throws ProviderException;

    /** Die zuletzt gescheiterten Läufe des Projekts. */
    @NonNull
    List<CiRun> failedRuns(
            @NonNull AccountEndpoint endpoint,
            @NonNull String token,
            @NonNull ForgeProject project
    ) throws ProviderException;

    /** Die Läufe zu einem Pull-/Merge-Request. */
    @NonNull
    List<CiRun> requestRuns(
            @NonNull AccountEndpoint endpoint,
            @NonNull String token,
            @NonNull ForgeItem request
    ) throws ProviderException;

    @NonNull
    CiRun run(
            @NonNull AccountEndpoint endpoint,
            @NonNull String token,
            @NonNull ForgeProject project,
            long runId
    ) throws ProviderException;

    /** Die Jobs eines Laufs in der Reihenfolge, in der sie angelegt wurden. */
    @NonNull
    List<CiJob> jobs(
            @NonNull AccountEndpoint endpoint,
            @NonNull String token,
            @NonNull ForgeProject project,
            long runId
    ) throws ProviderException;

    /**
     * Das Ende des Protokolls eines Jobs.
     *
     * @return leer, wenn es größer als {@link #LOG_LIMIT} ist
     * @throws ProviderException {@link ProviderException.Kind#NOT_FOUND}, wenn es (noch oder mehr) keines gibt
     */
    @NonNull
    Optional<LogTail> log(
            @NonNull AccountEndpoint endpoint,
            @NonNull String token,
            @NonNull ForgeProject project,
            long jobId,
            @NonNull BooleanSupplier cancelled
    ) throws ProviderException;

    /** Startet die gescheiterten und abgebrochenen Jobs eines Laufs neu. */
    void restartFailedJobs(
            @NonNull AccountEndpoint endpoint,
            @NonNull String token,
            @NonNull ForgeProject project,
            long runId
    ) throws ProviderException, ForgeRefusedException;

    /** Startet einen einzelnen Job neu. Nur GitLab: GitHub bietet in GitMax den Neustart aller gescheiterten Jobs. */
    default void restartJob(
            @NonNull final AccountEndpoint endpoint,
            @NonNull final String token,
            @NonNull final ForgeProject project,
            final long jobId
    ) throws ProviderException, ForgeRefusedException {
        throw new UnsupportedOperationException("This provider restarts failed jobs together");
    }
}
