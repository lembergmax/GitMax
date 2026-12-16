package de.lembergmax.gitmax.provider;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.model.AccountEndpoint;
import de.lembergmax.gitmax.domain.model.ForgeComment;
import de.lembergmax.gitmax.domain.model.ForgeDetails;
import de.lembergmax.gitmax.domain.model.ForgeItem;
import de.lembergmax.gitmax.domain.model.ForgeProject;
import de.lembergmax.gitmax.domain.model.ProviderType;

import java.util.List;
import java.util.Objects;

/**
 * Liest Pull-/Merge-Requests, Issues, Prüfergebnisse und Kommentare eines Anbieters. Alle Methoden blockieren; der Token geht
 * nur an die API-Adresse des Kontos. Es wird je Liste höchstens eine Seite gelesen.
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
}
