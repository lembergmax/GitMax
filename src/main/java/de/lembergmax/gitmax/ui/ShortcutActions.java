package de.lembergmax.gitmax.ui;

/**
 * Die Aktionen der Kurzbefehle auf dem App-Symbol ({@code res/xml/shortcuts.xml}). Sie kommen als Intent in {@link MainActivity}.
 * Der Intent ist von außen auslösbar; die Aktionen können darum nur Bildschirme öffnen und „Alle aktualisieren“ anstoßen, nichts
 * Zerstörendes, und tragen keine Daten.
 */
public final class ShortcutActions {

    /** Öffnet „Lokal“ und aktualisiert alle Repos (wie „Alle aktualisieren“ im Menü). */
    public static final String UPDATE_ALL = "de.lembergmax.gitmax.action.UPDATE_ALL";

    /** Öffnet „Entdecken“. */
    public static final String OPEN_DISCOVER = "de.lembergmax.gitmax.action.OPEN_DISCOVER";

    /** Öffnet „Aktivität“. */
    public static final String OPEN_ACTIVITY = "de.lembergmax.gitmax.action.OPEN_ACTIVITY";

    /** Öffnet „Lokal“ mit den Repos, die hinterherhängen (Ziel der Benachrichtigung über Neues). */
    public static final String SHOW_BEHIND = "de.lembergmax.gitmax.action.SHOW_BEHIND";

    private ShortcutActions() {
    }
}
