package de.lembergmax.gitmax.git.lfs;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.net.URI;
import java.util.Objects;

/**
 * Ein LFS-Server samt Anmeldung.
 *
 * @param url           Wurzel der Schnittstelle, ohne Schrägstrich am Ende, etwa {@code https://host/besitzer/repo.git/info/lfs}
 * @param authorization Kopfzeile {@code Authorization} des Kontos für diesen Host, {@code null} für anonymen Zugriff
 */
public record LfsEndpoint(
        @NonNull String url,
        @Nullable String authorization
) {

    public LfsEndpoint {
        Objects.requireNonNull(url, "url");
        final URI parsed = URI.create(url);
        if (parsed.getHost() == null || parsed.getScheme() == null) {
            throw new IllegalArgumentException("Not a web address: " + url);
        }
    }

    @NonNull
    String host() {
        return URI.create(url).getHost();
    }

    boolean isEncrypted() {
        return "https".equalsIgnoreCase(URI.create(url).getScheme());
    }

    /** Die Anmeldung darf nie in einem Protokoll oder einer Fehlermeldung landen. */
    @NonNull
    @Override
    public String toString() {
        return "LfsEndpoint[" + url + (authorization == null ? ", anonymous]" : ", signed in]");
    }
}
