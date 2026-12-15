package de.lembergmax.gitmax.ops;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.domain.model.GitFailureKind;
import de.lembergmax.gitmax.git.GitProgress;

import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Prüft die Texte der Vorgänge in beiden Sprachen: Jede Art, jedes Ergebnis und jeder Fehler hat einen eigenen, vollständigen Text. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class OperationTextsTest {

    private final Context context = ApplicationProvider.getApplicationContext();

    @Test
    public void everyKindHasItsOwnText() {
        final Set<String> texts = new HashSet<>();
        for (final OperationKind kind : OperationKind.values()) {
            final String text = OperationTexts.kind(context, kind);
            assertFalse(kind.name(), text.isBlank());
            assertTrue(kind.name() + " doppelt", texts.add(text));
        }
    }

    @Test
    public void everyOutcomeHasItsOwnText() {
        final Set<String> texts = new HashSet<>();
        for (final OperationOutcome outcome : OperationOutcome.values()) {
            final String text = OperationTexts.outcome(context, outcome);
            assertFalse(outcome.name(), text.isBlank());
            assertTrue(outcome.name() + " doppelt", texts.add(text));
        }
    }

    @Test
    public void everyFailureKindHasAReadableText() {
        for (final GitFailureKind kind : GitFailureKind.values()) {
            final String text = OperationTexts.failure(context, new OperationEntry.Failure(kind, "technisch", List.of()));

            assertFalse(kind.name(), text.isBlank());
            assertFalse(kind.name() + " mit offenem Platzhalter", text.contains("%"));
            assertFalse("Die technische Meldung gehört nicht in den Text", text.contains("technisch"));
        }
    }

    @Test
    public void anInterruptedOperationHasItsOwnText() {
        final String interrupted = OperationTexts.failure(context,
                new OperationEntry.Failure(GitFailureKind.CANCELLED, OperationHistory.INTERRUPTED_MESSAGE, List.of()));
        final String cancelled = OperationTexts.failure(context,
                new OperationEntry.Failure(GitFailureKind.CANCELLED, "Cancelled", List.of()));

        assertNotEquals(cancelled, interrupted);
    }

    @Test
    public void conflictsNameHowManyFilesAreAffected() {
        final String one = OperationTexts.failure(context,
                new OperationEntry.Failure(GitFailureKind.CONFLICT, "x", List.of("a.txt")));
        final String two = OperationTexts.failure(context,
                new OperationEntry.Failure(GitFailureKind.CONFLICT, "x", List.of("a.txt", "b.txt")));
        final String none = OperationTexts.failure(context,
                new OperationEntry.Failure(GitFailureKind.CONFLICT, "x", List.of()));

        assertTrue(one.contains("1"));
        assertTrue(two.contains("2"));
        assertNotEquals(one, two);
        assertFalse(none.contains("1"));
    }

    @Test
    public void everyProgressPhaseHasItsOwnText() {
        final Set<String> texts = new HashSet<>();
        for (final GitProgress.Phase phase : GitProgress.Phase.values()) {
            final String text = OperationTexts.progress(context, new OperationEntry.Progress(phase, GitProgress.UNKNOWN));
            assertFalse(phase.name(), text.isBlank());
            assertTrue(phase.name() + " doppelt", texts.add(text));
        }
    }

    @Test
    public void aKnownFractionIsShownAsPercent() {
        final String text = OperationTexts.progress(context, new OperationEntry.Progress(GitProgress.Phase.RECEIVING, 0.42f));

        assertTrue(text, text.contains("42"));
    }

    @Test
    public void aFractionOverOneIsCappedAtOneHundredPercent() {
        final String text = OperationTexts.progress(context, new OperationEntry.Progress(GitProgress.Phase.RECEIVING, 1.7f));

        assertTrue(text, text.contains("100"));
    }

    @Test
    public void theAmountOfDataIsAppendedWhenKnown() {
        final String withAmount = OperationTexts.progress(context,
                new OperationEntry.Progress(GitProgress.Phase.RECEIVING, 0.5f, 3L * 1024 * 1024));
        final String without = OperationTexts.progress(context, new OperationEntry.Progress(GitProgress.Phase.RECEIVING, 0.5f));

        assertTrue(withAmount, withAmount.startsWith(without));
        assertTrue(withAmount, withAmount.length() > without.length());
        assertTrue(withAmount, withAmount.contains("MB"));
    }

    @Test
    public void statusFollowsTheStateOfTheOperation() {
        final OperationEntry queued = entry(OperationState.QUEUED, null, null, null);
        final OperationEntry connecting = entry(OperationState.RUNNING, null, null, null);
        final OperationEntry running = entry(OperationState.RUNNING, new OperationEntry.Progress(GitProgress.Phase.MERGING, 0.5f), null, null);
        final OperationEntry succeeded = entry(OperationState.SUCCEEDED, null, OperationOutcome.PUSHED, null);
        final OperationEntry succeededWithoutOutcome = entry(OperationState.SUCCEEDED, null, null, null);
        final OperationEntry failed = entry(OperationState.FAILED, null, null,
                new OperationEntry.Failure(GitFailureKind.AUTH, "x", List.of()));
        final OperationEntry failedWithoutReason = entry(OperationState.FAILED, null, null, null);
        final OperationEntry cancelled = entry(OperationState.CANCELLED, null, null,
                new OperationEntry.Failure(GitFailureKind.CANCELLED, "Cancelled", List.of()));

        assertEquals(context.getString(de.lembergmax.gitmax.R.string.op_queued), OperationTexts.status(context, queued));
        assertEquals(context.getString(de.lembergmax.gitmax.R.string.op_phase_connecting), OperationTexts.status(context, connecting));
        assertEquals(OperationTexts.progress(context, running.progress()), OperationTexts.status(context, running));
        assertEquals(OperationTexts.outcome(context, OperationOutcome.PUSHED), OperationTexts.status(context, succeeded));
        assertEquals("", OperationTexts.status(context, succeededWithoutOutcome));
        assertEquals(OperationTexts.failure(context, failed.failure()), OperationTexts.status(context, failed));
        assertEquals(context.getString(de.lembergmax.gitmax.R.string.op_failure_unknown), OperationTexts.status(context, failedWithoutReason));
        assertEquals(OperationTexts.failure(context, cancelled.failure()), OperationTexts.status(context, cancelled));
    }

    @Test
    @Config(sdk = 35, qualifiers = "de")
    public void germanHasItsOwnTextForEveryKindOutcomeAndFailure() {
        final Context german = ApplicationProvider.getApplicationContext();

        for (final OperationKind kind : OperationKind.values()) {
            assertFalse(kind.name(), OperationTexts.kind(german, kind).isBlank());
        }
        for (final OperationOutcome outcome : OperationOutcome.values()) {
            assertFalse(outcome.name(), OperationTexts.outcome(german, outcome).isBlank());
        }
        for (final GitFailureKind kind : GitFailureKind.values()) {
            assertFalse(kind.name(), OperationTexts.failure(german, new OperationEntry.Failure(kind, "x", List.of())).isBlank());
        }
        assertEquals("Klonen", OperationTexts.kind(german, OperationKind.CLONE));
    }

    private static OperationEntry entry(
            final OperationState state,
            final OperationEntry.Progress progress,
            final OperationOutcome outcome,
            final OperationEntry.Failure failure
    ) {
        return new OperationEntry(1L, OperationKind.UPDATE, "alpha", "/pfad/alpha", state, progress, outcome, failure, 1L, 2L, 3L);
    }
}
