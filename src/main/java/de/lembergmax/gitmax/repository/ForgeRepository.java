package de.lembergmax.gitmax.repository;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.RemoteUrl;
import de.lembergmax.gitmax.domain.model.Account;
import de.lembergmax.gitmax.domain.model.BranchCleanup;
import de.lembergmax.gitmax.domain.model.ForgeComment;
import de.lembergmax.gitmax.domain.model.ForgeDetails;
import de.lembergmax.gitmax.domain.model.ForgeItem;
import de.lembergmax.gitmax.domain.model.ForgeProject;
import de.lembergmax.gitmax.domain.model.ForgeSettings;
import de.lembergmax.gitmax.domain.model.LocalRepo;
import de.lembergmax.gitmax.domain.model.MergeCommand;
import de.lembergmax.gitmax.domain.model.NewChangeRequest;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.domain.model.RemoteRepo;
import de.lembergmax.gitmax.domain.model.RequestCheckout;
import de.lembergmax.gitmax.git.AccountCredentials;
import de.lembergmax.gitmax.provider.ForgeClient;
import de.lembergmax.gitmax.provider.ForgeRefusedException;
import de.lembergmax.gitmax.provider.ProviderException;
import de.lembergmax.gitmax.storage.VaultException;

import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * Pull-/Merge-Requests und Issues zu lokalen Repos und über alle Konten, samt Anlegen, Kommentieren und Mergen. Ordnet ein Repo
 * über die Adresse seines Remotes einem Konto zu; Anfragen gehen mit dessen Token nur an dessen API-Adresse. Alle Methoden
 * blockieren.
 */
public final class ForgeRepository {

    /** Wohin ein lokales Repo beim Anbieter gehört. */
    public record Target(
            @NonNull Account account,
            @NonNull ForgeProject project
    ) {
    }

    /** Ein Eintrag samt dem Konto, über das er geladen wurde. */
    public record Entry(
            @NonNull String accountId,
            @NonNull ForgeItem item
    ) {
    }

    /**
     * Die Requests aller Konten.
     *
     * @param failed Konten, deren Abfrage scheiterte
     */
    public record Overview(
            @NonNull List<Entry> entries,
            @NonNull List<Account> failed
    ) {
    }

    private final AccountRepository accounts;
    private final RemoteRepoRepository remoteRepos;
    private final LocalRepoRepository localRepos;
    private final Function<ProviderType, ForgeClient> clients;

    public ForgeRepository(
            @NonNull final AccountRepository accounts,
            @NonNull final RemoteRepoRepository remoteRepos,
            @NonNull final LocalRepoRepository localRepos,
            @NonNull final Function<ProviderType, ForgeClient> clients
    ) {
        this.accounts = Objects.requireNonNull(accounts, "accounts");
        this.remoteRepos = Objects.requireNonNull(remoteRepos, "remoteRepos");
        this.localRepos = Objects.requireNonNull(localRepos, "localRepos");
        this.clients = Objects.requireNonNull(clients, "clients");
    }

    /** Leer, wenn das Repo kein Remote {@code origin} hat oder kein Konto zu dessen Server passt. */
    @NonNull
    public Optional<Target> target(
            @NonNull final File repo
    ) {
        final File parent = repo.getParentFile();
        final Optional<RemoteUrl> origin = localRepos.origin(new LocalRepo(repo, parent == null ? repo : parent));
        return origin.flatMap(url -> AccountCredentials.pick(accounts.all(), url)
                .map(account -> new Target(account, new ForgeProject(url.path(), projectId(account, url.path())))));
    }

    @NonNull
    public List<Entry> changeRequests(
            @NonNull final Target target
    ) throws ProviderException {
        return entries(target.account(), ask(target.account(), (client, token) ->
                client.openChangeRequests(target.account().endpoint(), token, target.project())));
    }

    @NonNull
    public List<Entry> issues(
            @NonNull final Target target
    ) throws ProviderException {
        return entries(target.account(), ask(target.account(), (client, token) ->
                client.openIssues(target.account().endpoint(), token, target.project())));
    }

