package de.lembergmax.gitmax.domain.model;

import androidx.annotation.NonNull;

/** Wodurch ein Branch an einen früheren Stand kam, gelesen aus der Meldung des Reflogs. */
public enum ReflogAction {
    COMMIT,
    FIRST_COMMIT,
    AMEND,
    MERGE,
    PULL,
    RESET,
    REBASE,
    REVERT,
    CHERRY_PICK,
    CLONE,
    CHECKOUT,
    BRANCH_CREATED,
    /** Der Stand vor dem ältesten Eintrag: Er hat selbst keine Meldung. */
    BEFORE,
    /** Unbekannte Meldung; sie wird unverändert gezeigt. */
    OTHER;

    /**
     * Ordnet eine Meldung ein, wie Git und JGit sie schreiben. JGit meldet ein Zurücksetzen als
     * {@code <Ziel>: updating HEAD}, Git als {@code reset: moving to <Ziel>}.
     */
    @NonNull
    public static ReflogAction of(
            @NonNull final String comment
    ) {
        if (comment.startsWith("commit (initial)")) {
            return FIRST_COMMIT;
        }
        if (comment.startsWith("commit (amend)")) {
            return AMEND;
        }
        if (comment.startsWith("commit")) {
            return COMMIT;
        }
        if (comment.startsWith("reset") || comment.endsWith(": updating HEAD")) {
            return RESET;
        }
        if (comment.startsWith("merge")) {
            return MERGE;
        }
        if (comment.startsWith("pull")) {
            return PULL;
        }
        if (comment.startsWith("rebase")) {
            return REBASE;
        }
        if (comment.startsWith("revert")) {
            return REVERT;
        }
        if (comment.startsWith("cherry-pick")) {
            return CHERRY_PICK;
        }
        if (comment.startsWith("clone")) {
            return CLONE;
        }
        if (comment.startsWith("checkout")) {
            return CHECKOUT;
        }
        if (comment.startsWith("branch")) {
            return BRANCH_CREATED;
        }
        return OTHER;
    }
}
