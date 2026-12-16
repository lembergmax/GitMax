package de.lembergmax.gitmax.domain.model;

/** Wo das Repo nach dem Auschecken eines Requests steht. */
public enum CheckoutResult {
    /** Auf dem Branch des Requests, auf dessen Stand. */
    BRANCH,
    /** Auf dem gleichnamigen Branch, der eigene Commits hat und deshalb nicht nachgezogen wurde. */
    OWN_COMMITS,
    /** Losgelöst auf dem Commit eines Requests aus einem fremden Repo. */
    DETACHED
}
