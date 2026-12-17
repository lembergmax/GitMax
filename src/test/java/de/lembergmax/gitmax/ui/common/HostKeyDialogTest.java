package de.lembergmax.gitmax.ui.common;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;

import androidx.appcompat.app.AlertDialog;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.git.ssh.KnownHostsStore;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.Widgets;
import de.lembergmax.gitmax.ui.ssh.KnownHostsFragment;

import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;

/** Prüft die Rückfrage bei unbekanntem, geändertem und dem Anbieter widersprechendem Server-Schlüssel. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class HostKeyDialogTest {

    private static final String HOST = "git.example.org";

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final Application app = ApplicationProvider.getApplicationContext();
    private final KnownHostsStore hosts = ServiceLocator.from(app).knownHosts();
    private final AtomicInteger trusted = new AtomicInteger();

    @Test
    public void anUnknownServerShowsItsFingerprintAndIsOnlyTrustedOnRequest() {
        hosts.evaluate(HOST, "ssh-ed25519", "AAAAneu", "SHA256:neu");

        ask(HOST, (context, dialog) -> {
            assertEquals(context.getString(R.string.hostkey_title_unknown, HOST), Widgets.title(dialog));
            assertEquals(context.getString(R.string.hostkey_body_unknown, HOST, "ssh-ed25519", "SHA256:neu"),
                    Widgets.message(dialog));
            assertEquals(context.getString(R.string.hostkey_trust), label(dialog, DialogInterface.BUTTON_POSITIVE));
            assertTrue(hosts.all().isEmpty());

            Widgets.confirm(dialog);

            assertEquals(1, trusted.get());
            assertEquals("SHA256:neu", hosts.forHost(HOST).get(0).fingerprint());
            assertTrue(hosts.pending(HOST).isEmpty());
        });
    }

    @Test
    public void aChangedKeyNamesTheOldAndTheNewFingerprint() {
        hosts.evaluate(HOST, "ssh-ed25519", "AAAAalt", "SHA256:alt");
        hosts.trust(hosts.pending(HOST).orElseThrow());
        hosts.evaluate(HOST, "ssh-ed25519", "AAAAneu", "SHA256:neu");

        ask(HOST, (context, dialog) -> {
            assertEquals(context.getString(R.string.hostkey_title_changed, HOST), Widgets.title(dialog));
            assertEquals(context.getString(R.string.hostkey_body_changed, "SHA256:alt", "ssh-ed25519", "SHA256:neu"),
                    Widgets.message(dialog));
            assertEquals(context.getString(R.string.hostkey_trust_changed), label(dialog, DialogInterface.BUTTON_POSITIVE));

            Widgets.cancel(dialog);

            assertEquals(0, trusted.get());
            assertEquals("Der alte Schlüssel bleibt", "SHA256:alt", hosts.forHost(HOST).get(0).fingerprint());
        });
    }

    @Test
    public void aKeyThatContradictsTheProviderIsWarnedAbout() {
        hosts.evaluate("github.com", "ssh-ed25519", "AAAAfalsch", "SHA256:falsch");

        ask("github.com", (context, dialog) -> {
            assertTrue(Widgets.message(dialog).startsWith(context.getString(R.string.hostkey_contradiction)));
            assertEquals(context.getString(R.string.hostkey_trust_anyway), label(dialog, DialogInterface.BUTTON_POSITIVE));
        });
    }

    @Test
    public void theFingerprintCanBeCopiedWithoutTrusting() {
        hosts.evaluate(HOST, "ssh-ed25519", "AAAAneu", "SHA256:neu");

        ask(HOST, (context, dialog) -> {
            Widgets.click(dialog, DialogInterface.BUTTON_NEUTRAL);

            assertEquals("SHA256:neu", app.getSystemService(ClipboardManager.class).getPrimaryClip()
                    .getItemAt(0).getText().toString());
            assertEquals(0, trusted.get());
            assertTrue(hosts.all().isEmpty());
        });
    }

    @Test
    public void withoutAPendingQuestionTheOperationIsSimplyRepeated() {
        Screens.launch(KnownHostsFragment.class).onFragment(fragment -> {
            HostKeyDialog.show(fragment.requireContext(), hosts, HOST, fragment.requireView(), trusted::incrementAndGet);

            assertNull(ShadowDialog.getLatestDialog());
            assertEquals(1, trusted.get());
            Widgets.awaitSnackbar(fragment.requireActivity(), fragment.getString(R.string.hostkey_gone));
        });
    }

    private void ask(
            final String host,
            final BiConsumer<Context, AlertDialog> test
    ) {
        Screens.launch(KnownHostsFragment.class).onFragment(fragment -> {
            HostKeyDialog.show(fragment.requireContext(), hosts, host, fragment.requireView(), trusted::incrementAndGet);
            test.accept(fragment.requireContext(), Widgets.dialog());
        });
    }

    private static String label(
            final AlertDialog dialog,
            final int button
    ) {
        return dialog.getButton(button).getText().toString();
    }
}
