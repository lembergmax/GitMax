package de.lembergmax.gitmax.ui.crash;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.navigation.Navigation;
import androidx.navigation.testing.TestNavHostController;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.google.android.material.navigation.NavigationBarView;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.crash.CrashFixtures;
import de.lembergmax.gitmax.databinding.FragmentCrashReportBinding;
import de.lembergmax.gitmax.databinding.FragmentSettingsBinding;
import de.lembergmax.gitmax.ui.AllFilesAccessShadow;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.MainActivity;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.settings.SettingsFragment;

import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;

/** Prüft die Oberfläche zum Absturzprotokoll: Hinweis beim Start, Zeile in den Einstellungen, Kopieren und Löschen. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = AllFilesAccessShadow.class)
public final class CrashScreensTest {

    private static final String TEXT = "Time: now\njava.lang.IllegalStateException: boom\n    at A.b(A.java:1)";

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final Application app = ApplicationProvider.getApplicationContext();

    @Test
    public void theStartAfterACrashSaysSoOnce() {
        CrashFixtures.save(app, true, TEXT);

        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            final AlertDialog hint = latestDialog();
            assertNotNull(hint);
            assertTrue(hint.isShowing());
            assertEquals(app.getString(R.string.crash_hint_title),
                    ((TextView) hint.findViewById(androidx.appcompat.R.id.alertTitle)).getText().toString());
            hint.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
            ShadowLooper.idleMainLooper();
            assertFalse(hint.isShowing());
        }
        ShadowDialog.reset();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            assertNull(latestDialog());
        }
    }

    @Test
    public void theHintSurvivesARotation() {
        CrashFixtures.save(app, true, TEXT);

        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            assertNotNull(latestDialog());
            scenario.recreate();

            final AlertDialog restored = latestDialog();
            assertTrue(restored.isShowing());
            scenario.onActivity(activity ->
                    assertEquals(1, activity.getSupportFragmentManager().getFragments().stream()
                            .filter(CrashHintDialogFragment.class::isInstance).count()));
        }
    }

    @Test
    public void viewOpensTheReportUnderTheSettings() {
        CrashFixtures.save(app, true, TEXT);

        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            latestDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            ShadowLooper.idleMainLooper();

            scenario.onActivity(activity -> {
                assertEquals(R.id.crashReportFragment,
                        Navigation.findNavController(activity, R.id.nav_host).getCurrentDestination().getId());
                Screens.await(() -> activity.findViewById(R.id.report) != null);
                assertEquals(TEXT, ((TextView) activity.findViewById(R.id.report)).getText().toString());
                Navigation.findNavController(activity, R.id.nav_host).navigateUp();
                ShadowLooper.idleMainLooper();
                assertEquals(R.id.settingsFragment,
                        ((NavigationBarView) activity.findViewById(R.id.navigation)).getSelectedItemId());
                assertEquals(R.id.settingsFragment,
                        Navigation.findNavController(activity, R.id.nav_host).getCurrentDestination().getId());
            });
        }
    }

    @Test
    public void aBackgroundErrorOrNoReportAtAllBringsNoHint() {
        ShadowDialog.reset();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            assertNull(latestDialog());
        }
        CrashFixtures.save(app, false, TEXT);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            assertNull(latestDialog());
        }
    }

    @Test
    public void theSettingsRowAppearsOnlyWithAReportAndLeadsToIt() {
        Screens.launch(SettingsFragment.class).onFragment(fragment -> assertEquals(View.GONE,
                FragmentSettingsBinding.bind(fragment.requireView()).rowCrash.getRoot().getVisibility()));

        CrashFixtures.save(app, true, TEXT);

        Screens.launch(SettingsFragment.class).onFragment(fragment -> {
            final FragmentSettingsBinding binding = FragmentSettingsBinding.bind(fragment.requireView());
            assertEquals(View.VISIBLE, binding.rowCrash.getRoot().getVisibility());
            assertEquals(fragment.getString(R.string.crash_title), binding.rowCrash.title.getText().toString());
            assertTrue(binding.rowCrash.summary.getText().toString().endsWith(
                    fragment.getString(R.string.crash_summary_fatal, "").trim()));
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.settingsFragment);

            binding.rowCrash.getRoot().performClick();

            assertEquals(R.id.crashReportFragment, navigation.getCurrentDestination().getId());
        });
    }

    @Test
    public void theSettingsRowNamesABackgroundError() {
        CrashFixtures.save(app, false, TEXT);

        Screens.launch(SettingsFragment.class).onFragment(fragment -> assertTrue(
                FragmentSettingsBinding.bind(fragment.requireView()).rowCrash.summary.getText().toString()
                        .endsWith(fragment.getString(R.string.crash_summary_background, "").trim())));
    }

    @Test
    public void copyPutsTheReportOnTheClipboardAsSensitive() {
        CrashFixtures.save(app, true, TEXT);

        Screens.launch(CrashReportFragment.class).onFragment(fragment -> {
            final FragmentCrashReportBinding binding = FragmentCrashReportBinding.bind(fragment.requireView());
            assertEquals(fragment.getString(R.string.crash_kind_fatal), binding.kind.getText().toString());
            assertEquals(TEXT, binding.report.getText().toString());

            binding.copy.performClick();

            final ClipData clip = app.getSystemService(ClipboardManager.class).getPrimaryClip();
            assertEquals(TEXT, clip.getItemAt(0).getText().toString());
            assertTrue(clip.getDescription().getExtras().getBoolean(ClipDescription.EXTRA_IS_SENSITIVE));
        });
    }

    @Test
    public void deleteRemovesTheReportAndGoesBack() {
        CrashFixtures.save(app, false, TEXT);

        Screens.launch(CrashReportFragment.class).onFragment(fragment -> {
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.settingsFragment);
            navigation.navigate(R.id.crashReportFragment);
            final FragmentCrashReportBinding binding = FragmentCrashReportBinding.bind(fragment.requireView());
            assertEquals(fragment.getString(R.string.crash_kind_background), binding.kind.getText().toString());

            binding.delete.performClick();

            assertTrue(ServiceLocator.from(app).crashReports().read().isEmpty());
            assertEquals(R.id.settingsFragment, navigation.getCurrentDestination().getId());
        });
    }

    @Test
    public void withoutAReportTheScreenSaysSo() {
        Screens.launch(CrashReportFragment.class).onFragment(fragment -> {
            final FragmentCrashReportBinding binding = FragmentCrashReportBinding.bind(fragment.requireView());

            assertEquals(fragment.getString(R.string.crash_none), binding.kind.getText().toString());
            assertEquals(View.GONE, binding.actions.getVisibility());
        });
    }

    @Test
    @Config(qualifiers = "de", fontScale = 2.0f)
    public void withLargeTextTheButtonsStandBelowEachOther() {
        CrashFixtures.save(app, true, TEXT);

        Screens.launch(CrashReportFragment.class).onFragment(fragment -> {
            final FragmentCrashReportBinding binding = FragmentCrashReportBinding.bind(fragment.requireView());

            assertEquals(android.widget.LinearLayout.VERTICAL, binding.actions.getOrientation());
            assertEquals("Kopieren", binding.copy.getText().toString());
        });
    }

    private static AlertDialog latestDialog() {
        ShadowLooper.idleMainLooper();
        return (AlertDialog) ShadowDialog.getLatestDialog();
    }
}
