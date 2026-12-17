package de.lembergmax.gitmax.repository;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.model.LockTimeout;
import de.lembergmax.gitmax.domain.model.RepoPreferences;
import de.lembergmax.gitmax.domain.model.SettingsSnapshot;
import de.lembergmax.gitmax.storage.AppSettings;
import de.lembergmax.gitmax.storage.RepoSettingsStore;
import de.lembergmax.gitmax.storage.WorkspaceStore;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.LongSupplier;

/**
 * Sammelt die Einstellungen für eine Sicherung ein und spielt eine Sicherung wieder ein. Eingespielt wird ergänzend: Ordner
 * und Konten kommen dazu, vorhandene bleiben. Was die Oberfläche braucht (Sprache, App-Sperre), meldet {@link Result} zurück.
 * <p>
 * Nicht dabei: Token, SSH-Schlüssel und damit das Signieren von Commits, bekannte Server (eine fremde Datei dürfte sonst
 * einen Server-Schlüssel vorgeben), Verlauf.
 */
public final class SettingsTransfer {

    static final String THEME = "theme";
    static final String SYSTEM_COLORS = "systemColors";
    static final String WIFI_ONLY = "wifiOnly";
    static final String BACKGROUND_FETCH = "backgroundFetch";
    static final String BACKGROUND_MOBILE = "backgroundFetchOnMobile";
    static final String UPDATE_CHECK = "checkForUpdates";
    static final String AUTO_BACKUP = "autoBackup";
    static final String WRAP_LINES = "wrapLines";
    static final String MARKDOWN_PREVIEW = "markdownPreview";
    static final String APP_LOCK = "appLock";
    static final String LOCK_TIMEOUT = "appLockTimeout";
    static final String LANGUAGE = "language";

    private static final String TRUE = "true";
    private static final String FALSE = "false";

    /**
     * Was ein Einspielen noch von der Oberfläche verlangt.
     *
     * @param accountsAdded wie viele Konten dazugekommen sind und einen Token brauchen
     * @param language      Sprach-Kennung der Sicherung, leer für „wie das System“; fehlt, wenn die Datei keine nennt
     * @param lock          Zeitlimit, mit dem die App-Sperre eingeschaltet werden soll; fehlt, wenn die Sicherung keine hatte
     */
    public record Result(
            int accountsAdded,
            @NonNull Optional<String> language,
            @NonNull Optional<LockTimeout> lock
    ) {

        public Result {
            Objects.requireNonNull(language, "language");
            Objects.requireNonNull(lock, "lock");
        }
    }

    private final AppSettings settings;
    private final WorkspaceStore workspace;
    private final AccountRepository accounts;
    private final RepoSettingsStore repoSettings;
    private final Function<List<File>, List<File>> repoFinder;
    private final List<File> storageRoots;
    private final LongSupplier clock;

    /**
     * @param repoFinder   die Repos unter den Arbeitsordnern
     * @param storageRoots Wurzeln der Speicher; Pfade aus einer Datei, die unter keiner liegen, werden verworfen
     */
    public SettingsTransfer(
            @NonNull final AppSettings settings,
            @NonNull final WorkspaceStore workspace,
            @NonNull final AccountRepository accounts,
            @NonNull final RepoSettingsStore repoSettings,
            @NonNull final Function<List<File>, List<File>> repoFinder,
            @NonNull final List<File> storageRoots,
            @NonNull final LongSupplier clock
    ) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.workspace = Objects.requireNonNull(workspace, "workspace");
        this.accounts = Objects.requireNonNull(accounts, "accounts");
        this.repoSettings = Objects.requireNonNull(repoSettings, "repoSettings");
        this.repoFinder = Objects.requireNonNull(repoFinder, "repoFinder");
        this.storageRoots = List.copyOf(Objects.requireNonNull(storageRoots, "storageRoots"));
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Der jetzige Stand. Blockiert (sucht die Repos).
     *
     * @param language gewählte Sprache der App, leer für „wie das System“
     */
    @NonNull
    public SettingsSnapshot collect(
            @NonNull final String language
    ) {
        Objects.requireNonNull(language, "language");
        final List<File> roots = workspace.roots();
        final List<String> rootPaths = new ArrayList<>();
        for (final File root : roots) {
            rootPaths.add(root.getPath());
        }
        return new SettingsSnapshot(
                preferences(language),
                rootPaths,
                workspace.defaultTarget().map(File::getPath).orElse(""),
                accounts.all(),
                repoPreferences(roots));
    }

    /** Spielt eine Sicherung ein. Blockiert. */
    @NonNull
    public Result apply(
            @NonNull final SettingsSnapshot snapshot
    ) {
        Objects.requireNonNull(snapshot, "snapshot");
        final Map<String, String> preferences = snapshot.preferences();
        applyPreferences(preferences);
        applyWorkspace(snapshot.workspaceRoots(), snapshot.defaultRoot());
        final int added = accounts.addWithoutToken(snapshot.accounts());
        snapshot.repos().forEach(this::applyRepo);
        return new Result(added, Optional.ofNullable(preferences.get(LANGUAGE)), requestedLock(preferences));
    }

