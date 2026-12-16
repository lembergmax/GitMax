package de.lembergmax.gitmax.ui.advanced;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.os.Bundle;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.TextView;
import android.view.ViewGroup;

import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.storage.AppSettings;
import de.lembergmax.gitmax.ui.AllFilesAccessShadow;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;

import org.eclipse.jgit.api.Git;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;

/** Prüft den Schalter, mit dem sich ein Repo vom Abruf im Hintergrund ausnehmen lässt. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = AllFilesAccessShadow.class)
public final class RepoToolsBackgroundTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final Application app = ApplicationProvider.getApplicationContext();
    private final ServiceLocator services = ServiceLocator.from(app);

    @Test
    public void aRepoCanBeLeftOutOfTheBackgroundFetch() throws Exception {
        final File repo = folder.newFolder("projekt");
        Git.init().setInitialBranch("main").setDirectory(repo).call().close();
        services.settings().setBackgroundFetch(AppSettings.FetchInterval.DAILY);
        final Bundle arguments = new Bundle();
        arguments.putString(RepoToolsFragment.ARG_DIRECTORY, repo.getAbsolutePath());

        Screens.launch(RepoToolsFragment.class, arguments).onFragment(fragment -> {
            final View root = fragment.requireView();
            Screens.await(() -> row(root, app.getString(R.string.tools_background)) != null);
            assertTrue(subtitle(row(root, app.getString(R.string.tools_background)))
                    .equals(app.getString(R.string.tools_background_on)));

            row(root, app.getString(R.string.tools_background)).performClick();
            Screens.await(() -> ShadowDialog.getLatestDialog() != null);
            final AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
            final CompoundButton toggle = find(dialog.getWindow().getDecorView());
            assertNotNull(toggle);
            toggle.setChecked(false);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();

            Screens.await(() -> !services.repoSettings().backgroundFetch(repo));
            Screens.await(() -> row(root, app.getString(R.string.tools_background)) != null
                    && subtitle(row(root, app.getString(R.string.tools_background)))
                    .equals(app.getString(R.string.tools_background_off)));
        });
    }

    private static View row(
            final View root,
            final String title
    ) {
        ShadowLooper.idleMainLooper();
        final RecyclerView list = root.findViewById(R.id.list);
        list.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(6000, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, 1080, 6000);
        for (int index = 0; index < list.getChildCount(); index += 1) {
            final View row = list.getChildAt(index).findViewById(R.id.row);
            if (row != null && ((TextView) row.findViewById(R.id.title)).getText().toString().equals(title)) {
                return row;
            }
        }
        return null;
    }

    private static String subtitle(
            final View row
    ) {
        return ((TextView) row.findViewById(R.id.subtitle)).getText().toString();
    }

    private static CompoundButton find(
            final View view
    ) {
        if (view instanceof CompoundButton button) {
            return button;
        }
        if (view instanceof ViewGroup group) {
            for (int index = 0; index < group.getChildCount(); index += 1) {
                final CompoundButton found = find(group.getChildAt(index));
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}
