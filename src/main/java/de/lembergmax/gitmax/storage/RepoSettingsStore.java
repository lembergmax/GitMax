package de.lembergmax.gitmax.storage;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.model.CommitIdentity;
import de.lembergmax.gitmax.domain.model.UpdateRequest;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Einstellungen je Repo, die nicht in dessen {@code .git/config} gehören: die Commit-Identität, die für
 * dieses Repo statt der des Kontos gilt, und die Update-Strategie. Schlüssel ist der Pfad des Repos.
 */
public final class RepoSettingsStore {

    private static final String IDENTITY_PREFIX = "repo.identity.";
    private static final String STRATEGY_PREFIX = "repo.strategy.";
    private static final String NO_BACKGROUND_PREFIX = "repo.no_background_fetch.";
    private static final String CI_ALERT_PREFIX = "repo.ci_alert.";
    private static final String CI_SEEN_PREFIX = "repo.ci_seen.";
    private static final String CI_BASELINE_PREFIX = "repo.ci_baseline.";

    private final KeyValueStore store;

    public RepoSettingsStore(
            @NonNull final KeyValueStore store
    ) {
        this.store = Objects.requireNonNull(store, "store");
    }

    /** Die für dieses Repo gewählte Identität; leer, wenn keine gewählt wurde oder sie unlesbar ist. */
    @NonNull
    public Optional<CommitIdentity> identity(
            @NonNull final File repo
    ) {
        final Optional<String> raw = store.get(IDENTITY_PREFIX + repo.getAbsolutePath());
        if (raw.isEmpty()) {
            return Optional.empty();
        }
        try {
            final JSONObject json = new JSONObject(raw.get());
            return Optional.of(new CommitIdentity(json.getString("name"), json.getString("email")));
        } catch (final JSONException | IllegalArgumentException unreadable) {
            return Optional.empty();
        }
    }

    public void setIdentity(
            @NonNull final File repo,
            @NonNull final CommitIdentity identity
    ) {
        try {
            final JSONObject json = new JSONObject();
            json.put("name", identity.name());
            json.put("email", identity.email());
            store.put(IDENTITY_PREFIX + repo.getAbsolutePath(), json.toString());
        } catch (final JSONException impossible) {
            throw new IllegalStateException("Identity cannot be serialized", impossible);
        }
    }

    /** Wie dieses Repo beim Aktualisieren zusammenführt; ohne Wahl {@link UpdateRequest.Strategy#MERGE}. */
    @NonNull
    public UpdateRequest.Strategy updateStrategy(
            @NonNull final File repo
    ) {
        final Optional<String> raw = store.get(STRATEGY_PREFIX + repo.getAbsolutePath());
        if (raw.isEmpty()) {
            return UpdateRequest.Strategy.MERGE;
        }
        try {
            return UpdateRequest.Strategy.valueOf(raw.get());
        } catch (final IllegalArgumentException unknown) {
            return UpdateRequest.Strategy.MERGE;
        }
    }

    public void setUpdateStrategy(
            @NonNull final File repo,
            @NonNull final UpdateRequest.Strategy strategy
    ) {
        store.put(STRATEGY_PREFIX + repo.getAbsolutePath(), strategy.name());
    }

    /** Ob der Abruf im Hintergrund dieses Repo mitnimmt; ohne Wahl ja. */
    public boolean backgroundFetch(
            @NonNull final File repo
    ) {
        return store.get(NO_BACKGROUND_PREFIX + repo.getAbsolutePath()).isEmpty();
    }

    public void setBackgroundFetch(
            @NonNull final File repo,
            final boolean enabled
    ) {
        if (enabled) {
            store.remove(NO_BACKGROUND_PREFIX + repo.getAbsolutePath());
        } else {
            store.put(NO_BACKGROUND_PREFIX + repo.getAbsolutePath(), "1");
        }
    }

    /** Seit wann rote CI-Läufe dieses Repos gemeldet werden, in Millisekunden; leer, wenn die Meldung aus ist (Standard). */
    @NonNull
    public OptionalLong ciAlertSince(
            @NonNull final File repo
    ) {
        final Optional<String> raw = store.get(CI_ALERT_PREFIX + repo.getAbsolutePath());
        if (raw.isEmpty()) {
            return OptionalLong.empty();
        }
        try {
            return OptionalLong.of(Long.parseLong(raw.get()));
        } catch (final NumberFormatException unreadable) {
            return OptionalLong.empty();
        }
    }

    /** Schaltet die Meldung ein; was früher gemerkt war, gilt nicht mehr. */
    public void enableCiAlert(
            @NonNull final File repo,
            final long since
    ) {
        store.remove(CI_SEEN_PREFIX + repo.getAbsolutePath());
        store.remove(CI_BASELINE_PREFIX + repo.getAbsolutePath());
        store.put(CI_ALERT_PREFIX + repo.getAbsolutePath(), Long.toString(since));
    }

    public void disableCiAlert(
            @NonNull final File repo
    ) {
        store.remove(CI_ALERT_PREFIX + repo.getAbsolutePath());
        store.remove(CI_SEEN_PREFIX + repo.getAbsolutePath());
        store.remove(CI_BASELINE_PREFIX + repo.getAbsolutePath());
    }

    /** Ob die beim Einschalten schon gescheiterten Läufe unter {@link #seenCiRuns} festgehalten sind. */
    public boolean hasCiBaseline(
            @NonNull final File repo
    ) {
        return store.get(CI_BASELINE_PREFIX + repo.getAbsolutePath()).isPresent();
    }

    public void setCiBaseline(
            @NonNull final File repo
    ) {
        store.put(CI_BASELINE_PREFIX + repo.getAbsolutePath(), "1");
    }

    /** Kennungen der CI-Läufe, die nicht (mehr) gemeldet werden, älteste zuerst. */
    @NonNull
    public Set<Long> seenCiRuns(
            @NonNull final File repo
    ) {
        final Set<Long> seen = new LinkedHashSet<>();
        for (final String id : store.get(CI_SEEN_PREFIX + repo.getAbsolutePath()).orElse("").split(",")) {
            try {
                seen.add(Long.parseLong(id));
            } catch (final NumberFormatException unreadable) {
                // Ein unlesbarer Eintrag zählt nicht; höchstens wird ein Lauf noch einmal gemeldet.
            }
        }
        return seen;
    }

    public void setSeenCiRuns(
            @NonNull final File repo,
            @NonNull final List<Long> seen
    ) {
        store.put(CI_SEEN_PREFIX + repo.getAbsolutePath(),
                seen.stream().map(String::valueOf).collect(Collectors.joining(",")));
    }

    /** Vergisst alles, was für dieses Repo gemerkt ist (nach dem Löschen vom Gerät); ein neuer Klon am selben Pfad beginnt frisch. */
    public void forget(
            @NonNull final File repo
    ) {
        store.remove(IDENTITY_PREFIX + repo.getAbsolutePath());
        store.remove(NO_BACKGROUND_PREFIX + repo.getAbsolutePath());
        store.remove(STRATEGY_PREFIX + repo.getAbsolutePath());
        disableCiAlert(repo);
    }
}
