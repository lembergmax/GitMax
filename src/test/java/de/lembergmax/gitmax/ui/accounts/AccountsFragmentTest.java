package de.lembergmax.gitmax.ui.accounts;

import static org.junit.Assert.assertEquals;

import android.view.View;

import androidx.navigation.testing.TestNavHostController;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.databinding.FragmentAccountsBinding;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;

import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

/** Prüft die Kontenliste ohne Konto: Leerzustand und der Weg zum Verknüpfen. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class AccountsFragmentTest {

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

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
}
