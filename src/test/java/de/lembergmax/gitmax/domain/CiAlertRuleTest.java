package de.lembergmax.gitmax.domain;

import static org.junit.Assert.assertEquals;

import de.lembergmax.gitmax.domain.model.CiRun;
import de.lembergmax.gitmax.domain.model.CiStatus;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.LongStream;

/** Die Regel, welcher rote Lauf gemeldet wird. */
public final class CiAlertRuleTest {

    private static final long SINCE = 1_000L;

    @Test
    public void onlyFailuresAfterSwitchingOnThatWereNotReportedCount() {
        final List<CiRun> runs = List.of(
                run(1, CiStatus.FAILED, SINCE + 5),
                run(2, CiStatus.PASSED, SINCE + 5),
                run(3, CiStatus.FAILED, SINCE),
                run(4, CiStatus.FAILED, SINCE - 500),
                run(5, CiStatus.FAILED, SINCE + 1),
                run(6, CiStatus.FAILED, SINCE + 9),
                run(7, CiStatus.CANCELLED, SINCE + 9),
                run(8, CiStatus.FAILED, 0));

        assertEquals(List.of(1L, 5L), ids(CiAlertRule.newFailures(runs, SINCE, Set.of(6L))));
    }

    @Test
    public void aRunListedTwiceIsReportedOnce() {
        final List<CiRun> runs = List.of(run(1, CiStatus.FAILED, SINCE + 5), run(1, CiStatus.FAILED, SINCE + 6));

        assertEquals(List.of(1L), ids(CiAlertRule.newFailures(runs, SINCE, Set.of())));
    }

    @Test
    public void rememberedRunsStayInOrderAndTheOldestGoFirst() {
        assertEquals(List.of(1L, 3L, 2L), CiAlertRule.remember(List.of(1L, 2L, 3L), List.of(2L)));

        final List<Long> many = LongStream.range(0, CiAlertRule.REMEMBERED).boxed().toList();
        final List<Long> kept = CiAlertRule.remember(many, List.of(9_000L, 9_001L));

        assertEquals(CiAlertRule.REMEMBERED, kept.size());
        assertEquals(Long.valueOf(2L), kept.get(0));
        assertEquals(Long.valueOf(9_001L), kept.get(kept.size() - 1));
    }

    private static CiRun run(
            final long id,
            final CiStatus status,
            final long updated
    ) {
        return new CiRun(id, id, "CI", "", "main", "abc", status, 0L, updated, "");
    }

    private static List<Long> ids(
            final List<CiRun> runs
    ) {
        final List<Long> ids = new ArrayList<>();
        runs.forEach(run -> ids.add(run.id()));
        return ids;
    }
}
