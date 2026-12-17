package de.lembergmax.gitmax.domain.model;

import androidx.annotation.NonNull;

import java.util.List;
import java.util.Objects;

/**
 * Ein Release eines Repos.
 *
 * @param tag             Tag, zu dem es gehört
 * @param name            Titel, leer wenn keiner vergeben ist
 * @param notes           Beschreibung als reiner Text, gekürzt wenn sie sehr lang ist
 * @param publishedMillis Veröffentlichung in Millisekunden seit 1970, 0 wenn unbekannt
 * @param prerelease      Vorabversion (nur GitHub)
 * @param draft           noch nicht veröffentlichter Entwurf (nur GitHub)
 * @param upcoming        Veröffentlichung liegt in der Zukunft (nur GitLab)
 * @param assets          die Dateien zum Laden
 */
public record Release(
        @NonNull String tag,
        @NonNull String name,
        @NonNull String notes,
        long publishedMillis,
        boolean prerelease,
        boolean draft,
        boolean upcoming,
        @NonNull List<ReleaseAsset> assets
) {

    public Release {
        Objects.requireNonNull(tag, "tag");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(notes, "notes");
        assets = List.copyOf(assets);
    }

    /** Der Titel, ohne Titel der Tag. */
    @NonNull
    public String title() {
        return name.isBlank() ? tag : name;
    }
}
