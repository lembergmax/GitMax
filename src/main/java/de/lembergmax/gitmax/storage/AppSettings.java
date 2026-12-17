package de.lembergmax.gitmax.storage;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.model.LockTimeout;

import java.util.Objects;
import java.util.Optional;

/**
 * Einstellungen der App als Ganzes (nicht je Repo oder Konto): Darstellung, Netzwerk und App-Sperre. Nichts davon ist geheim.
 * Unbekannte oder fehlende Werte fallen still auf den Standard zurück.
 */
public final class AppSettings {

    /** Wie das Farbschema gewählt wird. */
    public enum ThemeMode {
        /** Hell und Dunkel folgen dem System (Standard). */
        SYSTEM,
        LIGHT,
        DARK
    }

    /** Wie oft die App im Hintergrund abruft. */
    public enum FetchInterval {
        /** Gar nicht (Standard). */
        OFF(0),
        HOURLY(1),
        SIX_HOURS(6),
        DAILY(24);

        private final int hours;

        FetchInterval(
                final int hours
        ) {
            this.hours = hours;
        }

        /** Abstand in Stunden, 0 bei {@link #OFF}. */
        public int hours() {
            return hours;
        }
    }

    private static final String KEY_THEME = "settings.theme";
    private static final String KEY_BACKGROUND_FETCH = "settings.background_fetch";
    private static final String KEY_BACKGROUND_MOBILE = "settings.background_fetch_mobile";
    private static final String KEY_BACKGROUND_LAST = "settings.background_fetch_last";
    private static final String KEY_UPDATE_CHECK = "settings.update_check";
    private static final String KEY_UPDATE_LAST = "settings.update_check_last";
    private static final String KEY_SYSTEM_COLORS = "settings.system_colors";
    private static final String KEY_WIFI_ONLY = "settings.wifi_only";
    private static final String KEY_APP_LOCK = "settings.app_lock";
    private static final String KEY_LOCK_TIMEOUT = "settings.app_lock_timeout";
    private static final String KEY_LOCK_LOST = "settings.app_lock_lost";
    private static final String KEY_SIGN_COMMITS = "settings.sign_commits";
    private static final String KEY_SIGNING_KEY = "settings.signing_key";
    private static final String KEY_AUTO_BACKUP = "settings.auto_backup";
    // Die beiden Schalter des Viewers liegen seit jeher unter diesen Namen mit „1“ und „0“.
    private static final String KEY_WRAP_LINES = "viewer.wrap";
    private static final String KEY_MARKDOWN_PREVIEW = "viewer.markdown.preview";
    private static final String TRUE = "true";
    private static final String FALSE = "false";
    private static final String ON = "1";
    private static final String OFF = "0";

    private final KeyValueStore store;

    public AppSettings(
            @NonNull final KeyValueStore store
    ) {
        this.store = Objects.requireNonNull(store, "store");
    }

    @NonNull
    public ThemeMode themeMode() {
        final String raw = store.get(KEY_THEME).orElse("");
        for (final ThemeMode mode : ThemeMode.values()) {
            if (mode.name().equals(raw)) {
                return mode;
            }
        }
        return ThemeMode.SYSTEM;
    }

    public void setThemeMode(
            @NonNull final ThemeMode mode
    ) {
        store.put(KEY_THEME, Objects.requireNonNull(mode, "mode").name());
    }

    @NonNull
    public FetchInterval backgroundFetch() {
        final String raw = store.get(KEY_BACKGROUND_FETCH).orElse("");
        for (final FetchInterval interval : FetchInterval.values()) {
            if (interval.name().equals(raw)) {
                return interval;
            }
        }
        return FetchInterval.OFF;
    }

    public void setBackgroundFetch(
            @NonNull final FetchInterval interval
    ) {
        store.put(KEY_BACKGROUND_FETCH, Objects.requireNonNull(interval, "interval").name());
    }

    /** {@code true}, wenn der Abruf im Hintergrund auch mobile Daten benutzen darf; standardmäßig aus. */
    public boolean backgroundFetchOnMobileData() {
        return TRUE.equals(store.get(KEY_BACKGROUND_MOBILE).orElse(FALSE));
    }

    public void setBackgroundFetchOnMobileData(
            final boolean enabled
    ) {
        store.put(KEY_BACKGROUND_MOBILE, enabled ? TRUE : FALSE);
    }

    /** Wann der Abruf im Hintergrund zuletzt lief, in Millisekunden; 0, wenn noch nie. */
    public long lastBackgroundFetchMillis() {
        return millis(KEY_BACKGROUND_LAST);
    }

    public void setLastBackgroundFetchMillis(
            final long millis
    ) {
        store.put(KEY_BACKGROUND_LAST, Long.toString(millis));
    }

    /** {@code true}, wenn die App beim Start nach einer neuen Version suchen soll; standardmäßig an. */
    public boolean checkForUpdates() {
        return TRUE.equals(store.get(KEY_UPDATE_CHECK).orElse(TRUE));
    }

    public void setCheckForUpdates(
            final boolean enabled
    ) {
        store.put(KEY_UPDATE_CHECK, enabled ? TRUE : FALSE);
    }

