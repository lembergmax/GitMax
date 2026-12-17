package de.lembergmax.gitmax.domain.model;

/** Zustand eines CI-Laufs oder eines seiner Jobs (GitHub Actions, GitLab-Pipelines). */
public enum CiStatus {
    /** Wartet auf einen Runner oder auf seine Vorgänger. */
    QUEUED,
    RUNNING,
    PASSED,
    FAILED,
    CANCELLED,
    SKIPPED,
    /** Wartet auf eine Handlung von Menschen (manueller Job, Freigabe). */
    MANUAL,
    /** Der Anbieter meldet etwas, das GitMax nicht kennt. */
    UNKNOWN;

    /** Ob sich ein Neustart anbieten lässt: Es ist etwas gescheitert oder wurde abgebrochen. */
    public boolean canRestart() {
        return this == FAILED || this == CANCELLED;
    }

    /** Ob noch etwas passieren wird, ohne dass jemand eingreift. */
    public boolean isPending() {
        return this == QUEUED || this == RUNNING;
    }
}
