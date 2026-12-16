package de.lembergmax.gitmax.domain.model;

import androidx.annotation.NonNull;

import java.util.Objects;

/**
 * Ein Projekt beim Anbieter.
 *
 * @param path {@code besitzer/repo} oder {@code gruppe/projekt}
 * @param id   Nummer beim Anbieter, leer wenn unbekannt
 */
public record ForgeProject(
        @NonNull String path,
        @NonNull String id
) {

    public ForgeProject {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(id, "id");
    }
}
