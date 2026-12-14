package de.lembergmax.gitmax.storage;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.lembergmax.gitmax.domain.CloneJournal;
import de.lembergmax.gitmax.domain.RemoteUrl;
import de.lembergmax.gitmax.domain.model.CloneRequest;

import org.eclipse.jgit.util.FileUtils;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * {@link CloneJournal} im {@link KeyValueStore}. Die Liste der laufenden und pausierten Klone überlebt einen Prozess-Tod;
 * {@link #cleanUpInterrupted(Predicate)} entscheidet beim Start, was davon fortsetzbar bleibt und was gelöscht wird.
 * Zu jedem Klon steht der Auftrag (Adresse, Branch, Tiefe, Submodule) im Journal, damit „Fortsetzen“ auch nach einem
 * Neustart der App denselben Klon wieder anstoßen kann.
 */
public final class PersistentCloneJournal implements CloneJournal {

    private static final String KEY_ENTRIES = "clone.journal.v2";
    // Frühere Fassung: nur die Pfade laufender Klone, ohne Auftrag. Solche Einträge lassen sich nicht fortsetzen.
    private static final String KEY_LEGACY = "clone.pending.v1";
    private static final String FIELD_TARGET = "target";
    private static final String FIELD_URL = "url";
    private static final String FIELD_BRANCH = "branch";
    private static final String FIELD_SHALLOW = "shallow";
    private static final String FIELD_SUBMODULES = "submodules";
    private static final String FIELD_PAUSED = "paused";

    private final KeyValueStore store;

    /** Ein Eintrag; ohne Auftrag ({@code request == null}) stammt er aus der früheren Fassung. */
    private record Entry(
            @NonNull String target,
            @Nullable CloneRequest request,
            boolean paused
    ) {
    }

    public PersistentCloneJournal(
            @NonNull final KeyValueStore store
    ) {
        this.store = Objects.requireNonNull(store, "store");
    }

    @Override
    public synchronized void begin(
            @NonNull final CloneRequest request
    ) {
        final Map<String, Entry> entries = load();
        final String target = request.target().getAbsolutePath();
        entries.put(target, new Entry(target, request, false));
        save(entries);
    }

    @Override
    public synchronized void end(
            @NonNull final File target
    ) {
        final Map<String, Entry> entries = load();
        if (entries.remove(target.getAbsolutePath()) != null) {
            save(entries);
        }
    }

    @Override
    public synchronized void pause(
            @NonNull final File target
    ) {
        final Map<String, Entry> entries = load();
        final Entry entry = entries.get(target.getAbsolutePath());
        if (entry != null && entry.request() != null) {
            entries.put(entry.target(), new Entry(entry.target(), entry.request(), true));
            save(entries);
        }
    }

    /** Der Auftrag des pausierten Klons in {@code target}, falls es einen gibt. */
    @NonNull
    public synchronized Optional<CloneRequest> pausedAt(
            @NonNull final File target
    ) {
        final Entry entry = load().get(target.getAbsolutePath());
        return entry != null && entry.paused() ? Optional.ofNullable(entry.request()) : Optional.empty();
    }

    /** Löscht einen pausierten Klon samt Ordner (Nutzer: „Verwerfen“). */
    public synchronized void discard(
            @NonNull final File target
    ) throws IOException {
        FileUtils.delete(target, FileUtils.RECURSIVE | FileUtils.SKIP_MISSING);
        end(target);
    }

    /**
     * Beim Start: Ein Klon, der beim Tod der App noch lief, bleibt als pausiert erhalten, wenn er sich fortsetzen lässt;
     * sonst wird sein Ordner gelöscht. Pausierte Klone, deren Ordner nicht mehr fortsetzbar ist (von Hand gelöscht),
     * verschwinden aus dem Journal.
     *
     * @param resumable sagt, ob in einem Ordner ein fortsetzbarer Klon liegt
     * @return die gelöschten Ordner
     */
    @NonNull
    public synchronized List<File> cleanUpInterrupted(
            @NonNull final Predicate<File> resumable
    ) {
        final List<File> removed = new ArrayList<>();
        final Map<String, Entry> kept = new LinkedHashMap<>();
        for (final Entry entry : load().values()) {
            final File folder = new File(entry.target());
            if (entry.request() != null && resumable.test(folder)) {
                kept.put(entry.target(), new Entry(entry.target(), entry.request(), true));
            } else if (!entry.paused()) {
                deleteFolder(folder, removed);
            }
        }
        store.remove(KEY_LEGACY);
        save(kept);
        return removed;
    }

    private static void deleteFolder(
            final File folder,
            final List<File> removed
    ) {
        try {
            FileUtils.delete(folder, FileUtils.RECURSIVE | FileUtils.SKIP_MISSING | FileUtils.IGNORE_ERRORS);
            removed.add(folder);
        } catch (final IOException cannotDelete) {
            // Bleibt liegen; der Nutzer kann den Ordner von Hand löschen.
        }
    }

    private Map<String, Entry> load() {
        final Map<String, Entry> entries = new LinkedHashMap<>();
        for (final String path : legacyPaths()) {
            entries.put(path, new Entry(path, null, false));
        }
        final String raw = store.get(KEY_ENTRIES).orElse("");
        if (raw.isBlank()) {
            return entries;
        }
        try {
            final JSONArray array = new JSONArray(raw);
            for (int index = 0; index < array.length(); index += 1) {
                final JSONObject json = array.optJSONObject(index);
                if (json != null) {
                    readEntry(json).ifPresent(entry -> entries.put(entry.target(), entry));
                }
            }
        } catch (final JSONException malformed) {
            return entries;
        }
        return entries;
    }

    private static Optional<Entry> readEntry(
            final JSONObject json
    ) {
        final String target = json.optString(FIELD_TARGET, "");
        if (target.isBlank()) {
            return Optional.empty();
        }
        final Optional<RemoteUrl> url = RemoteUrl.parse(json.optString(FIELD_URL, ""));
        final String branch = json.optString(FIELD_BRANCH, "");
        final CloneRequest request = url.map(parsed -> new CloneRequest(parsed, new File(target),
                branch.isBlank() ? null : branch, json.optBoolean(FIELD_SHALLOW, false),
                json.optBoolean(FIELD_SUBMODULES, false))).orElse(null);
        return Optional.of(new Entry(target, request, json.optBoolean(FIELD_PAUSED, false)));
    }

    private List<String> legacyPaths() {
        final List<String> paths = new ArrayList<>();
        final String raw = store.get(KEY_LEGACY).orElse("");
        if (raw.isBlank()) {
            return paths;
        }
        try {
            final JSONArray array = new JSONArray(raw);
            for (int index = 0; index < array.length(); index += 1) {
                final String path = array.optString(index, "");
                if (!path.isBlank()) {
                    paths.add(path);
                }
            }
        } catch (final JSONException malformed) {
            return new ArrayList<>();
        }
        return paths;
    }

    private void save(
            final Map<String, Entry> entries
    ) {
        store.remove(KEY_LEGACY);
        if (entries.isEmpty()) {
            store.remove(KEY_ENTRIES);
            return;
        }
        final JSONArray array = new JSONArray();
        try {
            for (final Entry entry : entries.values()) {
                array.put(toJson(entry));
            }
        } catch (final JSONException impossible) {
            throw new IllegalStateException("Clone journal cannot be serialized", impossible);
        }
        store.put(KEY_ENTRIES, array.toString());
    }

    private static JSONObject toJson(
            final Entry entry
    ) throws JSONException {
        final JSONObject json = new JSONObject();
        json.put(FIELD_TARGET, entry.target());
        json.put(FIELD_PAUSED, entry.paused());
        final CloneRequest request = entry.request();
        if (request != null) {
            json.put(FIELD_URL, request.url().toCanonicalUrl());
            if (request.branch() != null) {
                json.put(FIELD_BRANCH, request.branch());
            }
            json.put(FIELD_SHALLOW, request.shallow());
            json.put(FIELD_SUBMODULES, request.submodules());
        }
        return json;
    }
}
