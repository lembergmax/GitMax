package de.lembergmax.gitmax.domain.model;

import androidx.annotation.NonNull;

import java.util.Objects;

/**
 * Ein offener Pull-/Merge-Request oder ein Issue bei einem Anbieter. Alle Texte stammen von anderen Menschen und werden nur
 * als reiner Text angezeigt.
 *
 * @param changeRequest {@code true} für Pull-/Merge-Request, {@code false} für Issue
 * @param project       das Projekt, etwa {@code besitzer/repo} oder {@code gruppe/unter/projekt}
 * @param projectId     Nummer des Projekts beim Anbieter, leer wenn unbekannt
 * @param number        Nummer innerhalb des Projekts
 * @param sourceBranch  Quell-Branch, leer wenn (noch) unbekannt
 * @param targetBranch  Ziel-Branch, leer wenn (noch) unbekannt
 * @param headSha       Commit an der Spitze, leer wenn (noch) unbekannt
 * @param fromFork      der Quell-Branch liegt in einem anderen Repo
 */
public record ForgeItem(
        boolean changeRequest,
        @NonNull String project,
        @NonNull String projectId,
        long number,
        @NonNull String title,
        @NonNull String author,
        @NonNull String body,
        boolean draft,
        long createdMillis,
        @NonNull String webUrl,
        @NonNull String sourceBranch,
        @NonNull String targetBranch,
        @NonNull String headSha,
        boolean fromFork
) {

    public ForgeItem {
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(author, "author");
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(webUrl, "webUrl");
        Objects.requireNonNull(sourceBranch, "sourceBranch");
        Objects.requireNonNull(targetBranch, "targetBranch");
        Objects.requireNonNull(headSha, "headSha");
    }
}
