package de.lembergmax.gitmax.storage;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.lembergmax.gitmax.domain.model.Account;
import de.lembergmax.gitmax.domain.model.AccountEndpoint;
import de.lembergmax.gitmax.domain.model.CommitIdentity;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.domain.model.RepoPreferences;
import de.lembergmax.gitmax.domain.model.SettingsBackup;
import de.lembergmax.gitmax.domain.model.SettingsSnapshot;
import de.lembergmax.gitmax.domain.model.UpdateRequest;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Das Dateiformat der Sicherung (JSON). Die Datei liegt im öffentlichen Speicher und gilt beim Lesen als fremd: Server-Adressen
 * werden aus Anbieter und Host neu gebildet, nie übernommen, und unbrauchbare Einträge fallen weg.
 */
public final class SettingsBackupCodec {

    private static final String FORMAT = "gitmax-settings";
    private static final int VERSION = 1;
    /** Platzhalter, bis das Konto beim Übernehmen eine eigene Kennung bekommt. */
    private static final String PENDING_ID = "restored";

    private SettingsBackupCodec() {
    }

    @NonNull
    public static String encode(
            @NonNull final SettingsBackup backup
    ) {
        Objects.requireNonNull(backup, "backup");
        try {
            final JSONObject root = new JSONObject();
            root.put("format", FORMAT);
            root.put("version", VERSION);
            root.put("installId", backup.installId());
            root.put("savedAt", backup.savedAtMillis());
            root.put("content", content(backup.content()));
            return root.toString(2);
        } catch (final JSONException impossible) {
            throw new IllegalStateException("Settings cannot be serialized", impossible);
        }
    }

    @NonNull
    public static SettingsBackup decode(
            @NonNull final String text
    ) throws BackupFormatException {
        Objects.requireNonNull(text, "text");
        try {
            final JSONObject root = new JSONObject(text);
            if (!FORMAT.equals(root.optString("format"))) {
                throw notABackup();
            }
            if (root.getInt("version") > VERSION) {
                throw new BackupFormatException(BackupFormatException.Reason.NEWER_VERSION,
                        "The settings file has a newer format than this app understands");
            }
            final JSONObject content = root.getJSONObject("content");
            return new SettingsBackup(root.optString("installId"), root.optLong("savedAt"), snapshot(content));
        } catch (final JSONException malformed) {
            throw notABackup();
        }
    }

    /**
     * Nur der Inhalt, ohne Zeitpunkt und Installation: Zwei gleiche Stände ergeben denselben Text, woran sich erkennen lässt,
     * ob neu geschrieben werden muss.
     */
    @NonNull
    public static String fingerprint(
            @NonNull final SettingsSnapshot snapshot
    ) {
        Objects.requireNonNull(snapshot, "snapshot");
        try {
            return content(snapshot).toString();
        } catch (final JSONException impossible) {
            throw new IllegalStateException("Settings cannot be serialized", impossible);
        }
    }

    private static BackupFormatException notABackup() {
        return new BackupFormatException(BackupFormatException.Reason.NOT_A_BACKUP, "Not a GitMax settings file");
    }

    private static JSONObject content(
            final SettingsSnapshot snapshot
    ) throws JSONException {
        final JSONObject preferences = new JSONObject();
        for (final Map.Entry<String, String> entry : new TreeMap<>(snapshot.preferences()).entrySet()) {
            preferences.put(entry.getKey(), entry.getValue());
        }
        final JSONObject content = new JSONObject();
        content.put("preferences", preferences);
        content.put("workspaceRoots", new JSONArray(snapshot.workspaceRoots()));
        content.put("defaultRoot", snapshot.defaultRoot());
        content.put("accounts", accounts(snapshot.accounts()));
        content.put("repos", repos(snapshot.repos()));
        return content;
    }

    /** Bewusst Feld für Feld: Kennung, Zustand und API-Adresse gehören nicht in die Datei. */
    private static JSONArray accounts(
            final List<Account> accounts
    ) throws JSONException {
        final JSONArray array = new JSONArray();
        for (final Account account : accounts) {
            final JSONObject node = new JSONObject();
            node.put("provider", account.endpoint().provider().name());
            node.put("host", account.endpoint().host());
            node.put("insecure", account.endpoint().isInsecure());
            node.put("login", account.login());
            node.put("userId", account.userId());
            node.put("name", account.name());
            node.put("identityName", account.identity().name());
            node.put("identityEmail", account.identity().email());
            node.put("scopes", new JSONArray(account.scopes()));
            array.put(node);
        }
        return array;
    }

