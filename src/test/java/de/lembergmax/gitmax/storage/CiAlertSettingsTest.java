package de.lembergmax.gitmax.storage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.util.List;
import java.util.OptionalLong;
import java.util.Set;

/** Was je Repo zur Meldung über rote CI-Läufe gespeichert wird. */
public final class CiAlertSettingsTest {

    private final MemoryKeyValueStore values = new MemoryKeyValueStore();
    private final RepoSettingsStore settings = new RepoSettingsStore(values);
    private final File repo = new File("arbeit", "app");

    @Test
    public void theAlertIsOffUntilSwitchedOn() {
        assertEquals(OptionalLong.empty(), settings.ciAlertSince(repo));
        assertTrue(settings.seenCiRuns(repo).isEmpty());

        settings.enableCiAlert(repo, 1234L);

        assertEquals(OptionalLong.of(1234L), settings.ciAlertSince(repo));
        assertEquals(OptionalLong.empty(), settings.ciAlertSince(new File("arbeit", "andere")));
    }

    @Test
    public void seenRunsKeepTheirOrderAndSwitchingOnOrOffForgetsThem() {
        settings.enableCiAlert(repo, 1L);
        settings.setSeenCiRuns(repo, List.of(3L, 1L, 2L));
        assertEquals(List.of(3L, 1L, 2L), List.copyOf(settings.seenCiRuns(repo)));

        settings.enableCiAlert(repo, 2L);
        assertTrue(settings.seenCiRuns(repo).isEmpty());

        settings.setSeenCiRuns(repo, List.of(5L));
        settings.disableCiAlert(repo);
        assertTrue(settings.seenCiRuns(repo).isEmpty());
        assertFalse(settings.ciAlertSince(repo).isPresent());
    }

    @Test
    public void theRecordedStateLastsOnlyAsLongAsThisSwitchingOn() {
        settings.enableCiAlert(repo, 1L);
        assertFalse(settings.hasCiBaseline(repo));
        settings.setCiBaseline(repo);
        assertTrue(settings.hasCiBaseline(repo));

        settings.enableCiAlert(repo, 2L);
        assertFalse(settings.hasCiBaseline(repo));

        settings.setCiBaseline(repo);
        settings.disableCiAlert(repo);
        assertFalse(settings.hasCiBaseline(repo));
    }

    @Test
    public void forgettingARepoSwitchesItsAlertOff() {
        settings.enableCiAlert(repo, 1L);
        settings.setSeenCiRuns(repo, List.of(5L));
        settings.setCiBaseline(repo);

        settings.forget(repo);

        assertTrue(values.raw().isEmpty());
    }

    @Test
    public void unreadableValuesCountAsNothing() {
        settings.enableCiAlert(repo, 1L);
        settings.setSeenCiRuns(repo, List.of(5L));
        values.raw().replaceAll((key, value) -> key.startsWith("repo.ci_seen.") ? "x,7," : "gestern");

        assertFalse(settings.ciAlertSince(repo).isPresent());
        assertEquals(Set.of(7L), settings.seenCiRuns(repo));
    }
}
