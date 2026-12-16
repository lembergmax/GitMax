package de.lembergmax.gitmax.domain.model;

/**
 * Wie ein Request in den Ziel-Branch kommt. Die Reihenfolge ist die der Auswahl: Das Erste, was ein Projekt zulässt, ist
 * vorgewählt.
 */
public enum MergeMethod {

    MERGE,
    SQUASH,
    /** GitHub setzt die Commits neu auf („Rebase and merge“); bei GitLab rückt der Ziel-Branch nur vor (Fast-forward). */
    REBASE
}
