package de.lembergmax.gitmax.domain.model;

/** Was nach einem Merge mit dem Quell-Branch auf dem Server geschah. */
public enum BranchCleanup {

    /** Das Löschen war nicht verlangt. */
    NONE,
    DELETED,
    /** Der Server löscht ihn selbst (GitLab tut das erst nach der Antwort). */
    REQUESTED,
    /** Gemergt, aber der Branch ließ sich nicht löschen. */
    FAILED
}
