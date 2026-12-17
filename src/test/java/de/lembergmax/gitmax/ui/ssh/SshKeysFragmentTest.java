package de.lembergmax.gitmax.ui.ssh;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.ClipboardManager;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Intent;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;

import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.testing.FragmentScenario;
import androidx.lifecycle.Lifecycle;
import androidx.navigation.testing.TestNavHostController;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.TextInputLayout;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.databinding.FragmentSimpleListBinding;
import de.lembergmax.gitmax.domain.model.Account;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.domain.model.SshKeyInfo;
import de.lembergmax.gitmax.domain.model.SshKeyType;
import de.lembergmax.gitmax.git.ssh.SshFixtures;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.SecretsFixture;
import de.lembergmax.gitmax.ui.Widgets;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowActivity;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

/** Prüft die SSH-Schlüssel: Erzeugen, Importieren, den öffentlichen Teil weitergeben und Löschen. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class SshKeysFragmentTest {

    private static final String AUTHORITY = "test.keys";

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private SecretsFixture fixture;

    @Before
    public void setUp() {
        fixture = new SecretsFixture();
        NamedFiles.NAMES.clear();
        Robolectric.buildContentProvider(NamedFiles.class).create(AUTHORITY);
    }

    @Test
    public void withoutKeysTheEmptyStateExplainsWhatAKeyIsFor() {
        screen((fragment, binding) -> {
            Screens.await(() -> binding.empty.getVisibility() == View.VISIBLE);

            assertEquals(View.GONE, binding.list.getVisibility());
            assertEquals(fragment.getString(R.string.ssh_keys_title), binding.toolbar.getTitle().toString());
            assertEquals(fragment.getString(R.string.ssh_keys_empty_title), binding.emptyTitle.getText().toString());
            assertEquals(fragment.getString(R.string.ssh_keys_empty_body), binding.emptyBody.getText().toString());
        });
    }

    @Test
    public void everyKindOfKeyShowsItsTypeAndFingerprint() throws Exception {
        fixture.sshKeys.importKey("Neu", SshFixtures.ED25519_PLAIN, null);
        fixture.sshKeys.importKey("Alt", SshFixtures.RSA_PEM, null);
        fixture.sshKeys.importKey("Kurve", SshFixtures.ECDSA, null);

        screen((fragment, binding) -> {
            Screens.await(() -> Widgets.row(binding.list, 2) != null);

            assertRow(binding, 0, "Neu", fragment.getString(R.string.ssh_key_subtitle,
                    fragment.getString(R.string.ssh_key_type_ed25519), SshFixtures.ED25519_PLAIN_FINGERPRINT));
            assertRow(binding, 1, "Alt", fragment.getString(R.string.ssh_key_subtitle,
                    fragment.getString(R.string.ssh_key_type_rsa), SshFixtures.RSA_PEM_FINGERPRINT));
            assertRow(binding, 2, "Kurve", fragment.getString(R.string.ssh_key_subtitle,
                    fragment.getString(R.string.ssh_key_type_ecdsa), SshFixtures.ECDSA_FINGERPRINT));
            assertEquals(View.GONE, binding.empty.getVisibility());
        });
    }

    @Test
    public void generatingAsksForANameAndShowsTheNewKey() {
        screen((fragment, binding) -> {
            final AlertDialog dialog = openCreate(binding);
            assertEquals(fragment.getString(R.string.ssh_keys_create), Widgets.title(dialog));
            field(dialog, 0).getEditText().setText("Mein Handy");

            Widgets.confirm(dialog);

            Widgets.awaitSnackbar(fragment.requireActivity(), fragment.getString(R.string.ssh_key_created));
            Screens.await(() -> Widgets.row(binding.list, 0) != null);
            assertEquals("Mein Handy", Widgets.text(Widgets.row(binding.list, 0), R.id.title));
            assertEquals(SshKeyType.ED25519, fixture.sshKeys.list().get(0).type());
            assertEquals("Nur der private Teil liegt im Tresor", 1, fixture.secrets.raw().size());
        });
    }

    @Test
    public void theRsaSwitchGeneratesAnRsaKey() {
        screen((fragment, binding) -> {
            final AlertDialog dialog = openCreate(binding);
            field(dialog, 0).getEditText().setText("Alter Server");
            toggle(dialog).setChecked(true);

            Widgets.confirm(dialog);

            // Ein RSA-Schlüssel mit 4096 Bit braucht auf einem langsamen Rechner länger als die übliche Wartezeit.
            awaitSlowly(() -> fixture.sshKeys.list().size() == 1);
            assertEquals(SshKeyType.RSA, fixture.sshKeys.list().get(0).type());
        });
    }

    @Test
    public void aMissingNameKeepsTheDialogOpen() {
        screen((fragment, binding) -> {
            final AlertDialog dialog = openCreate(binding);

            Widgets.confirm(dialog);

            assertTrue(dialog.isShowing());
            assertEquals(fragment.getString(R.string.files_error_invalid_name), String.valueOf(field(dialog, 0).getError()));
            assertTrue(fixture.sshKeys.isEmpty());
        });
    }

    @Test
    public void aNameThatIsTooLongIsRefused() {
        screen((fragment, binding) -> {
            final AlertDialog dialog = openCreate(binding);
            field(dialog, 0).getEditText().setText("x".repeat(61));

            Widgets.confirm(dialog);

            Widgets.awaitSnackbar(fragment.requireActivity(), fragment.getString(R.string.ssh_error_name));
            assertTrue(fixture.sshKeys.isEmpty());
        });
    }

    @Test
    public void aBrokenKeystoreIsReportedWhenGenerating() {
        fixture.breakKeystore();

        screen((fragment, binding) -> {
            final AlertDialog dialog = openCreate(binding);
            field(dialog, 0).getEditText().setText("Handy");

            Widgets.confirm(dialog);

            Widgets.awaitSnackbar(fragment.requireActivity(), fragment.getString(R.string.ssh_error_failed));
            assertTrue(fixture.sshKeys.isEmpty());
        });
    }

    @Test
    public void importingAPlainKeySuggestsTheFileNameAndStoresIt() {
        screen((fragment, binding) -> {
            pick(fragment, binding, file("laptop.pem", SshFixtures.ED25519_PLAIN));
            Screens.await(() -> ShadowDialog.getLatestDialog() != null);
            final AlertDialog dialog = Widgets.dialog();
            assertEquals(fragment.getString(R.string.ssh_key_import_title), Widgets.title(dialog));
            assertEquals(1, fields(dialog));
            assertEquals("laptop", field(dialog, 0).getEditText().getText().toString());

            Widgets.confirm(dialog);

            Widgets.awaitSnackbar(fragment.requireActivity(), fragment.getString(R.string.ssh_key_imported));
            Screens.await(() -> Widgets.row(binding.list, 0) != null);
            assertEquals(SshFixtures.ED25519_PLAIN_FINGERPRINT, fixture.sshKeys.list().get(0).fingerprint());
        });
    }

    @Test
    public void aProtectedKeyAsksForThePassphraseAndAWrongOneStoresNothing() {
        screen((fragment, binding) -> {
            pick(fragment, binding, file("alt", SshFixtures.ED25519_PROTECTED));
            Screens.await(() -> ShadowDialog.getLatestDialog() != null);
            final AlertDialog first = Widgets.dialog();
            assertEquals(2, fields(first));
            final int inputType = field(first, 1).getEditText().getInputType();
            assertEquals(InputType.TYPE_TEXT_VARIATION_PASSWORD, inputType & InputType.TYPE_MASK_VARIATION);
            field(first, 1).getEditText().setText("falsch");

            Widgets.confirm(first);

            Widgets.awaitSnackbar(fragment.requireActivity(), fragment.getString(R.string.ssh_error_wrong_passphrase));
            assertTrue(fixture.sshKeys.isEmpty());
            assertTrue(fixture.secrets.raw().isEmpty());

            pick(fragment, binding, file("alt", SshFixtures.ED25519_PROTECTED));
            Screens.await(() -> ShadowDialog.getLatestDialog() != first);
            final AlertDialog second = Widgets.dialog();
            field(second, 1).getEditText().setText(SshFixtures.PROTECTED_PASSPHRASE);
            Widgets.confirm(second);

            Widgets.awaitSnackbar(fragment.requireActivity(), fragment.getString(R.string.ssh_key_imported));
            assertEquals(SshFixtures.ED25519_PROTECTED_FINGERPRINT, fixture.sshKeys.list().get(0).fingerprint());
        });
    }

    @Test
    public void aFileThatIsNoKeyIsRefusedBeforeAnyQuestion() {
        screen((fragment, binding) -> {
            pick(fragment, binding, file("urlaub.txt", "Kein Schlüssel"));

            Widgets.awaitSnackbar(fragment.requireActivity(), fragment.getString(R.string.ssh_error_invalid));
            assertNull(ShadowDialog.getLatestDialog());
        });
    }

    @Test
    public void aHugeFileIsNotReadCompletely() {
        screen((fragment, binding) -> {
            pick(fragment, binding, file("video.pem", "x".repeat(64 * 1024 + 1)));

            Widgets.awaitSnackbar(fragment.requireActivity(), fragment.getString(R.string.ssh_error_too_large));
            assertNull(ShadowDialog.getLatestDialog());
        });
    }

    @Test
    public void aFileThatCannotBeOpenedIsReported() {
        screen((fragment, binding) -> {
            pick(fragment, binding, Uri.parse("content://" + AUTHORITY + "/weg"));

            Widgets.awaitSnackbar(fragment.requireActivity(), fragment.getString(R.string.ssh_error_read));
        });
    }

    @Test
    public void theSameKeyIsNotImportedTwice() throws Exception {
        fixture.sshKeys.importKey("Schon da", SshFixtures.ED25519_PLAIN, null);

        screen((fragment, binding) -> {
            pick(fragment, binding, file("laptop.pem", SshFixtures.ED25519_PLAIN));
            Screens.await(() -> ShadowDialog.getLatestDialog() != null);

            Widgets.confirm(Widgets.dialog());

            Widgets.awaitSnackbar(fragment.requireActivity(), fragment.getString(R.string.ssh_error_duplicate));
            assertEquals(1, fixture.sshKeys.list().size());
        });
    }

    @Test
    public void aFileWithoutANameAsksForOne() {
        screen((fragment, binding) -> {
            final Uri nameless = Uri.parse("content://" + AUTHORITY + "/ohne-namen");
            register(nameless, SshFixtures.ED25519_PLAIN);
            pick(fragment, binding, nameless);
            Screens.await(() -> ShadowDialog.getLatestDialog() != null);
            final AlertDialog dialog = Widgets.dialog();

            assertEquals("", field(dialog, 0).getEditText().getText().toString());
            Widgets.confirm(dialog);

            assertTrue(dialog.isShowing());
            assertTrue(fixture.sshKeys.isEmpty());
        });
    }

    @Test
    public void aVeryLongFileNameIsShortenedToTheLongestAllowedName() {
        screen((fragment, binding) -> {
            pick(fragment, binding, file("s".repeat(80) + ".key", SshFixtures.ED25519_PLAIN));
            Screens.await(() -> ShadowDialog.getLatestDialog() != null);

            assertEquals("s".repeat(60), field(Widgets.dialog(), 0).getEditText().getText().toString());
        });
    }

    @Test
    public void closingThePickerDoesNothing() {
        screen((fragment, binding) -> {
            assertTrue(binding.toolbar.getMenu().performIdentifierAction(R.id.action_import_key, 0));
            final ShadowActivity activity = shadowOf(fragment.requireActivity());
            final ShadowActivity.IntentForResult picker = activity.getNextStartedActivityForResult();
            assertEquals(Intent.ACTION_OPEN_DOCUMENT, picker.intent.getAction());

            activity.receiveResult(picker.intent, Activity.RESULT_CANCELED, null);
            ShadowLooper.idleMainLooper();

            assertNull(ShadowDialog.getLatestDialog());
        });
    }

    @Test
    public void theMenuLeadsToTheKnownServers() {
        screen((fragment, binding) -> {
            final TestNavHostController navigation = Screens.navigation(fragment, R.id.sshKeysFragment);

            assertTrue(binding.toolbar.getMenu().performIdentifierAction(R.id.action_known_hosts, 0));

            assertEquals(R.id.knownHostsFragment, navigation.getCurrentDestination().getId());
        });
    }

    @Test
    public void copyingPutsThePublicKeyOnTheClipboard() throws Exception {
        final SshKeyInfo key = storedKey();

        screen((fragment, binding) -> {
            openMenu(binding);

            Widgets.chooseFromMenu(fixture.app, fragment.getString(R.string.ssh_key_copy));

            assertEquals(key.publicKey(), clipboard());
            Widgets.awaitSnackbar(fragment.requireActivity(), fragment.getString(R.string.ssh_key_copied));
        });
    }

    @Test
    public void sharingHandsOverThePublicKeyOnly() throws Exception {
        final SshKeyInfo key = storedKey();

        screen((fragment, binding) -> {
            openMenu(binding);

            Widgets.chooseFromMenu(fixture.app, fragment.getString(R.string.ssh_key_share));

            final Intent chooser = shadowOf(fragment.requireActivity()).getNextStartedActivity();
            assertEquals(Intent.ACTION_CHOOSER, chooser.getAction());
            final Intent send = chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class);
            assertEquals(key.publicKey(), send.getStringExtra(Intent.EXTRA_TEXT));
            assertFalse(send.getStringExtra(Intent.EXTRA_TEXT).contains("PRIVATE KEY"));
        });
    }

    @Test
    public void withoutAnAccountThePublicHostsAreOfferedForRegistering() throws Exception {
        final SshKeyInfo key = storedKey();

        screen((fragment, binding) -> {
            openMenu(binding);
            assertTrue(Widgets.menuTitles(fixture.app)
                    .contains(fragment.getString(R.string.ssh_key_register, "gitlab.com")));

            Widgets.chooseFromMenu(fixture.app, fragment.getString(R.string.ssh_key_register, "github.com"));

            assertEquals("https://github.com/settings/ssh/new", opened(fragment).getData().toString());
            assertEquals(key.publicKey(), clipboard());
            Widgets.awaitSnackbar(fragment.requireActivity(), fragment.getString(R.string.ssh_key_register_hint));

            openMenu(binding);
            Widgets.chooseFromMenu(fixture.app, fragment.getString(R.string.ssh_key_register, "gitlab.com"));
            assertEquals("https://gitlab.com/-/user_settings/ssh_keys", opened(fragment).getData().toString());
        });
    }

    @Test
    public void withAccountsTheirOwnSettingsPagesAreOpened() throws Exception {
        storedKey();
        fixture.add(ProviderType.GITHUB, "ghe.example.org", "max", Account.Status.ACTIVE, List.of());
        fixture.add(ProviderType.GITLAB, "http://git.example.org", "lab", Account.Status.ACTIVE, List.of());

        screen((fragment, binding) -> {
            openMenu(binding);
            assertFalse(Widgets.menuTitles(fixture.app)
                    .contains(fragment.getString(R.string.ssh_key_register, "github.com")));

            Widgets.chooseFromMenu(fixture.app, fragment.getString(R.string.ssh_key_register, "ghe.example.org"));
            assertEquals("https://ghe.example.org/settings/ssh/new", opened(fragment).getData().toString());

            openMenu(binding);
            Widgets.chooseFromMenu(fixture.app, fragment.getString(R.string.ssh_key_register, "git.example.org"));
            assertEquals("http://git.example.org/-/user_settings/ssh_keys", opened(fragment).getData().toString());
        });
    }

    @Test
    public void withoutABrowserTheKeyIsStillCopied() throws Exception {
        final SshKeyInfo key = storedKey();

        screen((fragment, binding) -> {
            shadowOf(fixture.app).checkActivities(true);
            openMenu(binding);

            Widgets.chooseFromMenu(fixture.app, fragment.getString(R.string.ssh_key_register, "github.com"));

            assertEquals(key.publicKey(), clipboard());
            Widgets.awaitSnackbar(fragment.requireActivity(), fragment.getString(R.string.ssh_key_register_hint));
        });
    }

    @Test
    public void deletingAsksFirstAndRemovesTheStoredSecret() throws Exception {
        storedKey();

        screen((fragment, binding) -> {
            openMenu(binding);
            Widgets.chooseFromMenu(fixture.app, fragment.getString(R.string.ssh_key_delete));
            final AlertDialog dialog = Widgets.dialog();
            assertEquals(fragment.getString(R.string.ssh_key_delete_body, "Laptop"), Widgets.message(dialog));

            Widgets.confirm(dialog);

            Widgets.awaitSnackbar(fragment.requireActivity(), fragment.getString(R.string.ssh_key_deleted));
            Screens.await(() -> binding.empty.getVisibility() == View.VISIBLE);
            assertTrue(fixture.sshKeys.isEmpty());
            assertTrue(fixture.secrets.raw().isEmpty());
        });
    }

    @Test
    public void cancellingKeepsTheKey() throws Exception {
        storedKey();

        screen((fragment, binding) -> {
            openMenu(binding);
            Widgets.chooseFromMenu(fixture.app, fragment.getString(R.string.ssh_key_delete));

            Widgets.cancel(Widgets.dialog());

            assertEquals(1, fixture.sshKeys.list().size());
            assertEquals(1, fixture.secrets.raw().size());
        });
    }

    @Test
    public void deletingTheSigningKeyWarnsAboutCommits() throws Exception {
        final SshKeyInfo key = storedKey();
        fixture.services.settings().setSigningKeyId(key.id());
        fixture.services.settings().setSignCommits(true);

        screen((fragment, binding) -> {
            openMenu(binding);
            Widgets.chooseFromMenu(fixture.app, fragment.getString(R.string.ssh_key_delete));

            assertEquals(fragment.getString(R.string.ssh_key_delete_body, "Laptop") + "\n\n"
                    + fragment.getString(R.string.ssh_key_delete_signing), Widgets.message(Widgets.dialog()));
        });
    }

    @Test
    public void comingBackShowsKeysAddedMeanwhile() throws Exception {
        final FragmentScenario<SshKeysFragment> scenario = Screens.launch(SshKeysFragment.class);
        scenario.moveToState(Lifecycle.State.STARTED);
        storedKey();

        scenario.moveToState(Lifecycle.State.RESUMED);

        scenario.onFragment(fragment -> Screens.await(() -> Widgets.row(
                FragmentSimpleListBinding.bind(fragment.requireView()).list, 0) != null));
    }

    @Test
    public void importingWithoutAChosenFileDoesNothing() {
        final SshKeysViewModel viewModel = new SshKeysViewModel(fixture.app);

        viewModel.importPending("Handy", null);
        ShadowLooper.idleMainLooper();

        assertNull(viewModel.notices().getValue());
        assertTrue(fixture.sshKeys.isEmpty());
    }

    private SshKeyInfo storedKey() throws Exception {
        return fixture.sshKeys.importKey("Laptop", SshFixtures.ED25519_PLAIN, null);
    }

    private void screen(
            final BiConsumer<SshKeysFragment, FragmentSimpleListBinding> test
    ) {
        Screens.launch(SshKeysFragment.class).onFragment(fragment ->
                test.accept(fragment, FragmentSimpleListBinding.bind(fragment.requireView())));
    }

    private Uri file(
            final String name,
            final String content
    ) {
        final Uri uri = Uri.parse("content://" + AUTHORITY + "/" + name);
        NamedFiles.NAMES.put(uri, name);
        register(uri, content);
        return uri;
    }

    private void register(
            final Uri uri,
            final String content
    ) {
        shadowOf(fixture.app.getContentResolver())
                .registerInputStream(uri, new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8)));
    }

    /** Wählt die Datei über den Dateiauswähler des Systems. */
    private static void pick(
            final SshKeysFragment fragment,
            final FragmentSimpleListBinding binding,
            final Uri uri
    ) {
        assertTrue(binding.toolbar.getMenu().performIdentifierAction(R.id.action_import_key, 0));
        final ShadowActivity activity = shadowOf(fragment.requireActivity());
        final ShadowActivity.IntentForResult picker = activity.getNextStartedActivityForResult();
        assertNotNull(picker);
        activity.receiveResult(picker.intent, Activity.RESULT_OK, new Intent().setData(uri));
        ShadowLooper.idleMainLooper();
    }

    private static AlertDialog openCreate(
            final FragmentSimpleListBinding binding
    ) {
        assertTrue(binding.toolbar.getMenu().performIdentifierAction(R.id.action_create_key, 0));
        return Widgets.dialog();
    }

    private static void openMenu(
            final FragmentSimpleListBinding binding
    ) {
        Screens.await(() -> Widgets.row(binding.list, 0) != null);
        Widgets.row(binding.list, 0).findViewById(R.id.more).performClick();
    }

    private static Intent opened(
            final SshKeysFragment fragment
    ) {
        final Intent intent = shadowOf(fragment.requireActivity()).getNextStartedActivity();
        assertNotNull(intent);
        assertEquals(Intent.ACTION_VIEW, intent.getAction());
        return intent;
    }

    private String clipboard() {
        return fixture.app.getSystemService(ClipboardManager.class).getPrimaryClip().getItemAt(0).getText().toString();
    }

    private static int fields(
            final AlertDialog dialog
    ) {
        final ViewGroup container = dialog.findViewById(R.id.container);
        int count = 0;
        for (int index = 0; index < container.getChildCount(); index += 1) {
            if (container.getChildAt(index) instanceof TextInputLayout) {
                count += 1;
            }
        }
        return count;
    }

    private static TextInputLayout field(
            final AlertDialog dialog,
            final int position
    ) {
        final ViewGroup container = dialog.findViewById(R.id.container);
        return (TextInputLayout) container.getChildAt(position);
    }

    private static MaterialSwitch toggle(
            final AlertDialog dialog
    ) {
        final ViewGroup container = dialog.findViewById(R.id.container);
        return (MaterialSwitch) container.getChildAt(container.getChildCount() - 1);
    }

    private static void assertRow(
            final FragmentSimpleListBinding binding,
            final int position,
            final String title,
            final String subtitle
    ) {
        final View row = Widgets.row(binding.list, position);
        assertEquals(title, Widgets.text(row, R.id.title));
        assertEquals(subtitle, Widgets.text(row, R.id.subtitle));
    }

    private static void awaitSlowly(
            final BooleanSupplier condition
    ) {
        final long deadline = System.currentTimeMillis() + 90_000L;
        while (System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper();
            if (condition.getAsBoolean()) {
                return;
            }
            try {
                Thread.sleep(50L);
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(interrupted);
            }
        }
        throw new AssertionError("Die erwartete Änderung trat nicht ein");
    }

    /** Ein Dateianbieter, der wie die Dateiauswahl des Systems den Namen einer Datei nennt. */
    public static final class NamedFiles extends ContentProvider {

        static final Map<Uri, String> NAMES = new HashMap<>();

        @Override
        public boolean onCreate() {
            return true;
        }

        @Override
        public Cursor query(
                final Uri uri,
                final String[] projection,
                final String selection,
                final String[] selectionArgs,
                final String sortOrder
        ) {
            final MatrixCursor cursor = new MatrixCursor(projection);
            final String name = NAMES.get(uri);
            if (name != null) {
                cursor.addRow(new Object[] {name});
            }
            return cursor;
        }

        @Override
        public String getType(
                final Uri uri
        ) {
            return "application/octet-stream";
        }

        @Override
        public Uri insert(
                final Uri uri,
                final ContentValues values
        ) {
            throw new UnsupportedOperationException("read only");
        }

        @Override
        public int delete(
                final Uri uri,
                final String selection,
                final String[] selectionArgs
        ) {
            throw new UnsupportedOperationException("read only");
        }

        @Override
        public int update(
                final Uri uri,
                final ContentValues values,
                final String selection,
                final String[] selectionArgs
        ) {
            throw new UnsupportedOperationException("read only");
        }
    }
}
