package de.lembergmax.gitmax.domain.model;

/** Wann die App-Sperre nach dem Verlassen der App erneut fragt. Beim Start der App fragt sie immer. Die Werte stehen von streng nach locker. */
public enum LockTimeout {
    /** Schon beim kürzesten Verlassen. */
    IMMEDIATELY(0L),
    ONE_MINUTE(60_000L),
    /** Standard. */
    FIVE_MINUTES(300_000L),
    FIFTEEN_MINUTES(900_000L),
    /** Nur beim Start: Wie lange die App im Hintergrund war, zählt nicht. */
    APP_START(Long.MAX_VALUE);

    private final long millis;

    LockTimeout(
            final long millis
    ) {
        this.millis = millis;
    }

    /** Ob nach dieser Zeit im Hintergrund erneut gefragt wird. */
    public boolean isExceededBy(
            final long awayMillis
    ) {
        return awayMillis >= millis;
    }
}