    /** Die offenen Requests aller Konten, neueste zuerst. Scheitert ein Konto, kommen die anderen trotzdem. */
    @NonNull
    public Overview mine() {
        final List<Entry> found = new ArrayList<>();
        final List<Account> failed = new ArrayList<>();
        for (final Account account : accounts.all()) {
            try {
                found.addAll(entries(account, ask(account, (client, token) ->
                        client.myChangeRequests(account.endpoint(), token, account.login()))));
            } catch (final ProviderException unreachable) {
                failed.add(account);
            }
        }
        found.sort(Comparator.comparingLong((Entry entry) -> entry.item().createdMillis()).reversed());
        return new Overview(found, failed);
    }

    /** Der Anbieter eines Kontos; leer, wenn es entfernt wurde. */
    @NonNull
    public Optional<ProviderType> provider(
            @NonNull final String accountId
    ) {
        return accounts.find(accountId).map(account -> account.endpoint().provider());
    }

    @NonNull
    public ForgeDetails details(
            @NonNull final String accountId,
            @NonNull final ForgeItem item
    ) throws ProviderException {
        final Account account = account(accountId);
        return ask(account, (client, token) -> client.details(account.endpoint(), token, item));
    }

    @NonNull
    public List<ForgeComment> comments(
            @NonNull final String accountId,
            @NonNull final ForgeItem item
    ) throws ProviderException {
        final Account account = account(accountId);
        return ask(account, (client, token) -> client.comments(account.endpoint(), token, item));
    }

    /** Standard-Branch und zulässige Arten zu mergen eines Repos. */
    @NonNull
    public ForgeSettings settings(
            @NonNull final Target target
    ) throws ProviderException {
        return ask(target.account(), (client, token) -> client.settings(target.account().endpoint(), token, target.project()));
    }

    /** Wie {@link #settings(Target)} für das Projekt eines Eintrags. */
    @NonNull
    public ForgeSettings settings(
            @NonNull final String accountId,
            @NonNull final ForgeItem item
    ) throws ProviderException {
        final Account account = account(accountId);
        return ask(account, (client, token) -> client.settings(account.endpoint(), token,
                new ForgeProject(item.project(), item.projectId())));
    }

    /**
     * Der Standard-Branch aus der zuletzt geladenen Repo-Liste, ohne Anfrage an den Server; leer, wenn das Repo dort nicht
     * vorkommt.
     */
    @NonNull
    public Optional<String> knownDefaultBranch(
            @NonNull final Target target
    ) {
        return cachedRepo(target.account(), target.project().path())
                .map(RemoteRepo::defaultBranch)
                .filter(branch -> !branch.isEmpty());
    }

    @NonNull
    public List<String> branches(
            @NonNull final Target target
    ) throws ProviderException {
        return ask(target.account(), (client, token) -> client.branches(target.account().endpoint(), token, target.project()));
    }

    @NonNull
    public Optional<String> branchHead(
            @NonNull final Target target,
            @NonNull final String branch
    ) throws ProviderException {
        return ask(target.account(), (client, token) ->
                client.branchHead(target.account().endpoint(), token, target.project(), branch));
    }

    @NonNull
    public Entry create(
            @NonNull final Target target,
            @NonNull final NewChangeRequest request
    ) throws ProviderException, ForgeRefusedException {
        return new Entry(target.account().id(), ask(target.account(), (client, token) ->
                client.create(target.account().endpoint(), token, target.project(), request)));
    }

    public void comment(
            @NonNull final String accountId,
            @NonNull final ForgeItem item,
            @NonNull final String body
    ) throws ProviderException, ForgeRefusedException {
        final Account account = account(accountId);
        ask(account, (client, token) -> {
            client.comment(account.endpoint(), token, item, body);
            return Boolean.TRUE;
        });
    }

    @NonNull
    public BranchCleanup merge(
            @NonNull final String accountId,
            @NonNull final ForgeItem item,
            @NonNull final MergeCommand command
    ) throws ProviderException, ForgeRefusedException {
        final Account account = account(accountId);
        return ask(account, (client, token) -> client.merge(account.endpoint(), token, item, command));
    }