    private static JSONArray repos(
            final List<RepoPreferences> repos
    ) throws JSONException {
        final JSONArray array = new JSONArray();
        for (final RepoPreferences repo : repos) {
            final JSONObject node = new JSONObject();
            node.put("path", repo.path());
            if (repo.identity() != null) {
                node.put("identityName", repo.identity().name());
                node.put("identityEmail", repo.identity().email());
            }
            node.put("strategy", repo.strategy().name());
            node.put("backgroundFetch", repo.backgroundFetch());
            node.put("ciAlert", repo.ciAlert());
            array.put(node);
        }
        return array;
    }

    private static SettingsSnapshot snapshot(
            final JSONObject content
    ) {
        return new SettingsSnapshot(
                decodePreferences(content.optJSONObject("preferences")),
                strings(content.optJSONArray("workspaceRoots")),
                content.optString("defaultRoot"),
                decodeAccounts(content.optJSONArray("accounts")),
                decodeRepos(content.optJSONArray("repos")));
    }

    private static Map<String, String> decodePreferences(
            @Nullable final JSONObject node
    ) {
        final Map<String, String> preferences = new LinkedHashMap<>();
        if (node == null) {
            return preferences;
        }
        for (final Iterator<String> names = node.keys(); names.hasNext(); ) {
            final String name = names.next();
            preferences.put(name, node.optString(name));
        }
        return preferences;
    }

    private static List<String> strings(
            @Nullable final JSONArray array
    ) {
        final List<String> values = new ArrayList<>();
        for (int index = 0; array != null && index < array.length(); index += 1) {
            final String value = array.optString(index);
            if (!value.isBlank()) {
                values.add(value);
            }
        }
        return values;
    }

    private static List<Account> decodeAccounts(
            @Nullable final JSONArray array
    ) {
        final List<Account> accounts = new ArrayList<>();
        for (int index = 0; array != null && index < array.length(); index += 1) {
            final JSONObject node = array.optJSONObject(index);
            if (node != null) {
                decodeAccount(node).ifPresent(accounts::add);
            }
        }
        return accounts;
    }

    private static Optional<Account> decodeAccount(
            final JSONObject node
    ) {
        try {
            final ProviderType provider = ProviderType.valueOf(node.getString("provider"));
            final String host = node.getString("host");
            final String scheme = node.optBoolean("insecure") ? "http://" : "https://";
            final Optional<AccountEndpoint> endpoint = host.isBlank()
                    ? Optional.empty()
                    : AccountEndpoint.fromHostInput(provider, scheme + host);
            // Nur ein Host, der unverändert durch die Prüfung geht: kein Pfad, keine Zugangsdaten, keine Tricks.
            if (endpoint.isEmpty() || !endpoint.get().host().equals(host)) {
                return Optional.empty();
            }
            return Optional.of(new Account(
                    PENDING_ID,
                    endpoint.get(),
                    node.getString("login"),
                    node.getLong("userId"),
                    node.getString("name"),
                    new CommitIdentity(node.getString("identityName"), node.getString("identityEmail")),
                    strings(node.optJSONArray("scopes")),
                    Account.Status.SECRET_LOST));
        } catch (final JSONException | IllegalArgumentException unreadable) {
            return Optional.empty();
        }
    }

    private static List<RepoPreferences> decodeRepos(
            @Nullable final JSONArray array
    ) {
        final List<RepoPreferences> repos = new ArrayList<>();
        for (int index = 0; array != null && index < array.length(); index += 1) {
            final JSONObject node = array.optJSONObject(index);
            if (node != null && !node.optString("path").isBlank()) {
                repos.add(new RepoPreferences(
                        node.optString("path"),
                        decodeIdentity(node),
                        decodeStrategy(node.optString("strategy")),
                        node.optBoolean("backgroundFetch", true),
                        node.optBoolean("ciAlert")));
            }
        }
        return repos;
    }

    @Nullable
    private static CommitIdentity decodeIdentity(
            final JSONObject node
    ) {
        try {
            return new CommitIdentity(node.optString("identityName"), node.optString("identityEmail"));
        } catch (final IllegalArgumentException absentOrUnusable) {
            return null;
        }
    }

    private static UpdateRequest.Strategy decodeStrategy(
            final String stored
    ) {
        try {
            return UpdateRequest.Strategy.valueOf(stored);
        } catch (final IllegalArgumentException unknown) {
            return UpdateRequest.Strategy.MERGE;
        }
    }
}
