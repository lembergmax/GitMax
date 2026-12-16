package de.lembergmax.gitmax.provider;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.model.AccountEndpoint;
import de.lembergmax.gitmax.domain.model.BranchCleanup;
import de.lembergmax.gitmax.domain.model.ForgeComment;
import de.lembergmax.gitmax.domain.model.ForgeDetails;
import de.lembergmax.gitmax.domain.model.ForgeItem;
import de.lembergmax.gitmax.domain.model.ForgeProject;
import de.lembergmax.gitmax.domain.model.ForgeSettings;
import de.lembergmax.gitmax.domain.model.MergeCommand;
import de.lembergmax.gitmax.domain.model.NewChangeRequest;
import de.lembergmax.gitmax.domain.model.ProviderType;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Liest Pull-/Merge-Requests, Issues, Prüfergebnisse und Kommentare eines Anbieters, legt Requests an, kommentiert und mergt.
 * Alle Methoden blockieren; der Token geht nur an die API-Adresse des Kontos. Es wird je Liste höchstens eine Seite gelesen.
 * Schreibende Zugriffe werden weder wiederholt noch weitergeleitet.
 */
public interface ForgeClient {

    @NonNull
    static ForgeClient forProvider(
            @NonNull final ProviderType provider
    ) {
        Objects.requireNonNull(provider, "provider");
        return provider == ProviderType.GITHUB ? new GithubForge() : new GitlabForge();
    }

    @NonNull
    List<ForgeItem> openChangeRequests(
            @NonNull AccountEndpoint endpoint,
            @NonNull String token,
            @NonNull ForgeProject project
    ) throws ProviderException;

    @NonNull
    List<ForgeItem> openIssues(
            @NonNull AccountEndpoint endpoint,
            @NonNull String token,
            @NonNull ForgeProject project
    ) throws ProviderException;

    /** Offene Requests aller Projekte, an denen {@code login} beteiligt ist oder die in eigenen Repos liegen. */
    @NonNull
    List<ForgeItem> myChangeRequests(
            @NonNull AccountEndpoint endpoint,
            @NonNull String token,
            @NonNull String login
    ) throws ProviderException;

    /** Branches, Spitze und Prüfergebnis eines Requests. */
    @NonNull
    ForgeDetails details(
            @NonNull AccountEndpoint endpoint,
            @NonNull String token,
            @NonNull ForgeItem item
    ) throws ProviderException;

    /** Das Gespräch, ältester Beitrag zuerst. */
    @NonNull
    List<ForgeComment> comments(
            @NonNull AccountEndpoint endpoint,
            @NonNull String token,
            @NonNull ForgeItem item
    ) throws ProviderException;

    /** Standard-Branch und zulässige Arten zu mergen. */
    @NonNull
    ForgeSettings settings(
            @NonNull AccountEndpoint endpoint,
            @NonNull String token,
            @NonNull ForgeProject project
    ) throws ProviderException;

    /** Namen der Branches auf dem Server (eine Seite). */
    @NonNull
    List<String> branches(
            @NonNull AccountEndpoint endpoint,
            @NonNull String token,
            @NonNull ForgeProject project
    ) throws ProviderException;

    /** Der Commit an der Spitze des Branches auf dem Server; leer, wenn es den Branch dort nicht gibt. */
    @NonNull
    Optional<String> branchHead(
            @NonNull AccountEndpoint endpoint,
            @NonNull String token,
            @NonNull ForgeProject project,
            @NonNull String branch
    ) throws ProviderException;

    /** Legt einen Request an und gibt ihn zurück. */
    @NonNull
    ForgeItem create(
            @NonNull AccountEndpoint endpoint,
            @NonNull String token,
            @NonNull ForgeProject project,
            @NonNull NewChangeRequest request
    ) throws ProviderException, ForgeRefusedException;

    /** Hängt einen allgemeinen Beitrag an das Gespräch eines Requests oder Issues. */
    void comment(
            @NonNull AccountEndpoint endpoint,
            @NonNull String token,
            @NonNull ForgeItem item,
            @NonNull String body
    ) throws ProviderException, ForgeRefusedException;

    /** Mergt den Request, aber nur, wenn seine Spitze noch {@link MergeCommand#expectedSha()} ist. */
    @NonNull
    BranchCleanup merge(
            @NonNull AccountEndpoint endpoint,
            @NonNull String token,
            @NonNull ForgeItem item,
            @NonNull MergeCommand command
    ) throws ProviderException, ForgeRefusedException;
}
