package de.lembergmax.gitmax.domain.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import org.junit.Test;

public final class MergeCommandTest {

    @Test
    public void aMergeNeedsTheCommitThatWasShown() {
        assertEquals("abc", new MergeCommand(MergeMethod.MERGE, "abc", false).expectedSha());
        assertThrows(IllegalArgumentException.class, () -> new MergeCommand(MergeMethod.MERGE, "", false));
    }
}