    /** Wann zuletzt nach einer neuen Version gesucht wurde, in Millisekunden; 0, wenn noch nie. */
    public long lastUpdateCheckMillis() {
        return millis(KEY_UPDATE_LAST);
    }

    public void setLastUpdateCheckMillis(
            final long millis
    ) {
        store.put(KEY_UPDATE_LAST, Long.toString(millis));
    }

    private long millis(
            final String key
    ) {
        try {
            return Long.parseLong(store.get(key).orElse("0"));
        } catch (final NumberFormatException unreadable) {
            return 0L;
        }
    }

    /** {@code true}, wenn die Farben vom Hintergrundbild kommen (Android 12 und neuer); standardmäßig aus. */
    public boolean systemColors() {
        return TRUE.equals(store.get(KEY_SYSTEM_COLORS).orElse(FALSE));
    }

    public void setSystemColors(
            final boolean enabled
    ) {
        store.put(KEY_SYSTEM_COLORS, enabled ? TRUE : FALSE);
    }

    /** {@code true}, wenn Vorgänge bei gemessenem Netz (mobile Daten) erst nach einer Bestätigung laufen; standardmäßig aus. */
    public boolean wifiOnly() {
        return TRUE.equals(store.get(KEY_WIFI_ONLY).orElse(FALSE));
    }

    public void setWifiOnly(
            final boolean enabled
    ) {
        store.put(KEY_WIFI_ONLY, enabled ? TRUE : FALSE);
    }

    /** {@code true}, wenn die App vor dem Anzeigen nach Fingerabdruck oder Bildschirmsperre fragt; standardmäßig aus. */
    public boolean appLock() {
        return TRUE.equals(store.get(KEY_APP_LOCK).orElse(FALSE));
    }

    public void setAppLock(
            final boolean enabled
    ) {
        store.put(KEY_APP_LOCK, enabled ? TRUE : FALSE);
    }

    /** Wann nach dem Verlassen erneut gefragt wird; standardmäßig nach fünf Minuten. */
    @NonNull
    public LockTimeout lockTimeout() {
        final String raw = store.get(KEY_LOCK_TIMEOUT).orElse("");
        for (final LockTimeout timeout : LockTimeout.values()) {
            if (timeout.name().equals(raw)) {
                return timeout;
            }
        }
        return LockTimeout.FIVE_MINUTES;
    }

    public void setLockTimeout(
            @NonNull final LockTimeout timeout
    ) {
        store.put(KEY_LOCK_TIMEOUT, Objects.requireNonNull(timeout, "timeout").name());
    }

    /** {@code true}, wenn neue Commits mit einem SSH-Schlüssel signiert werden; standardmäßig aus. */
    public boolean signCommits() {
        return TRUE.equals(store.get(KEY_SIGN_COMMITS).orElse(FALSE));
    }

    public void setSignCommits(
            final boolean enabled
    ) {
        store.put(KEY_SIGN_COMMITS, enabled ? TRUE : FALSE);
    }

    /** Kennung des SSH-Schlüssels zum Signieren; leer, solange keiner gewählt ist. */
    @NonNull
    public Optional<String> signingKeyId() {
        return store.get(KEY_SIGNING_KEY);
    }

    public void setSigningKeyId(
            @NonNull final String id
    ) {
        store.put(KEY_SIGNING_KEY, Objects.requireNonNull(id, "id"));
    }

    /** {@code true}, wenn die Einstellungen von selbst in eine Datei gesichert werden; standardmäßig an. */
    public boolean autoBackup() {
        return TRUE.equals(store.get(KEY_AUTO_BACKUP).orElse(TRUE));
    }

    public void setAutoBackup(
            final boolean enabled
    ) {
        store.put(KEY_AUTO_BACKUP, enabled ? TRUE : FALSE);
    }

    /** {@code true}, wenn Viewer und Editor lange Zeilen umbrechen; standardmäßig an. */
    public boolean wrapLines() {
        return !OFF.equals(store.get(KEY_WRAP_LINES).orElse(ON));
    }

    public void setWrapLines(
            final boolean enabled
    ) {
        store.put(KEY_WRAP_LINES, enabled ? ON : OFF);
    }

    /** {@code true}, wenn der Viewer Markdown zuerst als Vorschau zeigt; standardmäßig an. */
    public boolean markdownPreview() {
        return !OFF.equals(store.get(KEY_MARKDOWN_PREVIEW).orElse(ON));
    }

    public void setMarkdownPreview(
            final boolean enabled
    ) {
        store.put(KEY_MARKDOWN_PREVIEW, enabled ? ON : OFF);
    }

    /** {@code true}, solange noch nicht gemeldet wurde, dass sich die Sperre ohne Bildschirmsperre ausgeschaltet hat. */
    public boolean appLockLost() {
        return TRUE.equals(store.get(KEY_LOCK_LOST).orElse(FALSE));
    }

    public void setAppLockLost(
            final boolean lost
    ) {
        store.put(KEY_LOCK_LOST, lost ? TRUE : FALSE);
    }
}
