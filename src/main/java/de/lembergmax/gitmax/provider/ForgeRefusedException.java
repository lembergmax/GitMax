package de.lembergmax.gitmax.provider;

import androidx.annotation.NonNull;

import java.util.Objects;

/**
 * Der Anbieter hat einen schreibenden Zugriff (anlegen, kommentieren, mergen) abgelehnt. Die Oberfläche bildet {@link #reason()}
 * auf einen verständlichen Text ab. Abgelehnte Token, Anfragelimits und Netzfehler sind dagegen {@link ProviderException}s.
 */
public final class ForgeRefusedException extends Exception {

    public enum Reason {
        /** Dem Token oder der Rolle fehlt das Recht (auch ein 404, das der Anbieter dafür antwortet). */
        NO_PERMISSION,
        /** Für diesen Branch ist schon ein Request offen. */
        ALREADY_OPEN,
        /** Zwischen Quell- und Ziel-Branch liegt kein Commit. */
        NO_COMMITS,
        /** Das Projekt erlaubt keine Entwürfe. */
        DRAFT_UNSUPPORTED,
        /** Quell- oder Ziel-Branch gibt es auf dem Server nicht. */
        BRANCH_UNKNOWN,
        /** Der Branch hat sich geändert, seit er angezeigt wurde. */
        HEAD_CHANGED,
        /** Konflikt, fehlende Prüfung, fehlende Zustimmung oder Entwurf. */
        NOT_MERGEABLE,
        /** Die gewählte Art zu mergen ist im Projekt abgeschaltet. */
        METHOD_NOT_ALLOWED,
        /** Alles andere; {@link ForgeRefusedException#detail()} nennt, was der Server sagt. */
        REJECTED
    }

    private final Reason reason;
    private final String detail;

    public ForgeRefusedException(
            @NonNull final Reason reason,
            @NonNull final String context,
            @NonNull final String detail
    ) {
        super(context + ": refused (" + reason + ")" + (detail.isEmpty() ? "" : " " + detail));
        this.reason = Objects.requireNonNull(reason, "reason");
        this.detail = Objects.requireNonNull(detail, "detail");
    }

    @NonNull
    public Reason reason() {
        return reason;
    }

    /** Was der Server dazu sagt, ohne Token und gekürzt; fremder Text, leer wenn er nichts sagt. */
    @NonNull
    public String detail() {
        return detail;
    }
}
