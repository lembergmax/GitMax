package de.lembergmax.gitmax.provider;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.model.AccountEndpoint;
import de.lembergmax.gitmax.domain.model.DownloadPlan;
import de.lembergmax.gitmax.domain.model.ForgeProject;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.domain.model.Release;
import de.lembergmax.gitmax.domain.model.ReleaseAsset;

import java.util.List;
import java.util.Objects;

/**
 * Liest die Releases eines Repos und sagt, wie eine ihrer Dateien zu laden ist. Ein leerer Token heißt ohne Anmeldung (öffentliche
 * Repos). Der Token geht nur an die API-Adresse des Kontos.
 */
public interface ReleaseClient {

    /** So viele Releases liefert {@link #releases} höchstens: eine Seite, die neuesten. */
    int PAGE = 50;

    @NonNull
    static ReleaseClient forProvider(
            @NonNull final ProviderType provider
    ) {
        Objects.requireNonNull(provider, "provider");
        return provider == ProviderType.GITHUB ? new GithubReleaseClient() : new GitlabReleaseClient();
    }

    /** Die neuesten Releases. Blockiert. */
    @NonNull
    List<Release> releases(
            @NonNull AccountEndpoint endpoint,
            @NonNull String token,
            @NonNull ForgeProject project
    ) throws ProviderException;

    /** Adresse und Kopfzeilen, mit denen diese Datei geladen wird. */
    @NonNull
    DownloadPlan plan(
            @NonNull AccountEndpoint endpoint,
            @NonNull String token,
            @NonNull ForgeProject project,
            @NonNull ReleaseAsset asset
    );
}
