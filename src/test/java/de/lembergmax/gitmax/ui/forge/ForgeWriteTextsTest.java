package de.lembergmax.gitmax.ui.forge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.domain.model.CiState;
import de.lembergmax.gitmax.domain.model.ForgeDetails;
import de.lembergmax.gitmax.domain.model.ForgeItem;
import de.lembergmax.gitmax.domain.model.ForgeSettings;
import de.lembergmax.gitmax.domain.model.MergeBlocker;
import de.lembergmax.gitmax.domain.model.MergeMethod;
import de.lembergmax.gitmax.domain.model.RequestState;
import de.lembergmax.gitmax.provider.ForgeRefusedException;
import de.lembergmax.gitmax.provider.ProviderException;

import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.util.List;

/** Prüft, dass jeder Grund einen verständlichen Satz hat und dass nie ein fremder oder das Ziel-Branch gelöscht wird. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class ForgeWriteTextsTest {

    private final Application app = ApplicationProvider.getApplicationContext();

    @Test
    public void everyRefusalHasASentence() {
        for (final ForgeRefusedException.Reason reason : ForgeRefusedException.Reason.values()) {
            for (final ForgeWriteTexts.Action action : ForgeWriteTexts.Action.values()) {
                for (final boolean gitlab : new boolean[]{true, false}) {
                    assertFalse(reason + " " + action, describe(reason, "", action, gitlab, MergeBlocker.NONE).isBlank());
                }
            }
        }
    }

    @Test
    public void theMissingRightDependsOnWhatWasTried() {
        final ForgeRefusedException.Reason reason = ForgeRefusedException.Reason.NO_PERMISSION;

        assertEquals(app.getString(R.string.forge_permission_create_github),
                describe(reason, "", ForgeWriteTexts.Action.CREATE, false, MergeBlocker.NONE));
        assertEquals(app.getString(R.string.forge_permission_comment_github),
                describe(reason, "", ForgeWriteTexts.Action.COMMENT, false, MergeBlocker.NONE));
        assertEquals(app.getString(R.string.forge_permission_merge_github),
                describe(reason, "", ForgeWriteTexts.Action.MERGE, false, MergeBlocker.NONE));
        assertEquals(app.getString(R.string.forge_permission_gitlab),
                describe(reason, "", ForgeWriteTexts.Action.MERGE, true, MergeBlocker.NONE));
        assertTrue(describe(reason, "protected branch", ForgeWriteTexts.Action.MERGE, false, MergeBlocker.NONE)
                .endsWith("protected branch"));
    }

    @Test
    public void whatTheServerSaysIsAppendedWhereNothingElseExplainsIt() {
        assertTrue(describe(ForgeRefusedException.Reason.REJECTED, "because", ForgeWriteTexts.Action.CREATE, false,
                MergeBlocker.NONE).endsWith("because"));
        assertTrue(describe(ForgeRefusedException.Reason.NOT_MERGEABLE, "because", ForgeWriteTexts.Action.MERGE, false,
                MergeBlocker.NONE).endsWith("because"));
        assertEquals(app.getString(R.string.forge_not_mergeable),
                describe(ForgeRefusedException.Reason.NOT_MERGEABLE, "", ForgeWriteTexts.Action.MERGE, false, MergeBlocker.NONE));
        assertEquals(app.getString(R.string.forge_refused_silent),
                describe(ForgeRefusedException.Reason.REJECTED, "", ForgeWriteTexts.Action.CREATE, false, MergeBlocker.NONE));
        assertEquals(app.getString(R.string.forge_blocker_review),
                describe(ForgeRefusedException.Reason.NOT_MERGEABLE, "x", ForgeWriteTexts.Action.MERGE, false, MergeBlocker.REVIEW));
    }

    @Test
    public void everyObstacleIsNamed() {
        for (final MergeBlocker blocker : MergeBlocker.values()) {
            assertEquals(blocker.name(), blocker == MergeBlocker.NONE,
                    ForgeWriteTexts.blocker(app, blocker, "main").isEmpty());
        }
        assertTrue(ForgeWriteTexts.blocker(app, MergeBlocker.BEHIND, "main").contains("main"));
    }

    @Test
    public void afterAnUnclearAnswerNothingIsRepeatedBlindly() {
        for (final ProviderException.Kind kind : List.of(ProviderException.Kind.NETWORK, ProviderException.Kind.SERVER,
                ProviderException.Kind.MALFORMED)) {
            assertEquals(app.getString(R.string.forge_uncertain),
                    ForgeWriteTexts.describe(app, new ProviderException(kind, "x", null)));
        }
        assertEquals(app.getString(R.string.error_unauthorized),
                ForgeWriteTexts.describe(app, new ProviderException(ProviderException.Kind.UNAUTHORIZED, "x", null)));
    }

    @Test
    public void onlyAnOwnBranchThatIsNeitherTargetNorDefaultIsOfferedForDeletion() {
        assertTrue(prompt("feature", "main", false, false, false).offersDelete());
        assertFalse(prompt("feature", "main", true, false, false).offersDelete());
        assertFalse(prompt("main", "release", false, false, false).offersDelete());
        assertFalse(prompt("release", "release", false, false, false).offersDelete());
        assertFalse(prompt("", "main", false, false, false).offersDelete());

        final MergePrompt server = prompt("feature", "main", false, true, false);
        assertFalse(server.offersDelete());
        assertEquals(MergePrompt.Note.SERVER_DELETES, server.note());
        assertEquals(MergePrompt.Note.REQUEST_DELETES, prompt("feature", "main", false, false, true).note());
        assertEquals(MergePrompt.Note.NONE, prompt("feature", "main", true, true, true).note());
    }

    @Test
    public void aPromptSurvivesBeingPacked() {
        final MergePrompt prompt = prompt("feature", "main", false, false, true);

        assertEquals(prompt, MergePrompt.from(prompt.toBundle()));
    }

    private static MergePrompt prompt(
            final String source,
            final String target,
            final boolean fork,
            final boolean serverDeletes,
            final boolean requestDeletes
    ) {
        final ForgeItem item = new ForgeItem(true, "a/b", "", 3L, "Titel", "", "", false, 0L, "", source, target, "abc", fork);
        return MergePrompt.of(new ForgeDetails(item, CiState.PASSED, RequestState.OPEN, MergeBlocker.NONE, requestDeletes),
                new ForgeSettings("main", List.of(MergeMethod.MERGE, MergeMethod.SQUASH), serverDeletes), true);
    }

    private String describe(
            final ForgeRefusedException.Reason reason,
            final String detail,
            final ForgeWriteTexts.Action action,
            final boolean gitlab,
            final MergeBlocker blocker
    ) {
        return ForgeWriteTexts.describe(app, new ForgeRefusedException(reason, "test", detail), action, gitlab, blocker, "main");
    }
}
