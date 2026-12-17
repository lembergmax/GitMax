package de.lembergmax.gitmax.domain.model;

import androidx.annotation.NonNull;

import java.util.List;
import java.util.Objects;

/**
 * Was ein Projekt beim Anbieter für Requests vorgibt.
 *
 * @param defaultBranch         Standard-Branch, leer bei leerem Projekt
 * @param mergeMethods          zulässige Arten zu mergen, die vorgewählte zuerst
 * @param deletesMergedBranches der Server löscht den Quell-Branch nach dem Mergen von sich aus
 */
public record ForgeSettings(
        @NonNull String defaultBranch,
        @NonNull List<MergeMethod> mergeMethods,
        boolean deletesMergedBranches
) {

    public ForgeSettings {
        Objects.requireNonNull(defaultBranch, "defaultBranch");
        mergeMethods = List.copyOf(Objects.requireNonNull(mergeMethods, "mergeMethods"));
    }
}