    private Map<String, String> preferences(
            final String language
    ) {
        final Map<String, String> preferences = new LinkedHashMap<>();
        preferences.put(THEME, settings.themeMode().name());
        preferences.put(SYSTEM_COLORS, text(settings.systemColors()));
        preferences.put(WIFI_ONLY, text(settings.wifiOnly()));
        preferences.put(BACKGROUND_FETCH, settings.backgroundFetch().name());
        preferences.put(BACKGROUND_MOBILE, text(settings.backgroundFetchOnMobileData()));
        preferences.put(UPDATE_CHECK, text(settings.checkForUpdates()));
        preferences.put(AUTO_BACKUP, text(settings.autoBackup()));
        preferences.put(WRAP_LINES, text(settings.wrapLines()));
        preferences.put(MARKDOWN_PREVIEW, text(settings.markdownPreview()));
        preferences.put(APP_LOCK, text(settings.appLock()));
        preferences.put(LOCK_TIMEOUT, settings.lockTimeout().name());
        preferences.put(LANGUAGE, language);
        return preferences;
    }

    private void applyPreferences(
            final Map<String, String> preferences
    ) {
        choice(preferences, THEME, AppSettings.ThemeMode.class).ifPresent(settings::setThemeMode);
        choice(preferences, BACKGROUND_FETCH, AppSettings.FetchInterval.class).ifPresent(settings::setBackgroundFetch);
        flag(preferences, SYSTEM_COLORS, settings::setSystemColors);
        flag(preferences, WIFI_ONLY, settings::setWifiOnly);
        flag(preferences, BACKGROUND_MOBILE, settings::setBackgroundFetchOnMobileData);
        flag(preferences, UPDATE_CHECK, settings::setCheckForUpdates);
        flag(preferences, AUTO_BACKUP, settings::setAutoBackup);
        flag(preferences, WRAP_LINES, settings::setWrapLines);
        flag(preferences, MARKDOWN_PREVIEW, settings::setMarkdownPreview);
    }

    /** Eine Sicherung darf die Sperre nur einschalten, nie ausschalten oder lockern. */
    private Optional<LockTimeout> requestedLock(
            final Map<String, String> preferences
    ) {
        if (settings.appLock() || !TRUE.equals(preferences.get(APP_LOCK))) {
            return Optional.empty();
        }
        return Optional.of(choice(preferences, LOCK_TIMEOUT, LockTimeout.class).orElse(LockTimeout.FIVE_MINUTES));
    }

    private void applyWorkspace(
            final List<String> roots,
            final String defaultRoot
    ) {
        for (final String path : roots) {
            storagePath(path).filter(File::isDirectory).ifPresent(workspace::addRoot);
        }
        storagePath(defaultRoot)
                .filter(folder -> workspace.roots().contains(folder))
                .ifPresent(workspace::setDefaultTarget);
    }

    private List<RepoPreferences> repoPreferences(
            final List<File> roots
    ) {
        final List<RepoPreferences> preferences = new ArrayList<>();
        for (final File repo : repoFinder.apply(roots)) {
            final RepoPreferences current = new RepoPreferences(
                    repo.getAbsolutePath(),
                    repoSettings.identity(repo).orElse(null),
                    repoSettings.updateStrategy(repo),
                    repoSettings.backgroundFetch(repo),
                    repoSettings.ciAlertSince(repo).isPresent());
            if (!current.isDefault()) {
                preferences.add(current);
            }
        }
        return preferences;
    }

    /** Das Repo muss noch nicht da sein: Wird es an dieselbe Stelle geklont, gelten die Einstellungen wieder. */
    private void applyRepo(
            final RepoPreferences preferences
    ) {
        final Optional<File> location = storagePath(preferences.path());
        if (location.isEmpty()) {
            return;
        }
        final File repo = location.get();
        if (preferences.identity() != null) {
            repoSettings.setIdentity(repo, preferences.identity());
        }
        repoSettings.setUpdateStrategy(repo, preferences.strategy());
        repoSettings.setBackgroundFetch(repo, preferences.backgroundFetch());
        if (preferences.ciAlert() && repoSettings.ciAlertSince(repo).isEmpty()) {
            // Ab jetzt: Was vor dem Einspielen scheiterte, wird nicht nachgemeldet.
            repoSettings.enableCiAlert(repo, clock.getAsLong());
        }
    }

    /** Ein absoluter Pfad ohne Umwege unterhalb des Speichers; alles andere ist leer. */
    private Optional<File> storagePath(
            final String path
    ) {
        final File file = new File(path);
        final boolean plain = file.isAbsolute() && file.toPath().normalize().equals(file.toPath());
        final boolean stored = storageRoots.stream()
                .anyMatch(root -> !file.equals(root) && file.toPath().startsWith(root.toPath()));
        return plain && stored ? Optional.of(file) : Optional.empty();
    }

    private static <E extends Enum<E>> Optional<E> choice(
            final Map<String, String> preferences,
            final String name,
            final Class<E> type
    ) {
        for (final E value : type.getEnumConstants()) {
            if (value.name().equals(preferences.get(name))) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }

    private static void flag(
            final Map<String, String> preferences,
            final String name,
            final Consumer<Boolean> setter
    ) {
        final String value = preferences.get(name);
        if (TRUE.equals(value) || FALSE.equals(value)) {
            setter.accept(TRUE.equals(value));
        }
    }

    private static String text(
            final boolean value
    ) {
        return value ? TRUE : FALSE;
    }
}
