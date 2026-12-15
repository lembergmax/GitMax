package de.lembergmax.gitmax.ui.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.navigation.testing.TestNavHostController;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.BuildConfig;
import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.databinding.FragmentAboutBinding;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;

import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.util.ArrayList;

/** Prüft „Über GitMax“: Version, Lizenzliste und die Anzeige eines Lizenztextes. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class AboutFragmentTest {

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    @Test
    public void theVersionAndEveryLicenseAreListed() {
        Screens.launch(AboutFragment.class).onFragment(fragment -> {
            final FragmentAboutBinding binding = FragmentAboutBinding.bind(fragment.requireView());

            assertEquals(fragment.getString(R.string.about_version, BuildConfig.VERSION_NAME), binding.version.getText().toString());
            assertEquals(LicenseCatalog.entries().size(), binding.licenses.getChildCount());
            assertFalse(LicenseCatalog.entries().isEmpty());
        });
    }

    @Test
    public void tappingALicenseShowsItsText() {
        Screens.launch(AboutFragment.class).onFragment(fragment -> {
            final FragmentAboutBinding binding = FragmentAboutBinding.bind(fragment.requireView());
            final LicenseCatalog.Entry first = LicenseCatalog.entries().get(0);

            binding.licenses.getChildAt(0).performClick();

            final AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
            assertNotNull(dialog);
            assertTrue(dialog.isShowing());
            final TextView text = dialog.findViewById(R.id.license_text);
            assertNotNull(text);
            assertFalse(text.getText().toString().isBlank());
            assertFalse(text.getText().toString().equals(fragment.getString(R.string.about_license_unreadable)));
            assertEquals(fragment.getString(first.name()), ((TextView) dialog.findViewById(androidx.appcompat.R.id.alertTitle)).getText().toString());
        });
    }

    @Test
    public void theBackArrowGoesUp() {
        Screens.launch(AboutFragment.class).onFragment(fragment -> {
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.settingsFragment);
            navigation.navigate(R.id.aboutFragment);
            final FragmentAboutBinding binding = FragmentAboutBinding.bind(fragment.requireView());
            final ArrayList<View> arrows = new ArrayList<>();
            binding.toolbar.findViewsWithText(arrows, fragment.getString(R.string.navigate_back), View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
            assertEquals(1, arrows.size());

            arrows.get(0).performClick();

            assertEquals(R.id.settingsFragment, navigation.getCurrentDestination().getId());
        });
    }
}
