package de.lembergmax.gitmax.ops;

import android.util.Log;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.CiAlertRule;
import de.lembergmax.gitmax.domain.model.CiRun;
import de.lembergmax.gitmax.domain.model.LocalRepo;
import de.lembergmax.gitmax.provider.ProviderException;
import de.lembergmax.gitmax.repository.CiRepository;
import de.lembergmax.gitmax.repository.LocalRepoRepository;
import de.lembergmax.gitmax.storage.RepoSettingsStore;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * „Bei rotem CI-Lauf benachrichtigen“: je Repo einschaltbar, geprüft während des Abrufs im Hintergrund. Die Prüfung liest nur
 * über die API des Anbieters, fasst die Repos nicht an und braucht deshalb weder Warteschlange noch Vordergrunddienst. Was
 * gemeldet ist, merkt sich {@link #markReported}; die Regel steht in {@link CiAlertRule}.
 */
public final class CiAlerts {

    private static final String LOG_TAG = "GitMaxCi";

    private final LocalRepoRepository repos;
    private final RepoSettingsStore settings;
    private final Supplier<CiRepository> ci;
    private final LongSupplier clock;

    public CiAlerts(
            @NonNull final LocalRepoRepository repos,
            @NonNull final RepoSettingsStore settings,
            @NonNull final Supplier<CiRepository> ci,
            @NonNull final LongSupplier clock
    ) {
        this.repos = Objects.requireNonNull(repos, "repos");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.ci = Objects.requireNonNull(ci, "ci");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public boolean isEnabled(
            @NonNull final File repo
    ) {
        return settings.ciAlertSince(repo).isPresent();
    }

    /** Schaltet die Meldung ein. Danach gehört {@link #recordPresent} auf einen Hintergrund-Thread. */
    public synchronized void enable(
            @NonNull final File repo
    ) {
        settings.enableCiAlert(repo, clock.getAsLong());
    }

    public synchronized void disable(
            @NonNull final File repo
    ) {
        settings.disableCiAlert(repo);
    }

    /**
     * Merkt die jetzt schon gescheiterten Läufe, damit nichts Altes gemeldet wird. Danach entscheiden nur noch die Kennungen:
     * Weicht die Uhr des Geräts von der des Servers ab, geht so kein neuer Lauf verloren. Scheitert die Abfrage, schützt
     * ersatzweise der Zeitpunkt des Einschaltens. Blockiert.
     */
    public void recordPresent(
            @NonNull final File repo
    ) {
        final OptionalLong since = settings.ciAlertSince(repo);
        if (since.isEmpty()) {
            return;
        }
        try {
            final Optional<CiRepository.Target> target = ci.get().target(repo);
            if (target.isPresent()) {
                final List<CiRun> present = ci.get().failedRuns(target.get());
                recordBaseline(repo, since.getAsLong(), present);
            }
        } catch (final ProviderException | RuntimeException unavailable) {
            Log.w(LOG_TAG, "Present CI runs unknown: " + unavailable.getClass().getSimpleName());
        }
    }

    /**
     * Fragt für jedes Repo mit eingeschalteter Meldung die gescheiterten Läufe ab. Fehler bleiben still; der nächste Durchgang
     * versucht es wieder. Blockiert.
     *
     * @param stopped wird zwischen den Repos geprüft
     * @return was zu melden ist; gemerkt wird es erst mit {@link #markReported}
     */
    @NonNull
    public List<CiAlert> check(
            @NonNull final BooleanSupplier stopped
    ) {
        final List<CiAlert> alerts = new ArrayList<>();
        // Ist ein Server nicht zu erreichen, wartet nicht jedes seiner Repos auf die Zeitüberschreitung.
        final Set<String> unreachable = new HashSet<>();
        for (final LocalRepo repo : repos.scan(stopped)) {
            if (stopped.getAsBoolean()) {
                break;
            }
            final File directory = repo.directory();
            final OptionalLong since = settings.ciAlertSince(directory);
            if (since.isPresent()) {
                check(directory, since.getAsLong(), unreachable).ifPresent(alerts::add);
            }
        }
        return alerts;
    }

    /** Merkt die gemeldeten Läufe, damit jeder nur einmal erscheint. */
    public void markReported(
            @NonNull final CiAlert alert
    ) {
        remember(alert.repo(), alert.since(), alert.runs());
    }

    private Optional<CiAlert> check(
            final File directory,
            final long since,
            final Set<String> unreachable
    ) {
        try {
            final Optional<CiRepository.Target> target = ci.get().target(directory);
            if (target.isEmpty() || unreachable.contains(target.get().accountId())) {
                return Optional.empty();
            }
            final List<CiRun> news;
            try {
                // Ohne festgehaltenen Stand trennt nur der Zeitpunkt des Einschaltens Altes von Neuem.
                final long after = settings.hasCiBaseline(directory) ? Long.MIN_VALUE : since;
                news = CiAlertRule.newFailures(ci.get().failedRuns(target.get()), after, settings.seenCiRuns(directory));
            } catch (final ProviderException failure) {
                if (failure.kind() == ProviderException.Kind.NETWORK) {
                    unreachable.add(target.get().accountId());
                }
                return Optional.empty();
            }
            return news.isEmpty() ? Optional.empty() : Optional.of(new CiAlert(directory, since, news));
        } catch (final RuntimeException broken) {
            // Ein einzelnes Repo darf weder die übrigen noch den Abruf danach verhindern.
            Log.w(LOG_TAG, "CI check failed: " + broken.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    private synchronized void recordBaseline(
            final File repo,
            final long since,
            final List<CiRun> present
    ) {
        if (settings.ciAlertSince(repo).equals(OptionalLong.of(since))) {
            remember(repo, since, present);
            settings.setCiBaseline(repo);
        }
    }

    /** Nur, solange die Meldung noch genau so eingeschaltet ist: Wer sie inzwischen ausgeschaltet hat, behält nichts zurück. */
    private synchronized void remember(
            final File repo,
            final long since,
            final List<CiRun> runs
    ) {
        if (settings.ciAlertSince(repo).equals(OptionalLong.of(since))) {
            settings.setSeenCiRuns(repo,
                    CiAlertRule.remember(settings.seenCiRuns(repo), runs.stream().map(CiRun::id).toList()));
        }
    }
}
