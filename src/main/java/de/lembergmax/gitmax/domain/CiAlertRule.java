package de.lembergmax.gitmax.domain;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.model.CiRun;
import de.lembergmax.gitmax.domain.model.CiStatus;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Wann ein gescheiterter CI-Lauf gemeldet wird: jeder Lauf höchstens einmal, und nichts, was schon vor dem Einschalten
 * gescheitert war. Ein neu gestarteter Lauf behält beim Anbieter seine Kennung und wird deshalb nicht noch einmal gemeldet.
 */
public final class CiAlertRule {

    /** So viele Kennungen werden je Repo gemerkt; das sind deutlich mehr, als eine Abfrage liefert. */
    public static final int REMEMBERED = 200;

    private CiAlertRule() {
    }

    /**
     * @param runs    die zuletzt beendeten Läufe des Repos
     * @param since   nur später geänderte Läufe zählen, in Millisekunden; {@link Long#MIN_VALUE}, wenn {@code seen} schon alles
     *                Alte enthält und allein die Kennung entscheidet
     * @param seen    Kennungen der schon gemeldeten (oder beim Einschalten vorhandenen) Läufe
     * @return die neu gescheiterten Läufe, in der Reihenfolge von {@code runs}
     */
    @NonNull
    public static List<CiRun> newFailures(
            @NonNull final List<CiRun> runs,
            final long since,
            @NonNull final Set<Long> seen
    ) {
        Objects.requireNonNull(runs, "runs");
        Objects.requireNonNull(seen, "seen");
        final List<CiRun> news = new ArrayList<>();
        final Set<Long> counted = new LinkedHashSet<>(seen);
        for (final CiRun run : runs) {
            if (run.status() == CiStatus.FAILED && run.updatedMillis() > since && counted.add(run.id())) {
                news.add(run);
            }
        }
        return news;
    }

    /** Die gemerkten Kennungen samt {@code added}; wird es zu viel, fallen die ältesten weg. */
    @NonNull
    public static List<Long> remember(
            @NonNull final Collection<Long> seen,
            @NonNull final Collection<Long> added
    ) {
        final LinkedHashSet<Long> all = new LinkedHashSet<>(Objects.requireNonNull(seen, "seen"));
        for (final Long id : Objects.requireNonNull(added, "added")) {
            all.remove(id);
            all.add(id);
        }
        final List<Long> kept = new ArrayList<>(all);
        return List.copyOf(kept.subList(Math.max(0, kept.size() - REMEMBERED), kept.size()));
    }
}
