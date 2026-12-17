package de.lembergmax.gitmax.ui.accounts;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.view.View;
import android.view.inputmethod.EditorInfo;

import androidx.appcompat.app.AlertDialog;
import androidx.navigation.testing.TestNavHostController;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.google.android.material.textfield.TextInputLayout;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.databinding.FragmentConnectAccountBinding;
import de.lembergmax.gitmax.domain.model.Account;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.provider.FakeServer;
import de.lembergmax.gitmax.provider.ProviderException;
import de.lembergmax.gitmax.provider.ProviderProfile;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.SecretsFixture;
import de.lembergmax.gitmax.ui.Widgets;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;

import java.io.IOException;
import java.net.ServerSocket;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;

/** Prüft „Konto verbinden“: Eingaben, Bestätigung unverschlüsselter Server, Fehlerpfade und den Erfolg. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class ConnectAccountFragmentTest {

    private static final String TOKEN = "ghp_sehrGeheim123";
    private static final String GITHUB_USER = "{\"login\":\"max\",\"id\":7,\"name\":\"Max Muster\",\"email\":\"max@example.org\"}";

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private SecretsFixture fixture;
    private FakeServer server;

    @Before
    public void setUp() throws IOException {
        fixture = new SecretsFixture();
        server = new FakeServer();
    }

    @After
    public void tearDown() {
        server.close();
    }

    @Test
    public void theProviderChoiceSwapsTheHelpAndTheServerTexts() {
        screen((fragment, binding) -> {
            assertEquals(R.id.provider_github, binding.providerToggle.getCheckedButtonId());
            assertEquals(fragment.getString(R.string.connect_token_help_github), binding.tokenHelp.getText().toString());
            assertEquals(fragment.getString(R.string.connect_custom_server_github), binding.customServer.getText().toString());

            binding.providerGitlab.performClick();

            assertEquals(fragment.getString(R.string.connect_token_help_gitlab), binding.tokenHelp.getText().toString());
            assertEquals(fragment.getString(R.string.connect_custom_server_gitlab), binding.customServer.getText().toString());
            assertEquals(fragment.getString(R.string.connect_server_hint_gitlab), binding.hostLayout.getHint().toString());

            binding.providerGithub.performClick();

            assertEquals(fragment.getString(R.string.connect_token_help_github), binding.tokenHelp.getText().toString());
            assertEquals(fragment.getString(R.string.connect_server_hint_github), binding.hostLayout.getHint().toString());
        });
    }

    @Test
    public void theServerFieldOnlyShowsForAnOwnServer() {
        screen((fragment, binding) -> {
            assertEquals(View.GONE, binding.hostLayout.getVisibility());

            binding.customServer.setChecked(true);
            binding.submit.performClick();

            assertEquals(View.VISIBLE, binding.hostLayout.getVisibility());
            assertEquals(fragment.getString(R.string.connect_error_host), error(binding.hostLayout));

            binding.hostInput.setText("g");
            assertNull("Weitertippen räumt die Meldung weg", binding.hostLayout.getError());

            binding.customServer.setChecked(false);
            assertEquals(View.GONE, binding.hostLayout.getVisibility());
        });
    }

    @Test
    public void anInvalidServerAddressIsReportedAtTheServerField() {
        screen((fragment, binding) -> {
            binding.customServer.setChecked(true);
            binding.hostInput.setText("kein server");
            binding.tokenInput.setText(TOKEN);

            binding.submit.performClick();

            assertEquals(fragment.getString(R.string.connect_error_host), error(binding.hostLayout));
            assertTrue(fixture.accounts.all().isEmpty());
        });
    }

    @Test
    public void anEmptyTokenIsReportedAtTheTokenFieldUntilTypingGoesOn() {
        screen((fragment, binding) -> {
            binding.tokenInput.setText(" ​ ");

            binding.submit.performClick();

            assertEquals(fragment.getString(R.string.connect_error_token_empty), error(binding.tokenLayout));
            binding.tokenInput.setText("x");
            assertNull(binding.tokenLayout.getError());
        });
    }

    @Test
    public void aTokenWithForeignCharactersIsRefusedBeforeAnyRequestAndNotRepeated() {
        screen((fragment, binding) -> {
            binding.tokenInput.setText("ghp_geh€im");

            binding.submit.performClick();

            assertEquals(fragment.getString(R.string.connect_error_token_invalid), error(binding.tokenLayout));
            assertFalse(error(binding.tokenLayout).contains("geh€im"));
            assertTrue(fixture.accounts.all().isEmpty());
        });
    }

    @Test
    public void theTokenPageOfGithubOpensInTheBrowser() {
        screen((fragment, binding) -> {
            binding.createToken.performClick();

            final Intent opened = shadowOf(fragment.requireActivity()).getNextStartedActivity();
            assertEquals(Intent.ACTION_VIEW, opened.getAction());
            assertEquals("https://github.com/settings/tokens/new?scopes=repo,workflow&description=GitMax",
                    opened.getData().toString());
        });
    }

    @Test
    public void theTokenPageOfAnOwnUnencryptedGitlabUsesHttp() {
        screen((fragment, binding) -> {
            binding.providerGitlab.performClick();
            binding.customServer.setChecked(true);
            binding.hostInput.setText("http://git.example.org:8080/gitlab");

            binding.createToken.performClick();

            final Intent opened = shadowOf(fragment.requireActivity()).getNextStartedActivity();
            assertEquals("http://git.example.org:8080/-/user_settings/personal_access_tokens?name=GitMax"
                    + "&scopes=api,read_repository,write_repository", opened.getData().toString());
        });
    }

    @Test
    public void createTokenWithoutAServerAddressAsksForIt() {
        screen((fragment, binding) -> {
            binding.customServer.setChecked(true);

            binding.createToken.performClick();

            assertEquals(fragment.getString(R.string.connect_error_host), error(binding.hostLayout));
            assertNull(shadowOf(fragment.requireActivity()).getNextStartedActivity());
        });
    }

    @Test
    public void withoutABrowserAHintAppears() {
        screen((fragment, binding) -> {
            shadowOf(fixture.app).checkActivities(true);

            binding.createToken.performClick();

            Widgets.awaitSnackbar(fragment.requireActivity(), fragment.getString(R.string.connect_browser_missing));
        });
    }

    @Test
    public void pastingTakesTheClipboardWithoutTheSurroundingSpace() {
        screen((fragment, binding) -> {
            fixture.app.getSystemService(ClipboardManager.class)
                    .setPrimaryClip(ClipData.newPlainText("token", "  " + TOKEN + "\n"));

            binding.paste.performClick();

            assertEquals(TOKEN, binding.tokenInput.getText().toString());
            assertEquals(TOKEN.length(), binding.tokenInput.getSelectionStart());
        });
    }

    @Test
    public void anEmptyClipboardIsReported() {
        screen((fragment, binding) -> {
            binding.paste.performClick();

            Widgets.awaitSnackbar(fragment.requireActivity(), fragment.getString(R.string.connect_clipboard_empty));
            assertEquals("", binding.tokenInput.getText().toString());

            fixture.app.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("leer", "   "));
            binding.paste.performClick();
            assertEquals("", binding.tokenInput.getText().toString());
        });
    }

    @Test
    public void anUnencryptedServerNeedsAConfirmationAndCancelSendsNothing() {
        screen((fragment, binding) -> {
            fill(binding, server.url(), TOKEN);

            binding.submit.performClick();

            final AlertDialog dialog = Widgets.dialog();
            assertEquals(fragment.getString(R.string.connect_insecure_title), Widgets.title(dialog));
            assertTrue(Widgets.message(dialog).contains(server.url().substring("http://".length())));
            Widgets.cancel(dialog);
            assertTrue(server.requests().isEmpty());
            assertTrue(fixture.accounts.all().isEmpty());
            assertTrue(fixture.secrets.raw().isEmpty());
        });
    }

    @Test
    public void confirmingLinksAGithubEnterpriseAccountAndReturnsToTheList() {
        server.on("/api/v3/user", FakeServer.Reply.ok(GITHUB_USER, Map.of("X-OAuth-Scopes", "repo, workflow")));

        screen((fragment, binding) -> {
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.accountsFragment);
            navigation.navigate(R.id.connectAccountFragment);
            final AtomicReference<String> login = new AtomicReference<>();
            fragment.getParentFragmentManager().setFragmentResultListener(ConnectAccountFragment.RESULT_KEY, fragment,
                    (key, result) -> login.set(result.getString(ConnectAccountFragment.RESULT_LOGIN)));
            fill(binding, server.url(), TOKEN);

            submitAndConfirm(binding);

            Screens.await(() -> login.get() != null);
            assertEquals("max", login.get());
            assertEquals(R.id.accountsFragment, navigation.getCurrentDestination().getId());
            final Account account = fixture.accounts.all().get(0);
            assertEquals(ProviderType.GITHUB, account.endpoint().provider());
            assertTrue(account.endpoint().isInsecure());
            assertEquals("max@example.org", account.identity().email());
            assertEquals(List.of("repo", "workflow"), account.scopes());
            assertEquals("Bearer " + TOKEN, server.requests().get(0).header("Authorization"));
            assertEquals(1, fixture.secrets.raw().size());
        });
    }

    @Test
    public void aGitlabAccountIsLinkedThroughApiV4() {
        server.on("/api/v4/user", FakeServer.Reply.ok("{\"username\":\"maxl\",\"id\":3,\"name\":\"Max\"}"));

        screen((fragment, binding) -> {
            Screens.navigation(fragment, R.id.accountsFragment).navigate(R.id.connectAccountFragment);
            binding.providerGitlab.performClick();
            fill(binding, server.url(), TOKEN);

            submitAndConfirm(binding);

            Screens.await(() -> fixture.accounts.all().size() == 1);
            assertEquals(ProviderType.GITLAB, fixture.accounts.all().get(0).endpoint().provider());
            assertEquals("maxl", fixture.accounts.all().get(0).login());
        });
    }

    @Test
    public void aRejectedTokenIsReportedAtTheTokenFieldAndNeverShown() {
        server.on("/api/v3/user", FakeServer.Reply.status(401, "{\"message\":\"Bad credentials " + TOKEN + "\"}"));

        screen((fragment, binding) -> {
            fill(binding, server.url(), TOKEN);

            submitAndConfirm(binding);

            Screens.await(() -> binding.tokenLayout.getError() != null);
            assertEquals(fragment.getString(R.string.error_unauthorized), error(binding.tokenLayout));
            assertFalse(error(binding.tokenLayout).contains(TOKEN));
            assertNull(binding.hostLayout.getError());
            assertTrue("Ein abgelehnter Token wird nicht gespeichert", fixture.secrets.raw().isEmpty());
            assertTrue(fixture.accounts.all().isEmpty());
            assertTrue(binding.submit.isEnabled());
        });
    }

    @Test
    public void aTokenWithoutTheRightsIsReportedAtTheTokenField() {
        server.on("/api/v3/user", FakeServer.Reply.status(403, "{}"));

        screen((fragment, binding) -> {
            fill(binding, server.url(), TOKEN);

            submitAndConfirm(binding);

            Screens.await(() -> binding.tokenLayout.getError() != null);
            assertEquals(fragment.getString(R.string.error_forbidden), error(binding.tokenLayout));
        });
    }

    @Test
    public void anAddressWithoutAnApiPointsAtTheServerAndSuggestsHttps() {
        screen((fragment, binding) -> {
            fill(binding, server.url(), TOKEN);

            submitAndConfirm(binding);

            Screens.await(() -> binding.hostLayout.getError() != null);
            assertEquals(fragment.getString(R.string.error_not_found) + " " + fragment.getString(R.string.connect_hint_try_https),
                    error(binding.hostLayout));
            assertNull(binding.tokenLayout.getError());
        });
    }

    @Test
    public void anUnreachableServerOverHttpsSuggestsHttp() throws IOException {
        final String closed = "https://127.0.0.1:" + closedPort();

        screen((fragment, binding) -> {
            fill(binding, closed, TOKEN);

            binding.submit.performClick();

            Screens.await(() -> binding.hostLayout.getError() != null);
            assertEquals(fragment.getString(R.string.error_network) + " " + fragment.getString(R.string.connect_hint_try_http),
                    error(binding.hostLayout));
        });
    }

    @Test
    public void aServerErrorAppearsAsAMessageWithTheHint() {
        server.on("/api/v3/user", FakeServer.Reply.status(500, "{\"message\":\"" + TOKEN + "\"}"));

        screen((fragment, binding) -> {
            fill(binding, server.url(), TOKEN);

            submitAndConfirm(binding);

            Widgets.awaitSnackbar(fragment.requireActivity(),
                    fragment.getString(R.string.error_server) + " " + fragment.getString(R.string.connect_hint_try_https));
            assertNull(binding.hostLayout.getError());
            assertNull(binding.tokenLayout.getError());
        });
    }

    @Test
    public void aReachedRateLimitNamesTheWaitingTimeWithoutAHintAboutTheAddress() {
        server.on("/api/v3/user", FakeServer.Reply.status(429, "{}", Map.of("Retry-After", "120")));

        screen((fragment, binding) -> {
            fill(binding, server.url(), TOKEN);

            submitAndConfirm(binding);

            Widgets.awaitSnackbar(fragment.requireActivity(),
                    fragment.getResources().getQuantityString(R.plurals.error_rate_limited, 2, 2));
        });
    }

    @Test
    public void onThePublicHostAConnectionProblemIsAMessageWithoutHint() {
        fixture = new SecretsFixture(provider -> new SecretsFixture.ProfileClient((endpoint, token) -> {
            throw new ProviderException(ProviderException.Kind.NETWORK, "offline", null);
        }));

        screen((fragment, binding) -> {
            binding.tokenInput.setText(TOKEN);

            binding.submit.performClick();

            Widgets.awaitSnackbar(fragment.requireActivity(), fragment.getString(R.string.error_network));
            assertNull("Ohne eigenen Server gibt es kein Server-Feld", binding.hostLayout.getError());
        });
    }

    @Test
    public void aBrokenKeystoreIsReportedAndNothingIsSaved() {
        server.on("/api/v3/user", FakeServer.Reply.ok(GITHUB_USER));
        fixture.breakKeystore();

        screen((fragment, binding) -> {
            fill(binding, server.url(), TOKEN);

            submitAndConfirm(binding);

            Widgets.awaitSnackbar(fragment.requireActivity(), fragment.getString(R.string.error_vault));
            assertTrue(fixture.accounts.all().isEmpty());
        });
    }

    @Test
    public void anUnexpectedFailureUnlocksTheScreenAgain() {
        fixture = new SecretsFixture(provider -> new SecretsFixture.ProfileClient((endpoint, token) -> {
            throw new IllegalStateException("broken");
        }));

        screen((fragment, binding) -> {
            binding.tokenInput.setText(TOKEN);

            binding.submit.performClick();

            Widgets.awaitSnackbar(fragment.requireActivity(), fragment.getString(R.string.op_failure_unknown));
            assertTrue(binding.submit.isEnabled());
            assertEquals(fragment.getString(R.string.connect_submit), binding.submit.getText().toString());
        });
    }

    @Test
    public void whileTheTokenIsCheckedEverythingIsLockedAndASecondTryIsIgnored() {
        final CountDownLatch answer = new CountDownLatch(1);
        final AtomicInteger requests = new AtomicInteger();
        fixture = new SecretsFixture(provider -> new SecretsFixture.ProfileClient((endpoint, token) -> {
            requests.incrementAndGet();
            await(answer);
            return new ProviderProfile("max", 7L, "Max", "max@example.org", List.of());
        }));

        screen((fragment, binding) -> {
            Screens.navigation(fragment, R.id.accountsFragment).navigate(R.id.connectAccountFragment);
            binding.tokenInput.setText(TOKEN);

            binding.tokenInput.onEditorAction(EditorInfo.IME_ACTION_DONE);
            ShadowLooper.idleMainLooper();

            assertFalse(binding.submit.isEnabled());
            assertFalse(binding.paste.isEnabled());
            assertFalse(binding.createToken.isEnabled());
            assertFalse(binding.tokenLayout.isEnabled());
            assertEquals(fragment.getString(R.string.connect_busy), binding.submit.getText().toString());
            assertEquals(View.VISIBLE, binding.progress.getVisibility());
            binding.tokenInput.onEditorAction(EditorInfo.IME_ACTION_DONE);

            answer.countDown();
            Screens.await(() -> fixture.accounts.all().size() == 1);
            assertEquals("Ein zweiter Versuch während des ersten fragt nicht noch einmal", 1, requests.get());
        });
    }

    @Test
    public void otherKeyboardActionsDoNotSubmit() {
        screen((fragment, binding) -> {
            binding.tokenInput.onEditorAction(EditorInfo.IME_ACTION_NEXT);
            ShadowLooper.idleMainLooper();

            assertNull(binding.tokenLayout.getError());
            assertNull(ShadowDialog.getLatestDialog());
        });
    }

    @Test
    public void theViewModelRefusesAnUnconfirmedUnencryptedConnection() {
        final ConnectViewModel viewModel = new ConnectViewModel(fixture.app);

        viewModel.connect(ProviderType.GITHUB, true, server.url(), TOKEN, false);

        final ConnectViewModel.Outcome outcome = viewModel.outcome().getValue().consume();
        assertNotNull(outcome);
        assertFalse(outcome.success());
        assertEquals(ConnectViewModel.Field.HOST, outcome.field());
        assertEquals(fixture.app.getString(R.string.connect_error_insecure_unconfirmed), outcome.message());
        assertTrue(server.requests().isEmpty());
    }

    private void screen(
            final BiConsumer<ConnectAccountFragment, FragmentConnectAccountBinding> test
    ) {
        Screens.launch(ConnectAccountFragment.class).onFragment(fragment ->
                test.accept(fragment, FragmentConnectAccountBinding.bind(fragment.requireView())));
    }

    private static void fill(
            final FragmentConnectAccountBinding binding,
            final String server,
            final String token
    ) {
        binding.customServer.setChecked(true);
        binding.hostInput.setText(server);
        binding.tokenInput.setText(token);
    }

    private static void submitAndConfirm(
            final FragmentConnectAccountBinding binding
    ) {
        binding.submit.performClick();
        Widgets.confirm(Widgets.dialog());
    }

    private static String error(
            final TextInputLayout layout
    ) {
        return String.valueOf(layout.getError());
    }

    private static int closedPort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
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
