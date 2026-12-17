package de.lembergmax.gitmax.ui.releases;

import android.os.Bundle;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.ReleaseAddress;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.repository.ReleaseRepository;

import java.io.File;
import java.util.Objects;
import java.util.Optional;

/** Die Argumente der Release-Liste; sie nennen nur, welches Repo gemeint ist, nie ein Token. */
public final class ReleaseArguments {

    private static final String DIRECTORY = "directory";
    private static final String ACCOUNT = "account";
    private static final String PROVIDER = "provider";
    private static final String PATH = "path";
    private static final String PROJECT_ID = "projectId";

    private ReleaseArguments() {
    }

    /** Ein geklontes Repo: Wo es zu Hause ist, steht an seinem Remote. */
    @NonNull
    public static Bundle forDirectory(
            @NonNull final File directory
    ) {
        final Bundle bundle = new Bundle();
        bundle.putString(DIRECTORY, directory.getAbsolutePath());
        return bundle;
    }

    /** Ein Repo aus der Liste eines Kontos. */
    @NonNull
    public static Bundle forAccountRepo(
            @NonNull final String accountId,
            @NonNull final ProviderType provider,
            @NonNull final String path,
            @NonNull final String projectId
    ) {
        final Bundle bundle = new Bundle();
        bundle.putString(ACCOUNT, Objects.requireNonNull(accountId, "accountId"));
        bundle.putString(PROVIDER, provider.name());
        bundle.putString(PATH, Objects.requireNonNull(path, "path"));
        bundle.putString(PROJECT_ID, Objects.requireNonNull(projectId, "projectId"));
        return bundle;
    }

    /** Ein öffentliches Repo, ohne Konto. */
    @NonNull
    public static Bundle forPublic(
            @NonNull final ReleaseAddress address
    ) {
        return forAccountRepo("", address.provider(), address.path(), "");
    }

    @NonNull
    static Optional<File> directory(
            @NonNull final Bundle bundle
    ) {
        return Optional.ofNullable(bundle.getString(DIRECTORY)).map(File::new);
    }

    /** Das Repo der Argumente; leer, wenn sie nur einen Ordner nennen. */
    @NonNull
    static Optional<ReleaseRepository.Source> source(
            @NonNull final Bundle bundle
    ) {
        final String provider = bundle.getString(PROVIDER);
        if (provider == null) {
            return Optional.empty();
        }
        return Optional.of(new ReleaseRepository.Source(bundle.getString(ACCOUNT, ""), ProviderType.valueOf(provider),
                bundle.getString(PATH, ""), bundle.getString(PROJECT_ID, "")));
    }
}
