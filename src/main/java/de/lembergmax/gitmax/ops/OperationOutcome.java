package de.lembergmax.gitmax.ops;

/** Ergebnis eines erfolgreichen Vorgangs; die Oberfläche macht daraus Text. */
public enum OperationOutcome {

    CLONED,
    UP_TO_DATE,
    FAST_FORWARDED,
    MERGED,
    REBASED,
    SKIPPED_NO_UPSTREAM,
    SKIPPED_DETACHED,
    FETCHED,
    PUSHED,
    CREATED,
    /** Auf dem Branch des Requests. */
    CHECKED_OUT,
    /** Auf dem Branch des Requests, der eigene Commits behalten hat. */
    CHECKED_OUT_OWN_COMMITS,
    /** Losgelöst auf dem Stand eines Requests aus einem fremden Repo. */
    CHECKED_OUT_DETACHED,
    /** Die fehlenden LFS-Inhalte sind da. */
    LFS_LOADED,
    /** Committet, aktualisiert und gepusht, was anstand. */
    SYNCED;

    /** {@code true}, wenn der Vorgang sich nicht ausgeführt hat (kein Upstream, losgelöster HEAD). */
    public boolean isSkipped() {
        return this == SKIPPED_NO_UPSTREAM || this == SKIPPED_DETACHED;
    }
}