    /** Das lokale Repo, dessen Remote {@code origin} dieses Projekt ist; leer, wenn es nicht geklont ist. */
    @NonNull
    public Optional<File> localClone(
            @NonNull final String accountId,
            @NonNull final ForgeItem item
    ) {
        final Optional<Account> account = accounts.find(accountId);
        if (account.isEmpty()) {
            return Optional.empty();
        }
        for (final LocalRepo repo : localRepos.scan(() -> false)) {
            final Optional<RemoteUrl> origin = localRepos.origin(repo);
            if (origin.isPresent()
                    && origin.get().host().equalsIgnoreCase(account.get().endpoint().hostname())
                    && origin.get().path().equalsIgnoreCase(item.project())) {
                return Optional.of(repo.directory());
            }
        }
        return Optional.empty();
    }

    /**
     * Der Auftrag, den Stand eines Requests in {@code clone} auszuchecken; leer, solange sein Quell-Branch unbekannt oder das
     * Konto weg ist.
     */
    @NonNull
    public Optional<RequestCheckout> checkout(
            @NonNull final String accountId,
            @NonNull final ForgeItem item,
            @NonNull final File clone
    ) {
        if (!item.changeRequest() || item.sourceBranch().isEmpty()) {
            return Optional.empty();
        }
        return accounts.find(accountId).map(account -> new RequestCheckout(clone, item.fromFork(), item.sourceBranch(),
                account.endpoint().provider() == ProviderType.GITLAB
                        ? "refs/merge-requests/" + item.number() + "/head" : "refs/pull/" + item.number() + "/head",
                item.headSha()));
    }

    /**
     * Eine Anfrage mit dem Token des Kontos.
     *
     * @param <R> womit sie außer einer {@link ProviderException} noch scheitern kann; bei lesenden Zugriffen nichts Geprüftes
     */
    private interface Request<T, R extends Exception> {

        T send(
                ForgeClient client,
                String token
        ) throws ProviderException, R;
    }

    private <T, R extends Exception> T ask(
            final Account account,
            final Request<T, R> request
    ) throws ProviderException, R {
        return withToken(account, token -> request.send(clients.apply(account.endpoint().provider()), token));
    }

    /**
     * Eine Anfrage, die nur den Token braucht, etwa an die CI ({@link CiRepository}).
     *
     * @param <R> womit sie außer einer {@link ProviderException} noch scheitern kann
     */
    interface TokenRequest<T, R extends Exception> {

        T send(
                String token
        ) throws ProviderException, R;
    }

    /** Führt {@code request} mit dem Token des Kontos aus und hält fest, ob der Anbieter ihn noch annimmt. */
    <T, R extends Exception> T withToken(
            @NonNull final Account account,
            @NonNull final TokenRequest<T, R> request
    ) throws ProviderException, R {
        final Optional<String> token;
        try {
            token = accounts.token(account.id());
        } catch (final VaultException unreadable) {
            throw new ProviderException(ProviderException.Kind.UNAUTHORIZED, "The token is unreadable", unreadable);
        }
        if (token.isEmpty()) {
            throw new ProviderException(ProviderException.Kind.UNAUTHORIZED, "No token stored for the account", null);
        }
        try {
            final T answer = request.send(token.get());
            if (account.status() == Account.Status.TOKEN_REJECTED) {
                accounts.markStatus(account.id(), Account.Status.ACTIVE);
            }
            return answer;
        } catch (final ProviderException failure) {
            if (failure.kind() == ProviderException.Kind.UNAUTHORIZED) {
                accounts.markStatus(account.id(), Account.Status.TOKEN_REJECTED);
            }
            throw failure;
        }
    }

    Account account(
            @NonNull final String accountId
    ) throws ProviderException {
        return accounts.find(accountId).orElseThrow(() ->
                new ProviderException(ProviderException.Kind.UNAUTHORIZED, "The account was removed", null));
    }

    /** Die Nummer aus der zuletzt geladenen Repo-Liste des Kontos, sonst leer. */
    private String projectId(
            final Account account,
            final String path
    ) {
        return cachedRepo(account, path).map(RemoteRepo::remoteId).orElse("");
    }

    private Optional<RemoteRepo> cachedRepo(
            final Account account,
            final String path
    ) {
        return remoteRepos.cached(account.id()).repos().stream()
                .filter(repo -> repo.fullPath().equalsIgnoreCase(path))
                .findFirst();
    }

    private static List<Entry> entries(
            final Account account,
            final List<ForgeItem> items
    ) {
        return items.stream().map(item -> new Entry(account.id(), item)).toList();
    }
}
