package de.lembergmax.gitmax.repository;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.CiLogCleaner;
import de.lembergmax.gitmax.domain.model.Account;
import de.lembergmax.gitmax.domain.model.CiJob;
import de.lembergmax.gitmax.domain.model.CiLog;
import de.lembergmax.gitmax.domain.model.CiRun;
import de.lembergmax.gitmax.domain.model.ForgeItem;
import de.lembergmax.gitmax.domain.model.ForgeProject;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.provider.CiClient;
import de.lembergmax.gitmax.provider.ForgeRefusedException;
import de.lembergmax.gitmax.provider.ProviderException;

import java.io.File;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/**
 * Die CI-Läufe zu den Projekten der verknüpften Konten. Welches Konto zu einem Repo gehört und wie dessen Token benutzt wird,
 * regelt {@link ForgeRepository}; Anfragen gehen nur an die API-Adresse dieses Kontos. Alle Methoden blockieren.
 */
public final class CiRepository {

    /**
     * Ein Projekt samt dem Konto, über das es angesprochen wird.
     *
     * @param accountId Kennung des Kontos
     * @param project   das Projekt beim Anbieter
     */
    public record Target(
            @NonNull String accountId,
            @NonNull ForgeProject project
    ) {

        public Target {
            Objects.requireNonNull(accountId, "accountId");
            Objects.requireNonNull(project, "project");
        }
    }

    private final ForgeRepository forge;

    public CiRepository(
            @NonNull final ForgeRepository forge
    ) {
        this.forge = Objects.requireNonNull(forge, "forge");
    }

    /** Leer, wenn das Repo kein Remote {@code origin} hat oder kein Konto zu dessen Server passt. */
    @NonNull
    public Optional<Target> target(
            @NonNull final File repo
    ) {
        return forge.target(repo).map(found -> new Target(found.account().id(), found.project()));
    }

    /** Der Anbieter eines Kontos; leer, wenn es entfernt wurde. */
    @NonNull
    public Optional<ProviderType> provider(
            @NonNull final String accountId
    ) {
        return forge.provider(accountId);
    }

    @NonNull
    public List<CiRun> runs(
            @NonNull final Target target
    ) throws ProviderException {
        final Account account = forge.account(target.accountId());
        return forge.withToken(account, token -> client(account).runs(account.endpoint(), token, target.project()));
    }

    @NonNull
    public List<CiRun> failedRuns(
            @NonNull final Target target
    ) throws ProviderException {
        final Account account = forge.account(target.accountId());
        return forge.withToken(account, token -> client(account).failedRuns(account.endpoint(), token, target.project()));
    }

    /** Die Läufe zu einem Pull-/Merge-Request. */
    @NonNull
    public List<CiRun> requestRuns(
            @NonNull final String accountId,
            @NonNull final ForgeItem request
    ) throws ProviderException {
        final Account account = forge.account(accountId);
        return forge.withToken(account, token -> client(account).requestRuns(account.endpoint(), token, request));
    }

    @NonNull
    public CiRun run(
            @NonNull final Target target,
            final long runId
    ) throws ProviderException {
        final Account account = forge.account(target.accountId());
        return forge.withToken(account, token -> client(account).run(account.endpoint(), token, target.project(), runId));
    }

    @NonNull
    public List<CiJob> jobs(
            @NonNull final Target target,
            final long runId
    ) throws ProviderException {
        final Account account = forge.account(target.accountId());
        return forge.withToken(account, token -> client(account).jobs(account.endpoint(), token, target.project(), runId));
    }

    /**
     * Das Protokoll eines Jobs, als reiner Text und auf sein Ende gekürzt.
     *
     * @return leer, wenn es zu groß zum Laden ist
     */
    @NonNull
    public Optional<CiLog> log(
            @NonNull final Target target,
            final long jobId,
            @NonNull final BooleanSupplier cancelled
    ) throws ProviderException {
        final Account account = forge.account(target.accountId());
        return forge.withToken(account,
                        token -> client(account).log(account.endpoint(), token, target.project(), jobId, cancelled))
                .map(tail -> CiLogCleaner.clean(tail.bytes(), tail.cut()));
    }

    public void restartFailedJobs(
            @NonNull final Target target,
            final long runId
    ) throws ProviderException, ForgeRefusedException {
        final Account account = forge.account(target.accountId());
        forge.<Boolean, ForgeRefusedException>withToken(account, token -> {
            client(account).restartFailedJobs(account.endpoint(), token, target.project(), runId);
            return Boolean.TRUE;
        });
    }

    public void restartJob(
            @NonNull final Target target,
            final long jobId
    ) throws ProviderException, ForgeRefusedException {
        final Account account = forge.account(target.accountId());
        forge.<Boolean, ForgeRefusedException>withToken(account, token -> {
            client(account).restartJob(account.endpoint(), token, target.project(), jobId);
            return Boolean.TRUE;
        });
    }

    private static CiClient client(
            final Account account
    ) {
        return CiClient.forProvider(account.endpoint().provider());
    }
}
