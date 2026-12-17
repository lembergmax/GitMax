package de.lembergmax.gitmax.ui.forge;

import static org.junit.Assert.assertEquals;

import android.os.Bundle;
import android.view.View;

import androidx.navigation.testing.TestNavHostController;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.databinding.FragmentForgeDetailBinding;
import de.lembergmax.gitmax.domain.model.ForgeItem;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.provider.FakeServer;
import de.lembergmax.gitmax.repository.ForgeRepository;
import de.lembergmax.gitmax.ui.AllFilesAccessShadow;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

/** Prüft den Weg von einem Pull-Request zu seinen CI-Läufen. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = AllFilesAccessShadow.class)
public final class ForgeCiRunsTest {

    private static final String PULL = "{\"number\":5,\"title\":\"Neue Liste\",\"head\":{\"ref\":\"feature\",\"sha\":\"abc\","
            + "\"repo\":{\"full_name\":\"max/app\"}},\"base\":{\"ref\":\"main\",\"repo\":{\"full_name\":\"max/app\"}}}";

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final ForgeFixture fixture = new ForgeFixture();
    private FakeServer server;

    @Before
    public void setUp() throws Exception {
        server = new FakeServer();
        fixture.connect(server, ProviderType.GITHUB, folder);
        server.on("/repos/max/app/pulls/5", FakeServer.Reply.ok(PULL));
        server.on("/repos/max/app/commits/abc/status", FakeServer.Reply.ok("{\"total_count\":0}"));
        server.on("/repos/max/app/issues/5/comments", FakeServer.Reply.ok("[]"));
        server.on("/repos/max/app/pulls/5/reviews", FakeServer.Reply.ok("[]"));
        server.on("/repos/max/app/pulls/5/comments", FakeServer.Reply.ok("[]"));
    }

    @After
    public void tearDown() {
        server.close();
    }

    @Test
    public void aRequestWithChecksLeadsToItsRuns() {
        server.on("/repos/max/app/commits/abc/check-runs",
                FakeServer.Reply.ok("{\"check_runs\":[{\"status\":\"completed\",\"conclusion\":\"failure\"}]}"));

        Screens.launch(ForgeDetailFragment.class, arguments()).onFragment(fragment -> {
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.forgeDetailFragment);
            final FragmentForgeDetailBinding binding = FragmentForgeDetailBinding.bind(fragment.requireView());
            Screens.await(() -> {
                final View header = ForgeFixture.row(binding.list, 0);
                return header != null && header.findViewById(R.id.ci_runs).getVisibility() == View.VISIBLE;
            });

            ForgeFixture.row(binding.list, 0).findViewById(R.id.ci_runs).performClick();

            assertEquals(R.id.ciRunsFragment, navigation.getCurrentDestination().getId());
            final Bundle arguments = navigation.getBackStack().get(navigation.getBackStack().size() - 1).getArguments();
            assertEquals("max/app", arguments.getString("project"));
            assertEquals(5L, arguments.getLong("request"));
            assertEquals("abc", arguments.getString("sha"));
        });
    }

    @Test
    public void aRequestWithoutChecksOffersNoRuns() {
        server.on("/repos/max/app/commits/abc/check-runs", FakeServer.Reply.ok("{\"check_runs\":[]}"));

        Screens.launch(ForgeDetailFragment.class, arguments()).onFragment(fragment -> {
            final FragmentForgeDetailBinding binding = FragmentForgeDetailBinding.bind(fragment.requireView());
            Screens.await(() -> binding.commentBar.getVisibility() == View.VISIBLE);

            assertEquals(View.GONE, ForgeFixture.row(binding.list, 0).findViewById(R.id.ci_runs).getVisibility());
        });
    }

    private static Bundle arguments() {
        return ForgeArguments.of(new ForgeRepository.Entry("konto", new ForgeItem(true, "max/app", "", 5L, "Neue Liste", "anna",
                "", false, 0L, "", "", "", "", false)));
    }
}
