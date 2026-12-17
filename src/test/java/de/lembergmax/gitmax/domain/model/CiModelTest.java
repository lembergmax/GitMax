package de.lembergmax.gitmax.domain.model;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

/** Überschrift und Kurzform eines Laufs und was die Zustände zulassen. */
public final class CiModelTest {

    @Test
    public void aRunIsHeadedByTitleThenWorkflowThenNumber() {
        assertEquals("Titel", run(5L, 7L, "CI", "Titel", "abc").headline());
        assertEquals("CI", run(5L, 7L, "CI", "", "abc").headline());
        assertEquals("#7", run(5L, 7L, "", "", "abc").headline());
        assertEquals("#5", run(5L, 0L, "", "", "abc").headline());
    }

    @Test
    public void theCommitIsShortenedOnlyWhenItIsLonger() {
        assertEquals("0123456", run(1L, 1L, "", "", "0123456789").shortSha());
        assertEquals("abc", run(1L, 1L, "", "", "abc").shortSha());
    }

    @Test
    public void onlyStoppedStatesCanBeRestartedAndOnlyOpenOnesArePending() {
        assertEquals(List.of(CiStatus.FAILED, CiStatus.CANCELLED),
                Arrays.stream(CiStatus.values()).filter(CiStatus::canRestart).toList());
        assertEquals(List.of(CiStatus.QUEUED, CiStatus.RUNNING),
                Arrays.stream(CiStatus.values()).filter(CiStatus::isPending).toList());
    }

    private static CiRun run(
            final long id,
            final long number,
            final String workflow,
            final String title,
            final String sha
    ) {
        return new CiRun(id, number, workflow, title, "main", sha, CiStatus.PASSED, 0L, 0L, "");
    }
}
