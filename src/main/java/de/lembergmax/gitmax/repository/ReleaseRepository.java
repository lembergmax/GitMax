package de.lembergmax.gitmax.repository;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.model.Account;
import de.lembergmax.gitmax.domain.model.AccountEndpoint;
import de.lembergmax.gitmax.domain.model.DownloadPlan;
import de.lembergmax.gitmax.domain.model.ForgeProject;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.domain.model.Release;
import de.lembergmax.gitmax.domain.model.ReleaseAsset;
import de.lembergmax.gitmax.provider.ProviderException;
import de.lembergmax.gitmax.provider.ReleaseClient;
import de.lembergmax.gitmax.storage.VaultException;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * Releases eines Repos, mit einem Konto oder, für ein öffentliches Repo auf github.com oder gitlab.com, ohne Anmeldung. Alle
 * Methoden blockieren.
 */
public final class ReleaseRepository {

    /**
     * Welches Repo gemeint ist.
     *
     * @param accountId Konto, mit dessen Token gefragt wird; leer für ein öffentliches Repo ohne Konto
     * @param provider  Anbieter
     * @param path      {@code besitzer/repo} bzw. {@code gruppe/untergruppe/repo}
     * @param projectId Nummer beim Anbieter, leer wenn unbekannt
     */
    public record Source(
            @NonNull String accountId,
            @NonNull ProviderType provider,
            @NonNull String path,
            @NonNull String projectId
    ) {

        public Source {
            Objects.requireNonNull(accountId, "accountId");
            Objects.requireNonNull(provider, "provider");
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(projectId, "projectId");
        }

        /** Ein öffentliches Repo, ohne Konto. */
        @NonNull
        public static Source anonymous(
                @NonNull final ProviderType provider,
                @NonNull final String path
        ) {
            return new Source("", provider, path, "");
        }
    }

    /** Womit gefragt wird: Server und Token (leer ohne Anmeldung). */
    private record Access(
            AccountEndpoint endpoint,
            String token
    ) {
    }

    private final AccountRepository accounts;
    private final Function<ProviderType, ReleaseClient> clients;
    private final Function<ProviderType, AccountEndpoint> publicServers;

    public ReleaseRepository(
            @NonNull final AccountRepository accounts,
            @NonNull final Function<ProviderType, ReleaseClient> clients,
            @NonNull final Function<ProviderType, AccountEndpoint> publicServers
    ) {
        this.accounts = Objects.requireNonNull(accounts, "accounts");
        this.clients = Objects.requireNonNull(clients, "clients");
        this.publicServers = Objects.requireNonNull(publicServers, "publicServers");
    }

    /** Die neuesten Releases. Lehnt der Anbieter den Token ab, wird das Konto als {@code TOKEN_REJECTED} markiert. */
    @NonNull
    public List<Release> releases(
            @NonNull final Source source
    ) throws ProviderException {
        final Access access = access(source);
        final List<Release> releases;
        try {
            releases = clients.apply(source.provider()).releases(access.endpoint(), access.token(), project(source));
        } catch (final ProviderException failure) {
            if (failure.kind() == ProviderException.Kind.UNAUTHORIZED && !source.accountId().isEmpty()) {
                accounts.markStatus(source.accountId(), Account.Status.TOKEN_REJECTED);
            }
            throw failure;
        }
        accounts.find(source.accountId())
                .filter(account -> account.status() == Account.Status.TOKEN_REJECTED)
                .ifPresent(account -> accounts.markStatus(account.id(), Account.Status.ACTIVE));
        return releases;
    }

    /** Wie eine Datei dieses Repos geladen wird; liest dafür den Token, deshalb erst unmittelbar vor dem Laden aufrufen. */
    @NonNull
    public DownloadPlan plan(
            @NonNull final Source source,
            @NonNull final ReleaseAsset asset
    ) throws ProviderException {
        final Access access = access(source);
        return clients.apply(source.provider()).plan(access.endpoint(), access.token(), project(source), asset);
    }

    private Access access(
            final Source source
    ) throws ProviderException {
        if (source.accountId().isEmpty()) {
            return new Access(publicServers.apply(source.provider()), "");
        }
        final Account account = accounts.find(source.accountId()).orElseThrow(() ->
                new ProviderException(ProviderException.Kind.UNAUTHORIZED, "The account was removed", null));
        final Optional<String> token;
        try {
            token = accounts.token(account.id());
        } catch (final VaultException unreadable) {
            throw new ProviderException(ProviderException.Kind.UNAUTHORIZED, "The token is unreadable", unreadable);
        }
        if (token.isEmpty()) {
            throw new ProviderException(ProviderException.Kind.UNAUTHORIZED, "No token stored for the account", null);
        }
        return new Access(account.endpoint(), token.get());
    }

    private static ForgeProject project(
            final Source source
    ) {
        return new ForgeProject(source.path(), source.projectId());
    }
}
