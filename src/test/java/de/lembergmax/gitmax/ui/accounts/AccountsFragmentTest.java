package de.lembergmax.gitmax.ui.accounts;

import static org.junit.Assert.assertEquals;

import android.os.Bundle;
import android.view.View;

import androidx.fragment.app.testing.FragmentScenario;
import androidx.lifecycle.Lifecycle;
import androidx.navigation.testing.TestNavHostController;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.databinding.FragmentAccountsBinding;
import de.lembergmax.gitmax.domain.model.Account;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.SecretsFixture;
import de.lembergmax.gitmax.ui.Widgets;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.util.List;

/** Prüft die Kontenliste: Leerzustand, Zeilen mit Zustand, Öffnen eines Kontos und die Meldung nach dem Verknüpfen. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class AccountsFragmentTest {

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private SecretsFixture fixture;

    @Before
    public void setUp() {
        fixture = new SecretsFixture();
    }

    @Test
    public void withoutAnAccountTheEmptyStateShowsAndTheListIsHidden() {
        Screens.launch(AccountsFragment.class).onFragment(fragment -> {
            final FragmentAccountsBinding binding = FragmentAccountsBinding.bind(fragment.requireView());

            Screens.await(() -> binding.empty.getVisibility() == View.VISIBLE);
            assertEquals(View.GONE, binding.list.getVisibility());
        });
    }

    @Test
    public void theEmptyStateButtonLeadsToConnect() {
        Screens.launch(AccountsFragment.class).onFragment(fragment -> {
            final FragmentAccountsBinding binding = FragmentAccountsBinding.bind(fragment.requireView());
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.accountsFragment);

            binding.emptyConnect.performClick();

            assertEquals(R.id.connectAccountFragment, navigation.getCurrentDestination().getId());
        });
    }

    @Test
    public void theFloatingButtonAlsoLeadsToConnect() {
        Screens.launch(AccountsFragment.class).onFragment(fragment -> {
            final FragmentAccountsBinding binding = FragmentAccountsBinding.bind(fragment.requireView());
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.accountsFragment);

            binding.fabConnect.performClick();

            assertEquals(R.id.connectAccountFragment, navigation.getCurrentDestination().getId());
        });
    }

    @Test
    public void everyAccountShowsProviderHostAndItsState() {
        fixture.add(ProviderType.GITHUB, null, "max", Account.Status.ACTIVE, List.of());
        fixture.add(ProviderType.GITLAB, "http://git.example.org", "lab", Account.Status.TOKEN_REJECTED, List.of());
        fixture.add(ProviderType.GITLAB, null, "weg", Account.Status.SECRET_LOST, List.of());

        Screens.launch(AccountsFragment.class).onFragment(fragment -> {
            final FragmentAccountsBinding binding = FragmentAccountsBinding.bind(fragment.requireView());
            Screens.await(() -> Widgets.row(binding.list, 2) != null);

            final View active = Widgets.row(binding.list, 0);
            assertEquals("max", Widgets.text(active, R.id.login));
            assertEquals("GH", Widgets.text(active, R.id.tile));
            assertEquals(fragment.getString(R.string.accounts_row_description, "GitHub", "github.com"),
                    Widgets.text(active, R.id.host));
            assertEquals(View.GONE, active.findViewById(R.id.status).getVisibility());
            assertEquals("max, GitHub", active.getContentDescription().toString());

            final View rejected = Widgets.row(binding.list, 1);
            assertEquals("GL", Widgets.text(rejected, R.id.tile));
            assertEquals(fragment.getString(R.string.accounts_row_description_insecure, "GitLab", "git.example.org"),
                    Widgets.text(rejected, R.id.host));
            assertEquals(View.VISIBLE, rejected.findViewById(R.id.status).getVisibility());
            assertEquals(fragment.getString(R.string.accounts_status_rejected), Widgets.text(rejected, R.id.status));
            assertEquals("lab, GitLab, " + fragment.getString(R.string.connect_insecure_title) + ", "
                    + fragment.getString(R.string.accounts_status_rejected), rejected.getContentDescription().toString());

            assertEquals(fragment.getString(R.string.accounts_status_secret_lost),
                    Widgets.text(Widgets.row(binding.list, 2), R.id.status));
            assertEquals(View.GONE, binding.empty.getVisibility());
        });
    }

    @Test
    public void tappingAnAccountOpensIt() {
        final Account account = fixture.add(ProviderType.GITHUB, null, "max", Account.Status.ACTIVE, List.of());

        Screens.launch(AccountsFragment.class).onFragment(fragment -> {
            final FragmentAccountsBinding binding = FragmentAccountsBinding.bind(fragment.requireView());
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.accountsFragment);
            Screens.await(() -> Widgets.row(binding.list, 0) != null);

            Widgets.row(binding.list, 0).performClick();

            assertEquals(R.id.accountDetailFragment, navigation.getCurrentDestination().getId());
            assertEquals(account.id(),
                    navigation.getCurrentBackStackEntry().getArguments().getString(AccountsFragment.ARG_ACCOUNT_ID));
        });
    }

    @Test
    public void comingBackReloadsTheAccounts() {
        final Account account = fixture.add(ProviderType.GITHUB, null, "max", Account.Status.ACTIVE, List.of());
        final FragmentScenario<AccountsFragment> scenario = Screens.launch(AccountsFragment.class);
        scenario.onFragment(fragment -> Screens.await(
                () -> Widgets.row(FragmentAccountsBinding.bind(fragment.requireView()).list, 0) != null));

        scenario.moveToState(Lifecycle.State.STARTED);
        fixture.accounts.markStatus(account.id(), Account.Status.TOKEN_REJECTED);
        scenario.moveToState(Lifecycle.State.RESUMED);

        scenario.onFragment(fragment -> {
            final FragmentAccountsBinding binding = FragmentAccountsBinding.bind(fragment.requireView());
            Screens.await(() -> Widgets.row(binding.list, 0).findViewById(R.id.status).getVisibility() == View.VISIBLE);
        });
    }

    @Test
    public void aLinkedAccountIsAnnounced() {
        Screens.launch(AccountsFragment.class).onFragment(fragment -> {
            final Bundle result = new Bundle();
            result.putString(ConnectAccountFragment.RESULT_LOGIN, "max");

            fragment.getParentFragmentManager().setFragmentResult(ConnectAccountFragment.RESULT_KEY, result);

            Widgets.awaitSnackbar(fragment.requireActivity(), fragment.getString(R.string.connect_success, "max"));
        });
    }
}
