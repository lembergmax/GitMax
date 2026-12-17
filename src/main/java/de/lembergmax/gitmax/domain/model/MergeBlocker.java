package de.lembergmax.gitmax.domain.model;

/** Was laut Anbieter dem Mergen eines Requests gerade im Weg steht. */
public enum MergeBlocker {

    NONE,
    /** Die Branches widersprechen sich. */
    CONFLICT,
    /** Vorgeschriebene Prüfungen sind nicht bestanden. */
    CHECKS,
    /** Eine Zustimmung oder eine erledigte Diskussion fehlt. */
    REVIEW,
    /** Der Quell-Branch liegt hinter dem Ziel-Branch. */
    BEHIND,
    DRAFT,
    /** Der Anbieter prüft noch. */
    PENDING,
    /** Regeln des Projekts verbieten es, ohne dass der Anbieter Genaueres sagt. */
    BLOCKED
}
