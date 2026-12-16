package de.lembergmax.gitmax.domain.model;

/** Ergebnis der Prüfläufe an einem Commit. */
public enum CiState {
    /** Keine Prüfung eingerichtet oder keine gelaufen. */
    NONE,
    RUNNING,
    PASSED,
    FAILED,
    /** Der Token darf die Prüfungen nicht lesen oder die Abfrage scheiterte. */
    UNKNOWN
}
