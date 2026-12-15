package de.lembergmax.gitmax.ops;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import de.lembergmax.gitmax.domain.RemoteUrl;
import de.lembergmax.gitmax.domain.model.CloneRequest;
import de.lembergmax.gitmax.domain.model.PushRequest;
import de.lembergmax.gitmax.domain.model.UpdateOutcome;
import de.lembergmax.gitmax.domain.model.UpdateRequest;
import de.lembergmax.gitmax.git.GitEngine;
import de.lembergmax.gitmax.git.GitProgress;

import org.junit.Test;

import java.io.File;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

/** Prüft, was die Fabriken für Vorgänge an der Engine aufrufen und welches Ergebnis sie daraus machen. */
public final class OperationsTest {

    private static final File REPO = new File("meine-repos/alpha");

    private final List<String> calls = new ArrayList<>();
    private UpdateOutcome updateOutcome = UpdateOutcome.UP_TO_DATE;

    private final GitEngine engine = (GitEngine) Proxy.newProxyInstance(
            GitEngine.class.getClassLoader(),
            new Class<?>[] {GitEngine.class},
            (proxy, method, arguments) -> {
                calls.add(method.getName());
                return method.getName().equals("update") ? updateOutcome : null;
            });

    @Test
    public void cloneCallsTheEngineAndNamesTheRepo() throws Exception {
        final RemoteUrl url = RemoteUrl.parse("https://github.com/max/alpha.git").orElseThrow();
        final File target = new File("ziel");

        final Operation operation = Operations.clone(new CloneRequest(url, target, null, false, false));

        assertEquals(OperationKind.CLONE, operation.kind());
        assertEquals(url.displayName(), operation.title());
        assertEquals(target, operation.directory());
        assertEquals(OperationOutcome.CLONED, operation.execute(engine, GitProgress.NONE));
        assertEquals(List.of("cloneRepository"), calls);
    }

    @Test
    public void fetchCallsTheEngine() throws Exception {
        final Operation operation = Operations.fetch(REPO);

        assertEquals(OperationKind.FETCH, operation.kind());
        assertEquals("alpha", operation.title());
        assertEquals(REPO, operation.directory());
        assertEquals(OperationOutcome.FETCHED, operation.execute(engine, GitProgress.NONE));
        assertEquals(List.of("fetch"), calls);
    }

    @Test
    public void pushCallsTheEngine() throws Exception {
        final Operation operation = Operations.push(new PushRequest(REPO, false, false));

        assertEquals(OperationKind.PUSH, operation.kind());
        assertEquals("alpha", operation.title());
        assertEquals(OperationOutcome.PUSHED, operation.execute(engine, GitProgress.NONE));
        assertEquals(List.of("push"), calls);
    }

    @Test
    public void pushRefCallsTheEngine() throws Exception {
        final Operation operation = Operations.pushRef(REPO, "origin", "refs/heads/main:refs/heads/main");

        assertEquals(OperationKind.PUSH, operation.kind());
        assertEquals(REPO, operation.directory());
        assertEquals(OperationOutcome.PUSHED, operation.execute(engine, GitProgress.NONE));
        assertEquals(List.of("pushRef"), calls);
    }

    @Test
    public void everyUpdateOutcomeBecomesTheMatchingOperationOutcome() throws Exception {
        final UpdateRequest request = new UpdateRequest(REPO, UpdateRequest.Strategy.MERGE, UpdateRequest.ConflictPolicy.ABORT, false);
        final Operation operation = Operations.update(request);
        assertEquals(OperationKind.UPDATE, operation.kind());
        assertEquals("alpha", operation.title());

        for (final UpdateOutcome outcome : UpdateOutcome.values()) {
            updateOutcome = outcome;

            assertEquals(OperationOutcome.valueOf(outcome.name()), operation.execute(engine, GitProgress.NONE));
        }
    }

    @Test
    public void createRepoRunsTheStepAndReportsCreated() throws Exception {
        final List<String> steps = new ArrayList<>();
        final File target = new File("neu");

        final Operation operation = Operations.createRepo("Neues Repo", target, (stepEngine, progress) -> steps.add("läuft"));

        assertEquals(OperationKind.CREATE, operation.kind());
        assertEquals("Neues Repo", operation.title());
        assertEquals(target, operation.directory());
        assertEquals(OperationOutcome.CREATED, operation.execute(engine, GitProgress.NONE));
        assertEquals(List.of("läuft"), steps);
    }

    @Test
    public void missingArgumentsAreRejectedUpFront() {
        assertThrows(NullPointerException.class, () -> Operations.clone(null));
        assertThrows(NullPointerException.class, () -> Operations.update(null));
        assertThrows(NullPointerException.class, () -> Operations.fetch(null));
        assertThrows(NullPointerException.class, () -> Operations.push(null));
        assertThrows(NullPointerException.class, () -> Operations.pushRef(null, "origin", "x"));
        assertThrows(NullPointerException.class, () -> Operations.pushRef(REPO, null, "x"));
        assertThrows(NullPointerException.class, () -> Operations.pushRef(REPO, "origin", null));
        assertThrows(NullPointerException.class, () -> Operations.createRepo(null, REPO, (e, p) -> { }));
        assertThrows(NullPointerException.class, () -> Operations.createRepo("x", null, (e, p) -> { }));
        assertThrows(NullPointerException.class, () -> Operations.createRepo("x", REPO, null));
    }
}
