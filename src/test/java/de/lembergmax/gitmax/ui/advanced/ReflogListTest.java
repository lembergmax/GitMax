package de.lembergmax.gitmax.ui.advanced;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ListView;
import android.widget.PopupWindow;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ui.AllFilesAccessShadow;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;

import org.eclipse.jgit.api.Git;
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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Prüft die Liste der früheren Stände: Zurückgehen mit Rückfrage. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = AllFilesAccessShadow.class)
public final class ReflogListTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final Application app = ApplicationProvider.getApplicationContext();
    private File repo;

    @Before
    public void setUp() throws Exception {
        repo = folder.newFolder("projekt");
        try (Git git = Git.init().setInitialBranch("main").setDirectory(repo).call()) {
            commit(git, "eins\n", "Erster Stand");
            commit(git, "zwei\n", "Zweiter Stand");
        }
    }

    @Test
    public void goingBackAsksFirstAndThenMovesTheBranch() throws Exception {
        Screens.launch(AdvancedListFragment.class, arguments()).onFragment(fragment -> {
            final View root = fragment.requireView();
            Screens.await(() -> row(root, 1) != null);
            assertTrue(subtitle(row(root, 0)).startsWith(app.getString(R.string.branches_current)));

            row(root, 1).performClick();
            final PopupWindow popup = shadowOf(app).getLatestPopupWindow();
            assertNotNull(popup);
            final ListView menu = findList(popup.getContentView());
            menu.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.EXACTLY));
            menu.layout(0, 0, 1080, 2000);
            assertEquals(1, menu.getAdapter().getCount());
            menu.performItemClick(menu.getChildAt(0), 0, menu.getAdapter().getItemId(0));
            ShadowLooper.idleMainLooper();

            final AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
            assertTrue(((TextView) dialog.findViewById(android.R.id.message)).getText().toString().contains("Erster Stand"));
            assertEquals("zwei\n", read());
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();

            Screens.await(() -> read().equals("eins\n"));
            // Das Zurückgehen steht oben als aktueller Stand, der verlassene bleibt darunter wählbar.
            Screens.await(() -> row(root, 0) != null && subtitle(row(root, 0)).contains(app.getString(R.string.reflog_action_reset)));
            Screens.await(() -> row(root, 1) != null && title(row(root, 1)).equals("Zweiter Stand"));
        });
    }

    @Test
    public void theCurrentStateOffersNothing() {
        Screens.launch(AdvancedListFragment.class, arguments()).onFragment(fragment -> {
            final View root = fragment.requireView();
            Screens.await(() -> row(root, 1) != null);

            row(root, 0).performClick();

            assertNull(shadowOf(app).getLatestPopupWindow());
            assertEquals(View.INVISIBLE, row(root, 0).findViewById(R.id.more).getVisibility());
            assertEquals(View.VISIBLE, row(root, 1).findViewById(R.id.more).getVisibility());
        });
    }

    private Bundle arguments() {
        final Bundle arguments = new Bundle();
        arguments.putString(AdvancedListFragment.ARG_DIRECTORY, repo.getAbsolutePath());
        arguments.putString(AdvancedListFragment.ARG_KIND, ListSources.REFLOG);
        return arguments;
    }

    private static View row(
            final View root,
            final int position
    ) {
        ShadowLooper.idleMainLooper();
        final RecyclerView list = root.findViewById(R.id.list);
        list.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(4000, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, 1080, 4000);
        final RecyclerView.ViewHolder holder = list.findViewHolderForAdapterPosition(position);
        return holder == null ? null : holder.itemView.findViewById(R.id.row);
    }

    private static ListView findList(
            final View view
    ) {
        if (view instanceof ListView list) {
            return list;
        }
        if (view instanceof ViewGroup group) {
            for (int index = 0; index < group.getChildCount(); index += 1) {
                final ListView found = findList(group.getChildAt(index));
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static String title(
            final View row
    ) {
        return ((TextView) row.findViewById(R.id.title)).getText().toString();
    }

    private static String subtitle(
            final View row
    ) {
        return ((TextView) row.findViewById(R.id.subtitle)).getText().toString();
    }

    /** Leer, solange nicht lesbar: Beim Auschecken im Hintergrund gibt es die Datei unter Windows kurz nicht. */
    private String read() {
        try {
            return new String(Files.readAllBytes(new File(repo, "datei.txt").toPath()), StandardCharsets.UTF_8);
        } catch (final java.io.IOException checkingOut) {
            return "";
        }
    }

    private void commit(
            final Git git,
            final String content,
            final String message
    ) throws Exception {
        Files.write(new File(repo, "datei.txt").toPath(), content.getBytes(StandardCharsets.UTF_8));
        git.add().addFilepattern("datei.txt").call();
        git.commit().setMessage(message).setAuthor("T", "t@example.invalid").setCommitter("T", "t@example.invalid").call();
    }
}
