package de.lembergmax.gitmax.ui.activity;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.app.Dialog;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.testing.FragmentScenario;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.google.android.material.appbar.MaterialToolbar;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.domain.GitFailureException;
import de.lembergmax.gitmax.domain.model.GitFailureKind;
import de.lembergmax.gitmax.git.GitEngine;
import de.lembergmax.gitmax.git.GitProgress;
import de.lembergmax.gitmax.ops.Operation;
import de.lembergmax.gitmax.ops.OperationKind;
import de.lembergmax.gitmax.ops.OperationOutcome;
import de.lembergmax.gitmax.ops.OperationEntry;
import de.lembergmax.gitmax.ops.OperationRepository;
import de.lembergmax.gitmax.ops.OperationState;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Prüft den Bildschirm „Aktivität“: Leerzustand, Liste mit laufenden und beendeten Vorgängen, Menü und Detaildialog. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class ActivityFragmentTest {

    private static final long WAIT_MS = 10_000L;

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final Application app = ApplicationProvider.getApplicationContext();
    private OperationRepository operations;

    @Before
    public void setUp() {
        operations = ServiceLocator.from(app).operations();
    }

    @Test
    public void withoutAnyOperationTheEmptyStateShows() {
        final FragmentScenario<ActivityFragment> scenario = launch();

        scenario.onFragment(fragment -> {
            final View root = fragment.requireView();
            assertEquals(View.VISIBLE, root.findViewById(R.id.empty).getVisibility());
            assertEquals(View.GONE, root.findViewById(R.id.list).getVisibility());
            assertFalse(menu(fragment.requireView()).findItem(R.id.action_cancel_all).isVisible());
            assertFalse(menu(fragment.requireView()).findItem(R.id.action_clear).isVisible());
        });
    }

    @Test
    public void finishedOperationsAreListedUnderRecentWithTheClearAction() throws Exception {
        operations.enqueue(operation("gut", (engine, progress) -> OperationOutcome.FETCHED));
        operations.enqueue(operation("schlecht", (engine, progress) -> {
            throw new GitFailureException(GitFailureKind.AUTH, "Denied", null);
        }));
        awaitIdle();
        final FragmentScenario<ActivityFragment> scenario = launch();

        scenario.onFragment(fragment -> {
            final RecyclerView list = fragment.requireView().findViewById(R.id.list);
            Screens.await(() -> list.getAdapter().getItemCount() == 3);
            layOut(list);
            assertEquals(View.VISIBLE, list.getVisibility());
            // Überschrift und zwei Vorgänge
            assertEquals(3, list.getAdapter().getItemCount());
            assertTrue(menu(fragment.requireView()).findItem(R.id.action_clear).isVisible());
            assertFalse(menu(fragment.requireView()).findItem(R.id.action_cancel_all).isVisible());
        });
    }

    @Test
    public void aRunningOperationOffersCancelAndTheMenuCancelsAll() throws Exception {
        final CountDownLatch running = new CountDownLatch(1);
        operations.enqueue(operation("laeuft", (engine, progress) -> {
            running.countDown();
            while (!progress.isCancelled()) {
                pause();
            }
            throw new GitFailureException(GitFailureKind.CANCELLED, "Cancelled", null);
        }));
        assertTrue(running.await(WAIT_MS, TimeUnit.MILLISECONDS));
        awaitRunning();
        final FragmentScenario<ActivityFragment> scenario = launch();

        scenario.onFragment(fragment -> {
            ShadowLooper.idleMainLooper();
            assertTrue(menu(fragment.requireView()).findItem(R.id.action_cancel_all).isVisible());
            final MaterialToolbar toolbar = fragment.requireView().findViewById(R.id.toolbar);
            assertTrue(toolbar.getMenu().performIdentifierAction(R.id.action_cancel_all, 0));
        });
        awaitIdle();
        assertEquals(OperationState.CANCELLED, snapshot().get(0).state());
    }

    @Test
    public void clearingRemovesTheFinishedOperations() throws Exception {
        operations.enqueue(operation("gut", (engine, progress) -> OperationOutcome.FETCHED));
        awaitIdle();
        final FragmentScenario<ActivityFragment> scenario = launch();

        scenario.onFragment(fragment -> {
            ShadowLooper.idleMainLooper();
            final MaterialToolbar toolbar = fragment.requireView().findViewById(R.id.toolbar);
            assertTrue(toolbar.getMenu().performIdentifierAction(R.id.action_clear, 0));
        });
        final long deadline = System.currentTimeMillis() + WAIT_MS;
        while (!snapshot().isEmpty() && System.currentTimeMillis() < deadline) {
            pause();
        }
        assertTrue("Einträge: " + snapshot(), snapshot().isEmpty());
    }

    @Test
    public void tappingAFinishedOperationShowsItsDetailsWithTheTechnicalMessage() throws Exception {
        operations.enqueue(operation("schlecht", (engine, progress) -> {
            throw new GitFailureException(GitFailureKind.NETWORK, "Connection reset", null);
        }));
        awaitIdle();
        final FragmentScenario<ActivityFragment> scenario = launch();

        scenario.onFragment(fragment -> {
            final RecyclerView list = fragment.requireView().findViewById(R.id.list);
            // Die Liste vergleicht im Hintergrund; ein einzelnes Leeren der Warteschlange reicht dafür nicht.
            Screens.await(() -> list.getAdapter().getItemCount() > 1);
            layOut(list);
            final View row = list.getChildAt(1);
            assertNotNull(row);
            row.performClick();

            final AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
            assertNotNull(dialog);
            assertTrue(dialog.isShowing());
            final CharSequence message = ((TextView) dialog.findViewById(android.R.id.message)).getText();
            assertTrue(message.toString(), message.toString().contains("Connection reset"));
            assertEquals(View.VISIBLE, dialog.getButton(Dialog.BUTTON_NEUTRAL).getVisibility());
            assertEquals(View.VISIBLE, dialog.getButton(Dialog.BUTTON_NEGATIVE).getVisibility());
            dialog.getButton(Dialog.BUTTON_NEUTRAL).performClick();
        });
    }

    @Test
    public void aRunningOperationShowsItsProgressAndTheNextOneWaitsBehindIt() throws Exception {
        final CountDownLatch running = new CountDownLatch(1);
        final Body untilCancelled = (engine, progress) -> {
            progress.onProgress(GitProgress.Phase.RECEIVING, 0.5f);
            running.countDown();
            while (!progress.isCancelled()) {
                pause();
            }
            throw new GitFailureException(GitFailureKind.CANCELLED, "Cancelled", null);
        };
        operations.enqueue(operation("gleich", untilCancelled));
        operations.enqueue(operation("gleich", untilCancelled));
        assertTrue(running.await(WAIT_MS, TimeUnit.MILLISECONDS));
        awaitRunning();
        final FragmentScenario<ActivityFragment> scenario = launch();

        scenario.onFragment(fragment -> {
            final RecyclerView list = fragment.requireView().findViewById(R.id.list);
            Screens.await(() -> list.getAdapter().getItemCount() == 3);
            layOut(list);
            // Überschrift, der laufende und der wartende Vorgang desselben Ordners
            assertEquals(3, list.getAdapter().getItemCount());
            for (int row = 1; row <= 2; row += 1) {
                assertEquals(app.getString(R.string.activity_cancel),
                        list.getChildAt(row).findViewById(R.id.action).getContentDescription().toString());
                assertFalse(list.getChildAt(row).isClickable());
            }
            final MaterialToolbar toolbar = fragment.requireView().findViewById(R.id.toolbar);
            assertTrue(toolbar.getMenu().performIdentifierAction(R.id.action_cancel_all, 0));
        });
        awaitIdle();
        scenario.onFragment(fragment -> {
            final RecyclerView list = fragment.requireView().findViewById(R.id.list);
            layOut(list);
            assertEquals(3, list.getAdapter().getItemCount());
            assertTrue(list.getChildAt(1).isClickable());
        });
    }

    @Test
    public void anUnknownServerCanBeCheckedFromTheDetails() throws Exception {
        operations.enqueue(operation("streit", (engine, progress) -> {
            throw new GitFailureException(GitFailureKind.CONFLICT, "Merge conflict", null);
        }));
        awaitIdle();
        operations.enqueue(operation("fremd", (engine, progress) -> {
            throw new GitFailureException(GitFailureKind.HOST_KEY_UNKNOWN, "Unknown server", List.of("git.invalid"), null);
        }));
        awaitIdle();
        final FragmentScenario<ActivityFragment> scenario = launch();

        scenario.onFragment(fragment -> {
            final RecyclerView list = fragment.requireView().findViewById(R.id.list);
            // Überschrift und beide Vorgänge: Mit nur einem in der Liste träfe der Tipp auf den Konflikt.
            Screens.await(() -> list.getAdapter().getItemCount() == 3);
            layOut(list);
            // Neuestes zuerst
            list.getChildAt(1).performClick();

            final AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
            final CharSequence message = ((TextView) dialog.findViewById(android.R.id.message)).getText();
            assertTrue(message.toString(), message.toString().contains("git.invalid"));
            assertEquals(app.getString(R.string.activity_check_server),
                    dialog.getButton(Dialog.BUTTON_NEGATIVE).getText().toString());
        });
    }

    @Test
    public void aSuccessHasNothingTechnicalToShow() throws Exception {
        operations.enqueue(operation("gut", (engine, progress) -> OperationOutcome.FETCHED));
        awaitIdle();
        final FragmentScenario<ActivityFragment> scenario = launch();

        scenario.onFragment(fragment -> {
            final RecyclerView list = fragment.requireView().findViewById(R.id.list);
            Screens.await(() -> list.getAdapter().getItemCount() > 1);
            layOut(list);
            list.getChildAt(1).performClick();

            final AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
            assertTrue(dialog.isShowing());
            assertEquals(View.GONE, dialog.getButton(Dialog.BUTTON_NEUTRAL).getVisibility());
            assertEquals(View.GONE, dialog.getButton(Dialog.BUTTON_NEGATIVE).getVisibility());
        });
    }

    @Test
    public void theEmptyStateLeadsToDiscover() {
        final FragmentScenario<ActivityFragment> scenario = launch();

        scenario.onFragment(fragment -> {
            final TextView action = fragment.requireView().findViewById(R.id.empty_action);
            assertNotNull(action);
            assertEquals(View.VISIBLE, action.getVisibility());
        });
    }

    private static FragmentScenario<ActivityFragment> launch() {
        return FragmentScenario.launchInContainer(ActivityFragment.class, null, R.style.Theme_GitMax, (androidx.fragment.app.FragmentFactory) null);
    }

    private static android.view.Menu menu(
            final View root
    ) {
        return ((MaterialToolbar) root.findViewById(R.id.toolbar)).getMenu();
    }

    private static void layOut(
            final RecyclerView list
    ) {
        list.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, 1080, 2000);
    }

    /** Der Stand der Warteschlange, wie ihn die Oberfläche sieht: Der Hauptthread liefert Änderungen erst, wenn er leerläuft. */
    private List<OperationEntry> snapshot() {
        ShadowLooper.idleMainLooper();
        final List<OperationEntry> entries = operations.entries().getValue();
        return entries == null ? List.of() : entries;
    }

    /** Der Vorgang meldet „läuft“ an die Oberfläche etwas später, als er selbst startet. */
    private void awaitRunning() throws InterruptedException {
        final long deadline = System.currentTimeMillis() + WAIT_MS;
        while (snapshot().stream().noneMatch(entry -> entry.state() == OperationState.RUNNING) && System.currentTimeMillis() < deadline) {
            Thread.sleep(20L);
        }
        assertTrue(snapshot().stream().anyMatch(entry -> entry.state() == OperationState.RUNNING));
    }

    private void awaitIdle() throws InterruptedException {
        final long deadline = System.currentTimeMillis() + WAIT_MS;
        while (snapshot().stream().anyMatch(entry -> !entry.state().isFinished()) && System.currentTimeMillis() < deadline) {
            Thread.sleep(20L);
        }
        assertFalse("Die Warteschlange wurde nicht fertig", snapshot().stream().anyMatch(entry -> !entry.state().isFinished()));
    }

    private static void pause() {
        try {
            Thread.sleep(10L);
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /** Ein Vorgang, dessen Rumpf der Test bestimmt. */
    private interface Body {

        OperationOutcome run(
                GitEngine engine,
                GitProgress progress
        ) throws GitFailureException;
    }

    private Operation operation(
            final String title,
            final Body body
    ) {
        final File directory = new File(folder.getRoot(), title);
        return new Operation() {
            @Override
            public OperationKind kind() {
                return OperationKind.FETCH;
            }

            @Override
            public String title() {
                return title;
            }

            @Override
            public File directory() {
                return directory;
            }

            @Override
            public OperationOutcome execute(
                    final GitEngine engine,
                    final GitProgress progress
            ) throws GitFailureException {
                return body.run(engine, progress);
            }
        };
    }
}
