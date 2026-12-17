package de.lembergmax.gitmax.ui.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.DialogInterface;
import android.view.View;
import android.widget.ListView;

import androidx.appcompat.app.AlertDialog;
import androidx.navigation.testing.TestNavHostController;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.databinding.FragmentSettingsBinding;
import de.lembergmax.gitmax.domain.model.SshKeyInfo;
import de.lembergmax.gitmax.domain.model.SshKeyType;
import de.lembergmax.gitmax.git.signing.CommitSigning;
import de.lembergmax.gitmax.storage.AppSettings;
import de.lembergmax.gitmax.storage.SharedPreferencesKeyValueStore;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.ssh.SshKeysViewModel;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

/** Prüft „Commits signieren“ in den Einstellungen: Einschalten nur mit Schlüssel, Wahl des Schlüssels, fehlender Schlüssel. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class SigningSettingsTest {

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final Application app = ApplicationProvider.getApplicationContext();
    private final AppSettings settings = ServiceLocator.from(app).settings();

    @After
    public void tearDown() {
        CommitSigning.uninstall();
    }

    @Test
    public void signingIsOffByDefaultAndExplainsTheSigningKeyAtTheProvider() {
        Screens.launch(SettingsFragment.class).onFragment(fragment -> {
            final FragmentSettingsBinding binding = FragmentSettingsBinding.bind(fragment.requireView());

            assertFalse(binding.switchSignCommits.isChecked());
            assertEquals(View.GONE, binding.rowSigningKey.getRoot().getVisibility());
            assertEquals(fragment.getString(R.string.signing_setting_hint), binding.hintSignCommits.getText().toString());
        });
    }

    @Test
    public void withoutAKeyTheSwitchStaysOffAndLeadsToTheKeys() {
        Screens.launch(SettingsFragment.class).onFragment(fragment -> {
            final FragmentSettingsBinding binding = FragmentSettingsBinding.bind(fragment.requireView());
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.settingsFragment);

            binding.switchSignCommits.setChecked(true);

            assertFalse(binding.switchSignCommits.isChecked());
            assertFalse(settings.signCommits());
            final AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
            shadowOf(app.getMainLooper()).idle();
            assertEquals(R.id.sshKeysFragment, navigation.getCurrentDestination().getId());
        });
    }

    @Test
    public void theOnlyKeyIsChosenAtOnceAndSwitchingOffWorks() throws Exception {
        storeKeys("Laptop");

        Screens.launch(SettingsFragment.class).onFragment(fragment -> {
            final FragmentSettingsBinding binding = FragmentSettingsBinding.bind(fragment.requireView());

            binding.switchSignCommits.setChecked(true);

            assertTrue(settings.signCommits());
            assertEquals("key-0", settings.signingKeyId().orElse(""));
            assertEquals(View.VISIBLE, binding.rowSigningKey.getRoot().getVisibility());
            assertEquals("Laptop", binding.rowSigningKey.summary.getText().toString());

            binding.switchSignCommits.setChecked(false);

            assertFalse(settings.signCommits());
            assertEquals(View.GONE, binding.rowSigningKey.getRoot().getVisibility());
        });
    }

    @Test
    public void withSeveralKeysTheUserChoosesBeforeSigningIsOn() throws Exception {
        storeKeys("Laptop", "Handy");

        Screens.launch(SettingsFragment.class).onFragment(fragment -> {
            final FragmentSettingsBinding binding = FragmentSettingsBinding.bind(fragment.requireView());

            binding.switchSignCommits.setChecked(true);

            assertFalse("Erst wählen, dann an", settings.signCommits());
            assertFalse(binding.switchSignCommits.isChecked());
            choose(1);
            assertTrue(settings.signCommits());
            assertTrue(binding.switchSignCommits.isChecked());
            assertEquals("Handy", binding.rowSigningKey.summary.getText().toString());

            binding.rowSigningKey.getRoot().performClick();
            choose(0);
            assertEquals("key-0", settings.signingKeyId().orElse(""));
            assertEquals("Laptop", binding.rowSigningKey.summary.getText().toString());

            // Die frühere Wahl gilt nach dem Aus- und Einschalten weiter, ohne neue Frage.
            binding.switchSignCommits.setChecked(false);
            binding.switchSignCommits.setChecked(true);
            assertTrue(settings.signCommits());
        });
    }

    @Test
    public void aDeletedSigningKeyIsNamedAndCanBeReplaced() throws Exception {
        storeKeys("Laptop");
        settings.setSigningKeyId("gibt-es-nicht-mehr");
        settings.setSignCommits(true);

        Screens.launch(SettingsFragment.class).onFragment(fragment -> {
            final FragmentSettingsBinding binding = FragmentSettingsBinding.bind(fragment.requireView());

            assertEquals(fragment.getString(R.string.signing_key_missing), binding.rowSigningKey.summary.getText().toString());
            binding.rowSigningKey.getRoot().performClick();
            choose(0);

            assertEquals("Laptop", binding.rowSigningKey.summary.getText().toString());
        });
    }

    @Test
    public void withoutAnyKeyTheRowLeadsToTheKeys() {
        settings.setSignCommits(true);

        Screens.launch(SettingsFragment.class).onFragment(fragment -> {
            final FragmentSettingsBinding binding = FragmentSettingsBinding.bind(fragment.requireView());
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.settingsFragment);

            binding.rowSigningKey.getRoot().performClick();

            assertEquals(R.id.sshKeysFragment, navigation.getCurrentDestination().getId());
        });
    }

    @Test
    public void theKeyScreenKnowsWhichKeySigns() throws Exception {
        storeKeys("Laptop", "Handy");
        final SshKeyInfo laptop = ServiceLocator.from(app).sshKeys().list().get(0);
        final SshKeyInfo phone = ServiceLocator.from(app).sshKeys().list().get(1);
        final SshKeysViewModel viewModel = new SshKeysViewModel(app);
        settings.setSigningKeyId(laptop.id());
        assertFalse("Signieren ist aus", viewModel.signsCommits(laptop));

        settings.setSignCommits(true);

        assertTrue(viewModel.signsCommits(laptop));
        assertFalse(viewModel.signsCommits(phone));
    }

    private static void choose(
            final int position
    ) {
        final ListView choices = ((AlertDialog) ShadowDialog.getLatestDialog()).getListView();
        choices.performItemClick(null, position, position);
    }

    /** Nur die Angaben zu den Schlüsseln; den Android-Keystore gibt es unter Robolectric nicht. */
    private void storeKeys(
            final String... labels
    ) throws Exception {
        final JSONArray array = new JSONArray();
        for (int index = 0; index < labels.length; index += 1) {
            array.put(new JSONObject()
                    .put("id", "key-" + index)
                    .put("label", labels[index])
                    .put("type", SshKeyType.ED25519.name())
                    .put("public", "ssh-ed25519 AAAA" + index)
                    .put("fingerprint", "SHA256:" + index));
        }
        new SharedPreferencesKeyValueStore(app, "gitmax_state").put("ssh.keys", array.toString());
    }
}
