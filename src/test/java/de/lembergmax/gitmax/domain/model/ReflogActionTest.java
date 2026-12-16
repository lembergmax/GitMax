package de.lembergmax.gitmax.domain.model;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public final class ReflogActionTest {

    @Test
    public void theMessagesOfGitAndJgitAreSortedByTheirBeginning() {
        assertEquals(ReflogAction.COMMIT, ReflogAction.of("commit: Text"));
        assertEquals(ReflogAction.COMMIT, ReflogAction.of("commit (merge): Text"));
        assertEquals(ReflogAction.FIRST_COMMIT, ReflogAction.of("commit (initial): Text"));
        assertEquals(ReflogAction.AMEND, ReflogAction.of("commit (amend): Text"));
        assertEquals(ReflogAction.MERGE, ReflogAction.of("merge refs/heads/x: Fast-forward"));
        assertEquals(ReflogAction.PULL, ReflogAction.of("pull: Fast-forward"));
        assertEquals(ReflogAction.REBASE, ReflogAction.of("rebase finished: refs/heads/main onto abc"));
        assertEquals(ReflogAction.REVERT, ReflogAction.of("revert: Revert \"x\""));
        assertEquals(ReflogAction.CHERRY_PICK, ReflogAction.of("cherry-pick: x"));
        assertEquals(ReflogAction.CLONE, ReflogAction.of("clone: from https://example.invalid/a.git"));
        assertEquals(ReflogAction.CHECKOUT, ReflogAction.of("checkout: moving from a to b"));
        assertEquals(ReflogAction.BRANCH_CREATED, ReflogAction.of("branch: Created from main"));
    }

    @Test
    public void bothSpellingsOfAResetAreRecognized() {
        assertEquals(ReflogAction.RESET, ReflogAction.of("HEAD~1: updating HEAD"));
        assertEquals(ReflogAction.RESET, ReflogAction.of("1234567890123456789012345678901234567890: updating HEAD"));
        assertEquals(ReflogAction.RESET, ReflogAction.of("reset: moving to origin/main"));
    }

    @Test
    public void anythingElseStaysAsItIs() {
        assertEquals(ReflogAction.OTHER, ReflogAction.of("storing head"));
        assertEquals(ReflogAction.OTHER, ReflogAction.of(""));
    }
}
