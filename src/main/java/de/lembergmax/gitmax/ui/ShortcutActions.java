package de.lembergmax.gitmax.ui;

/**
 * Die Aktionen der Kurzbefehle auf dem App-Symbol ({@code res/xml/shortcuts.xml}) und des Widgets. Sie kommen als Intent in
 * {@link MainActivity}. Der Intent ist von außen auslösbar; die Aktionen können darum nur Bildschirme oder einen Dialog öffnen und
 * „Alle aktualisieren“ anstoßen, nichts Zerstörendes, und committen oder pushen nie selbst. Die einzige Angabe, die sie tragen
 * (der Pfad eines Repos), gilt nur, wenn er genau ein Repo der Arbeitsordner nennt.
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

    /** Öffnet das Repo aus {@link #EXTRA_REPO}. */
    public static final String OPEN_REPO = "de.lembergmax.gitmax.action.OPEN_REPO";

    /** Öffnet für das Repo aus {@link #EXTRA_REPO} den Sync-Dialog, der immer erst nach Bestätigung startet. */
    public static final String SYNC_REPO = "de.lembergmax.gitmax.action.SYNC_REPO";

    /** Pfad des Repos zu {@link #OPEN_REPO} und {@link #SYNC_REPO}. */
    public static final String EXTRA_REPO = "de.lembergmax.gitmax.extra.REPO";

    private ShortcutActions() {
    }
}
