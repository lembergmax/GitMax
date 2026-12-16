package de.lembergmax.gitmax.domain.model;

import androidx.annotation.NonNull;

import java.util.Objects;

/**
 * Ein CI-Lauf: ein Workflow-Run bei GitHub, eine Pipeline bei GitLab. Alle Texte stammen vom Server und von anderen Menschen und
 * werden nur als reiner Text angezeigt.
 *
 * @param id            Kennung beim Anbieter
 * @param number        laufende Nummer, wie die Weboberfläche sie zeigt, 0 wenn unbekannt
 * @param workflow      Name des Workflows bzw. der Pipeline, leer wenn keiner vergeben ist
 * @param title         Commit- oder Request-Titel, leer wenn der Anbieter keinen nennt (GitLab)
 * @param branch        Branch oder Tag, leer wenn unbekannt
 * @param sha           gebauter Commit
 * @param status        Zustand
 * @param createdMillis Beginn, 0 wenn unbekannt
 * @param updatedMillis letzte Änderung, bei beendeten Läufen ihr Ende, 0 wenn unbekannt
 * @param webUrl        Seite des Laufs, leer wenn unbekannt
 */
public record CiRun(
        long id,
        long number,
        @NonNull String workflow,
        @NonNull String title,
        @NonNull String branch,
        @NonNull String sha,
        @NonNull CiStatus status,
        long createdMillis,
        long updatedMillis,
        @NonNull String webUrl
) {

    private static final int SHORT_SHA = 7;

    public CiRun {
        Objects.requireNonNull(workflow, "workflow");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(branch, "branch");
        Objects.requireNonNull(sha, "sha");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(webUrl, "webUrl");
    }

    /** Womit der Lauf überschrieben wird: Titel, sonst Name des Workflows, sonst seine Nummer. */
    @NonNull
    public String headline() {
        if (!title.isEmpty()) {
            return title;
        }
        return workflow.isEmpty() ? "#" + (number > 0L ? number : id) : workflow;
    }

    /** Der Commit in Kurzform. */
    @NonNull
    public String shortSha() {
        return sha.length() > SHORT_SHA ? sha.substring(0, SHORT_SHA) : sha;
    }
}
