package de.lembergmax.gitmax.ui.ssh;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.view.View;

import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.testing.FragmentScenario;
import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.databinding.FragmentSimpleListBinding;
import de.lembergmax.gitmax.domain.model.KnownHost;
import de.lembergmax.gitmax.git.ssh.KnownHostsStore;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.Widgets;

import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.util.function.BiConsumer;

/** Prüft die Liste der bekannten SSH-Server: Fingerabdruck, wer ihn bestätigt hat, und Vergessen. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class KnownHostsFragmentTest {

    private static final String GITHUB_FINGERPRINT = "SHA256:+DiY3wvvV6TuJJhbpZisF/zLDA0zPMSvHdkr4UvCOqU";

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final Application app = ApplicationProvider.getApplicationContext();
    private final KnownHostsStore hosts = ServiceLocator.from(app).knownHosts();

    @Test
    public void withoutServersTheEmptyStateExplainsTheFirstContact() {
        screen((fragment, binding) -> {
            Screens.await(() -> binding.empty.getVisibility() == View.VISIBLE);

            assertEquals(View.GONE, binding.list.getVisibility());
            assertEquals(fragment.getString(R.string.ssh_hosts_title), binding.toolbar.getTitle().toString());
            assertEquals(fragment.getString(R.string.ssh_hosts_empty_title), binding.emptyTitle.getText().toString());
        });
    }

    @Test
    public void everyServerShowsItsFingerprintAndWhoConfirmedIt() {
        trustByPublication();
        trustByHand("git.example.org", "SHA256:mein");

        screen((fragment, binding) -> {
            Screens.await(() -> Widgets.row(binding.list, 1) != null);

            assertEquals("github.com", Widgets.text(Widgets.row(binding.list, 0), R.id.title));
            assertEquals(fragment.getString(R.string.ssh_host_subtitle, "ssh-ed25519", GITHUB_FINGERPRINT) + "\n"
                    + fragment.getString(R.string.ssh_host_verified), Widgets.text(Widgets.row(binding.list, 0), R.id.subtitle));
            assertEquals(fragment.getString(R.string.ssh_host_subtitle, "ssh-ed25519", "SHA256:mein") + "\n"
                    + fragment.getString(R.string.ssh_host_trusted), Widgets.text(Widgets.row(binding.list, 1), R.id.subtitle));
        });
    }

    @Test
    public void forgettingAsksFirstAndRemovesOnlyThatServer() {
        trustByPublication();
        trustByHand("git.example.org", "SHA256:mein");

        screen((fragment, binding) -> {
            Screens.await(() -> Widgets.row(binding.list, 1) != null);
            Widgets.row(binding.list, 1).findViewById(R.id.more).performClick();
            Widgets.chooseFromMenu(app, fragment.getString(R.string.ssh_host_forget));
            final AlertDialog dialog = Widgets.dialog();
            assertEquals(fragment.getString(R.string.ssh_host_forget_body, "git.example.org"), Widgets.message(dialog));

            Widgets.confirm(dialog);

            Widgets.awaitSnackbar(fragment.requireActivity(), fragment.getString(R.string.ssh_host_forgotten));
            Screens.await(() -> binding.list.getAdapter().getItemCount() == 1);
            assertEquals("github.com", hosts.all().stream().map(KnownHost::host).findFirst().orElse(""));
            assertEquals(1, hosts.all().size());
        });
    }

    @Test
    public void cancellingKeepsTheServer() {
        trustByHand("git.example.org", "SHA256:mein");

        screen((fragment, binding) -> {
            Screens.await(() -> Widgets.row(binding.list, 0) != null);
            // Auch ein Tipp auf die Zeile selbst öffnet das Menü.
            Widgets.row(binding.list, 0).findViewById(R.id.row).performClick();
            Widgets.chooseFromMenu(app, fragment.getString(R.string.ssh_host_forget));

            Widgets.cancel(Widgets.dialog());

            assertEquals(1, hosts.all().size());
        });
    }

    @Test
    public void comingBackShowsServersTrustedMeanwhile() {
        final FragmentScenario<KnownHostsFragment> scenario = Screens.launch(KnownHostsFragment.class);
        scenario.moveToState(Lifecycle.State.STARTED);
        trustByHand("git.example.org", "SHA256:mein");

        scenario.moveToState(Lifecycle.State.RESUMED);

        scenario.onFragment(fragment -> {
            final FragmentSimpleListBinding binding = FragmentSimpleListBinding.bind(fragment.requireView());
            Screens.await(() -> Widgets.row(binding.list, 0) != null);
            assertTrue(Widgets.text(Widgets.row(binding.list, 0), R.id.subtitle).contains("SHA256:mein"));
        });
    }

    private void trustByPublication() {
        assertEquals(KnownHostsStore.Verdict.TRUSTED_BY_PUBLICATION,
                hosts.evaluate("github.com", "ssh-ed25519", "AAAAgithub", GITHUB_FINGERPRINT));
    }

    private void trustByHand(
            final String host,
            final String fingerprint
    ) {
        hosts.evaluate(host, "ssh-ed25519", "AAAA" + fingerprint, fingerprint);
        hosts.trust(hosts.pending(host).orElseThrow());
    }

    private void screen(
            final BiConsumer<KnownHostsFragment, FragmentSimpleListBinding> test
    ) {
        Screens.launch(KnownHostsFragment.class).onFragment(fragment ->
                test.accept(fragment, FragmentSimpleListBinding.bind(fragment.requireView())));
    }
}
