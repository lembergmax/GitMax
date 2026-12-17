package de.lembergmax.gitmax.ui.accounts;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.app.Dialog;
import android.os.Bundle;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentFactory;
import androidx.fragment.app.testing.FragmentScenario;
import androidx.lifecycle.Lifecycle;
import androidx.navigation.Navigation;
import androidx.navigation.testing.TestNavHostController;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.google.android.material.chip.Chip;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.databinding.FragmentAccountDetailBinding;
import de.lembergmax.gitmax.domain.model.Account;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.provider.ProviderException;
import de.lembergmax.gitmax.provider.ProviderProfile;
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
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;

/** Prüft das Konto: Anzeige, Commit-Identität, neuen Token prüfen und speichern, Konto entfernen. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class AccountDetailFragmentTest {

    private static final String NEW_TOKEN = "ghp_ganzNeu456";

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final Application app = ApplicationProvider.getApplicationContext();
    /** Was der Anbieter auf die nächste Profilabfrage antwortet. */
    private volatile SecretsFixture.Profiles provider = (endpoint, token) -> profile(1L, "max");
    private SecretsFixture fixture;
    private TestNavHostController navigation;

    @Before
    public void setUp() {
        fixture = new SecretsFixture(type -> new SecretsFixture.ProfileClient(
                (endpoint, token) -> provider.fetch(endpoint, token)));
        navigation = new TestNavHostController(app);
        navigation.setGraph(R.navigation.nav_main);
        navigation.setCurrentDestination(R.id.accountsFragment);
        navigation.navigate(R.id.accountDetailFragment);
    }

    @Test
    public void theAccountShowsItsServerIdentityAndScopes() {
        final Account account = add(ProviderType.GITHUB, null, Account.Status.ACTIVE, List.of("repo", "workflow"));

        screen(account.id(), (fragment, binding) -> {
            assertEquals("max", binding.login.getText().toString());
            assertEquals("max", binding.toolbar.getTitle().toString());
            assertEquals("GH", binding.tile.getText().toString());
            assertEquals(fragment.getString(R.string.accounts_row_description, "GitHub", "github.com"),
                    binding.server.getText().toString());
            assertEquals("Anzeige max", binding.nameInput.getText().toString());
            assertEquals("max@example.org", binding.emailInput.getText().toString());
            assertEquals(List.of("repo", "workflow"), chips(binding));
            assertEquals(View.GONE, binding.scopesUnknown.getVisibility());
            assertEquals(View.GONE, binding.statusBanner.getVisibility());
        });
    }

    @Test
    public void unknownScopesAreSaidSo() {
        final Account account = add(ProviderType.GITLAB, null, Account.Status.ACTIVE, List.of());

        screen(account.id(), (fragment, binding) -> {
            assertEquals("GL", binding.tile.getText().toString());
            assertTrue(chips(binding).isEmpty());
            assertEquals(View.VISIBLE, binding.scopesUnknown.getVisibility());
        });
    }

    @Test
    public void aRejectedTokenIsAnnouncedInTheBanner() {
        final Account account = add(ProviderType.GITHUB, null, Account.Status.TOKEN_REJECTED, List.of());

        screen(account.id(), (fragment, binding) -> assertBanner(binding, fragment.getString(R.string.account_detail_banner_rejected)));
    }

    @Test
    public void aLostTokenIsAnnouncedInTheBanner() {
        final Account account = add(ProviderType.GITHUB, null, Account.Status.SECRET_LOST, List.of());

        screen(account.id(), (fragment, binding) ->
                assertBanner(binding, fragment.getString(R.string.account_detail_banner_secret_lost)));
    }

    @Test
    public void anUnencryptedServerIsWarnedAbout() {
        final Account account = add(ProviderType.GITLAB, "http://git.example.org", Account.Status.ACTIVE, List.of());

        screen(account.id(), (fragment, binding) -> {
            assertBanner(binding, fragment.getString(R.string.account_detail_banner_insecure));
            assertEquals(fragment.getString(R.string.accounts_row_description_insecure, "GitLab", "git.example.org"),
                    binding.server.getText().toString());
        });
    }

    @Test
    public void anEmptyNameAndABrokenEmailAreRefusedAndTheNextAttemptStartsFresh() {
        final Account account = add(ProviderType.GITHUB, null, Account.Status.ACTIVE, List.of());

        screen(account.id(), (fragment, binding) -> {
            binding.nameInput.setText("   ");
            binding.saveIdentity.performClick();
            ShadowLooper.idleMainLooper();
            assertEquals(fragment.getString(R.string.account_detail_error_name), String.valueOf(binding.nameLayout.getError()));

            binding.nameInput.setText("Max");
            binding.emailInput.setText("max-ohne-at");
            binding.saveIdentity.performClick();
            ShadowLooper.idleMainLooper();
            assertNull("Die Meldung zum Namen gilt nicht mehr", binding.nameLayout.getError());
            assertEquals(fragment.getString(R.string.account_detail_error_email), String.valueOf(binding.emailLayout.getError()));

            assertEquals("Anzeige max", fixture.accounts.find(account.id()).orElseThrow().identity().name());
        });
    }

    @Test
    public void theIdentityIsSavedWithoutSurroundingSpace() {
        final Account account = add(ProviderType.GITHUB, null, Account.Status.ACTIVE, List.of());

        screen(account.id(), (fragment, binding) -> {
            binding.nameInput.setText("  Max Muster ");
            binding.emailInput.setText(" muster@example.org ");

            binding.saveIdentity.performClick();

            Widgets.awaitSnackbar(fragment.requireActivity(), fragment.getString(R.string.account_detail_saved));
            final Account saved = fixture.accounts.find(account.id()).orElseThrow();
            assertEquals("Max Muster", saved.identity().name());
            assertEquals("muster@example.org", saved.identity().email());
        });
    }

    @Test
    public void theRenewDialogRefusesNothingAndForeignCharactersAndStaysOpen() {
        final Account account = add(ProviderType.GITHUB, null, Account.Status.ACTIVE, List.of());

        screen(account.id(), (fragment, binding) -> {
            final AlertDialog dialog = openRenew(binding);
            assertEquals(fragment.getString(R.string.account_detail_renew_title), Widgets.title(dialog));
            assertEquals(fragment.getString(R.string.account_detail_renew_body, "max"), Widgets.message(dialog));

            Widgets.confirm(dialog);
            assertEquals(fragment.getString(R.string.connect_error_token_empty), renewError(dialog));

            tokenField(dialog).setText("ghp_ä");
            Widgets.confirm(dialog);
            assertEquals(fragment.getString(R.string.connect_error_token_invalid), renewError(dialog));
            assertTrue(dialog.isShowing());
            assertEquals("alter-token-max", token(account));
        });
    }

    @Test
    public void aRejectedNewTokenKeepsTheOldOneAndIsNeverShown() {
        final Account account = add(ProviderType.GITHUB, null, Account.Status.ACTIVE, List.of());
        provider = (endpoint, token) -> {
            throw new ProviderException(ProviderException.Kind.UNAUTHORIZED, "rejected " + token, null);
        };

        screen(account.id(), (fragment, binding) -> {
            final AlertDialog dialog = openRenew(binding);
            tokenField(dialog).setText(NEW_TOKEN);

            Widgets.confirm(dialog);

            Screens.await(() -> renewLayout(dialog).getError() != null);
            assertEquals(fragment.getString(R.string.error_unauthorized), renewError(dialog));
            assertFalse(renewError(dialog).contains(NEW_TOKEN));
            assertTrue(dialog.isShowing());
            assertEquals("alter-token-max", token(account));
        });
    }

    @Test
    public void theTokenOfAnotherUserIsRefused() {
        final Account account = add(ProviderType.GITHUB, null, Account.Status.ACTIVE, List.of());
        provider = (endpoint, token) -> profile(999L, "fremd");

        screen(account.id(), (fragment, binding) -> {
            final AlertDialog dialog = openRenew(binding);
            tokenField(dialog).setText(NEW_TOKEN);

            Widgets.confirm(dialog);

            Screens.await(() -> renewLayout(dialog).getError() != null);
            assertEquals(fragment.getString(R.string.account_detail_mismatch, "fremd"), renewError(dialog));
            assertEquals("alter-token-max", token(account));
        });
    }

    @Test
    public void aGoodNewTokenIsStoredAndTheAccountIsActiveAgain() {
        final Account account = add(ProviderType.GITHUB, null, Account.Status.TOKEN_REJECTED, List.of());
        provider = (endpoint, token) -> profile(account.userId(), "max");

        screen(account.id(), (fragment, binding) -> {
            final AlertDialog dialog = openRenew(binding);
            tokenField(dialog).setText(" " + NEW_TOKEN + " ");

            Widgets.confirm(dialog);

            Widgets.awaitSnackbar(fragment.requireActivity(), fragment.getString(R.string.account_detail_renewed));
            assertFalse(dialog.isShowing());
            assertEquals(NEW_TOKEN, token(account));
            assertEquals(Account.Status.ACTIVE, fixture.accounts.find(account.id()).orElseThrow().status());
            Screens.await(() -> binding.statusBanner.getVisibility() == View.GONE);
        });
    }

    @Test
    public void aBrokenKeystoreIsReportedInTheRenewDialog() {
        final Account account = add(ProviderType.GITHUB, null, Account.Status.ACTIVE, List.of());
        provider = (endpoint, token) -> profile(account.userId(), "max");
        fixture.breakKeystore();

        screen(account.id(), (fragment, binding) -> {
            final AlertDialog dialog = openRenew(binding);
            tokenField(dialog).setText(NEW_TOKEN);

            Widgets.confirm(dialog);

            Screens.await(() -> renewLayout(dialog).getError() != null);
            assertEquals(fragment.getString(R.string.error_vault), renewError(dialog));
        });
    }

    @Test
    public void anUnexpectedFailureIsReportedAndTheNextAttemptRuns() {
        final Account account = add(ProviderType.GITHUB, null, Account.Status.ACTIVE, List.of());
        provider = (endpoint, token) -> {
            throw new IllegalStateException("broken");
        };

        screen(account.id(), (fragment, binding) -> {
            final AlertDialog dialog = openRenew(binding);
            tokenField(dialog).setText(NEW_TOKEN);
            Widgets.confirm(dialog);
            Screens.await(() -> renewLayout(dialog).getError() != null);
            assertEquals(fragment.getString(R.string.op_failure_unknown), renewError(dialog));

            provider = (endpoint, token) -> profile(account.userId(), "max");
            Widgets.confirm(dialog);

            Screens.await(() -> !dialog.isShowing());
            assertEquals(NEW_TOKEN, token(account));
        });
    }

    @Test
    public void aFailureAfterTheDialogWasClosedAppearsAsAMessage() {
        final Account account = add(ProviderType.GITHUB, null, Account.Status.ACTIVE, List.of());
        final CountDownLatch answer = new CountDownLatch(1);
        provider = (endpoint, token) -> {
            await(answer);
            throw new ProviderException(ProviderException.Kind.FORBIDDEN, "no", null);
        };

        screen(account.id(), (fragment, binding) -> {
            final AlertDialog dialog = openRenew(binding);
            tokenField(dialog).setText(NEW_TOKEN);
            Widgets.confirm(dialog);
            assertEquals(View.VISIBLE, binding.progress.getVisibility());
            // Ein zweites „Prüfen“, während der erste Versuch läuft, startet keinen weiteren.
            Widgets.confirm(dialog);
            Widgets.cancel(dialog);

            answer.countDown();

            Widgets.awaitSnackbar(fragment.requireActivity(), fragment.getString(R.string.error_forbidden));
            assertEquals(View.INVISIBLE, binding.progress.getVisibility());
        });
    }

    @Test
    public void aDoubleTapOnRenewOpensOneDialogAndItStillWorks() {
        final Account account = add(ProviderType.GITHUB, null, Account.Status.ACTIVE, List.of());

        screen(account.id(), (fragment, binding) -> {
            binding.renewToken.performClick();
            binding.renewToken.performClick();
            // Wer den oberen Dialog schließt, darf im darunter liegenden weiterarbeiten, ohne dass die App abstürzt.
            Widgets.cancel(Widgets.dialog());
            for (final Dialog other : ShadowDialog.getShownDialogs()) {
                if (other.isShowing()) {
                    Widgets.confirm((AlertDialog) other);
                }
            }

            assertEquals(1, ShadowDialog.getShownDialogs().size());
            openRenew(binding);
            assertEquals("Nach dem Schließen öffnet er sich wieder", 2, ShadowDialog.getShownDialogs().size());
        });
    }

    @Test
    public void removingAsksFirstAndDeletesAccountAndToken() {
        final Account account = add(ProviderType.GITHUB, null, Account.Status.ACTIVE, List.of());

        screen(account.id(), (fragment, binding) -> {
            binding.removeAccount.performClick();
            final AlertDialog dialog = Widgets.dialog();
            assertEquals(fragment.getString(R.string.account_detail_remove_body), Widgets.message(dialog));

            Widgets.confirm(dialog);

            Screens.await(() -> navigation.getCurrentDestination().getId() == R.id.accountsFragment);
            assertTrue(fixture.accounts.all().isEmpty());
            assertTrue(fixture.secrets.raw().isEmpty());
        });
    }

    @Test
    public void cancellingKeepsTheAccount() {
        final Account account = add(ProviderType.GITHUB, null, Account.Status.ACTIVE, List.of());

        screen(account.id(), (fragment, binding) -> {
            binding.removeAccount.performClick();

            Widgets.cancel(Widgets.dialog());

            assertEquals(1, fixture.accounts.all().size());
            assertEquals("alter-token-max", token(account));
            assertEquals(R.id.accountDetailFragment, navigation.getCurrentDestination().getId());
        });
    }

    @Test
    public void anAccountThatIsGoneLeadsBackToTheList() {
        final FragmentScenario<AccountDetailFragment> scenario = launch("gibt-es-nicht");

        scenario.onFragment(fragment ->
                Screens.await(() -> navigation.getCurrentDestination().getId() == R.id.accountsFragment));
    }

    @Test
    public void withoutAnAccountTheScreenLeadsBackToTheList() {
        final FragmentScenario<AccountDetailFragment> scenario = launch(null);

        scenario.onFragment(fragment -> assertEquals(R.id.accountsFragment, navigation.getCurrentDestination().getId()));
    }

    @Test
    public void leavingTheScreenClosesTheRenewDialog() {
        final Account account = add(ProviderType.GITHUB, null, Account.Status.ACTIVE, List.of());
        final FragmentScenario<AccountDetailFragment> scenario = launch(account.id());
        final List<AlertDialog> opened = new ArrayList<>();
        scenario.onFragment(fragment -> {
            final FragmentAccountDetailBinding binding = FragmentAccountDetailBinding.bind(fragment.requireView());
            Screens.await(() -> binding.login.length() > 0);
            opened.add(openRenew(binding));
        });

        scenario.moveToState(Lifecycle.State.DESTROYED);
        ShadowLooper.idleMainLooper();

        assertFalse(opened.get(0).isShowing());
    }

    private Account add(
            final ProviderType type,
            final String server,
            final Account.Status status,
            final List<String> scopes
    ) {
        return fixture.add(type, server, "max", status, scopes);
    }

    private String token(
            final Account account
    ) {
        return fixture.token(account.id());
    }

    private FragmentScenario<AccountDetailFragment> launch(
            final String accountId
    ) {
        final Bundle arguments = new Bundle();
        if (accountId != null) {
            arguments.putString(AccountsFragment.ARG_ACCOUNT_ID, accountId);
        }
        // Der Navigationsregler muss schon hängen, bevor der Bildschirm seine Ansicht einrichtet: Er führt dabei selbst zurück.
        final FragmentFactory factory = new FragmentFactory() {
            @NonNull
            @Override
            public Fragment instantiate(
                    @NonNull final ClassLoader loader,
                    @NonNull final String className
            ) {
                final AccountDetailFragment fragment = new AccountDetailFragment();
                fragment.getViewLifecycleOwnerLiveData().observeForever(owner -> {
                    if (owner != null) {
                        Navigation.setViewNavController(fragment.requireView(), navigation);
                    }
                });
                return fragment;
            }
        };
        return FragmentScenario.launchInContainer(AccountDetailFragment.class, arguments, R.style.Theme_GitMax, factory);
    }

    private void screen(
            final String accountId,
            final BiConsumer<AccountDetailFragment, FragmentAccountDetailBinding> test
    ) {
        launch(accountId).onFragment(fragment -> {
            final FragmentAccountDetailBinding binding = FragmentAccountDetailBinding.bind(fragment.requireView());
            Screens.await(() -> binding.login.length() > 0);
            test.accept(fragment, binding);
        });
    }

    private static ProviderProfile profile(
            final long userId,
            final String login
    ) {
        return new ProviderProfile(login, userId, "Max", "max@example.org", List.of("repo"));
    }

    private static void assertBanner(
            final FragmentAccountDetailBinding binding,
            final String expected
    ) {
        assertEquals(View.VISIBLE, binding.statusBanner.getVisibility());
        assertEquals(expected, binding.statusBanner.getText().toString());
    }

    private static List<String> chips(
            final FragmentAccountDetailBinding binding
    ) {
        final List<String> texts = new ArrayList<>();
        for (int index = 0; index < binding.scopes.getChildCount(); index += 1) {
            texts.add(((Chip) binding.scopes.getChildAt(index)).getText().toString());
        }
        return texts;
    }

    private static AlertDialog openRenew(
            final FragmentAccountDetailBinding binding
    ) {
        binding.renewToken.performClick();
        return Widgets.dialog();
    }

    private static TextInputLayout renewLayout(
            final AlertDialog dialog
    ) {
        return dialog.findViewById(R.id.token_layout);
    }

    private static TextInputEditText tokenField(
            final AlertDialog dialog
    ) {
        return dialog.findViewById(R.id.token_input);
    }

    private static String renewError(
            final AlertDialog dialog
    ) {
        return String.valueOf(renewLayout(dialog).getError());
    }

    private static void await(
            final CountDownLatch latch
    ) {
        try {
            assertTrue(latch.await(10, TimeUnit.SECONDS));
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
