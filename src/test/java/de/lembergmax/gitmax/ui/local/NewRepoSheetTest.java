package de.lembergmax.gitmax.ui.local;

import static de.lembergmax.gitmax.ui.local.LocalScreen.menu;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.widget.CompoundButton;
import android.widget.EditText;

import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.Fragment;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.textfield.TextInputLayout;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.domain.RepoNames;
import de.lembergmax.gitmax.domain.model.Account;
import de.lembergmax.gitmax.domain.model.GitFailureKind;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.ops.OperationEntry;
import de.lembergmax.gitmax.ops.OperationKind;
import de.lembergmax.gitmax.ops.OperationState;
import de.lembergmax.gitmax.ui.AllFilesAccessShadow;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.SecretsFixture;
import de.lembergmax.gitmax.ui.Snackbars;
import de.lembergmax.gitmax.ui.Taps;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.io.File;
import java.util.List;

/**
 * Das Sheet für ein neues Repo: was es ablehnt und was es in die Warteschlange stellt. Das Anlegen selbst lässt sich hier
 * nicht nachstellen (es nutzt die Konten mit dem Schlüsselspeicher des Geräts); geprüft wird der eingereihte Vorgang.
 */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = AllFilesAccessShadow.class)
public final class NewRepoSheetTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final LocalScreen screen = new LocalScreen(folder);
    private SecretsFixture secrets;

    @Before
    public void setUp() {
        screen.grantAccess();
        secrets = new SecretsFixture();
    }

    @After
    public void tearDown() {
        screen.stopOperations();
    }

    @Test
    public void withoutAnAccountNothingCanBeCreated() throws Exception {
        screen.workspace();

        screen.open((fragment, root) -> {
            final View sheet = openSheet(fragment, root);

            assertEquals(fragment.getString(R.string.new_repo_no_account), Taps.text(sheet, R.id.account));
            assertEquals(View.GONE, sheet.findViewById(R.id.account_change).getVisibility());
            assertEquals(View.VISIBLE, sheet.findViewById(R.id.problem).getVisibility());
            assertEquals(fragment.getString(R.string.new_repo_no_account_hint), Taps.text(sheet, R.id.problem));
            assertFalse(sheet.findViewById(R.id.confirm).isEnabled());
        });
    }

    @Test
    public void withoutAWorkspaceThereIsNoTarget() {
        account("max");

        screen.open((fragment, root) -> {
            final View sheet = openSheet(fragment, root);

            assertEquals(fragment.getString(R.string.clone_target_missing), Taps.text(sheet, R.id.problem));
            assertEquals(fragment.getString(R.string.clone_target_missing), Taps.text(sheet, R.id.target_path));
            assertFalse(sheet.findViewById(R.id.confirm).isEnabled());
        });
    }

    @Test
    public void unusableNamesAndExistingFoldersAreRefusedBeforeAnythingStarts() throws Exception {
        account("max");
        screen.repo("vorhanden");

        screen.open((fragment, root) -> {
            final View sheet = openSheet(fragment, root);
            final File workspace = screen.workspace();
            assertEquals(new File(workspace, "…").getAbsolutePath(), Taps.text(sheet, R.id.target_path));
            assertEquals(View.GONE, sheet.findViewById(R.id.problem).getVisibility());

            assertRefused(sheet, " ", fragment.getString(R.string.new_repo_error_empty));
            assertRefused(sheet, "mit leerzeichen", fragment.getString(R.string.new_repo_error_characters));
            assertRefused(sheet, ".versteckt", fragment.getString(R.string.new_repo_error_reserved));
            assertRefused(sheet, "a".repeat(RepoNames.MAX_LENGTH + 1), fragment.getString(R.string.new_repo_error_too_long));
            assertRefused(sheet, "vorhanden", fragment.getString(R.string.new_repo_error_folder_exists));
            assertTrue(screen.entries().isEmpty());

            name(sheet, "neu");
            assertEquals(new File(workspace, "neu").getAbsolutePath(), Taps.text(sheet, R.id.target_path));
        });
    }

    @Test
    public void aValidNameQueuesTheCreationAndTheActivityIsOneTapAway() throws Exception {
        account("max");
        final File workspace = screen.workspace();

        screen.open((fragment, root) -> {
            final BottomNavigationView tabs = LocalScreen.navigationBar(fragment);
            final View sheet = openSheet(fragment, root);
            name(sheet, " neues-repo ");
            ((EditText) sheet.findViewById(R.id.description)).setText("Beschreibung");
            ((CompoundButton) sheet.findViewById(R.id.option_readme)).toggle();

            sheet.findViewById(R.id.confirm).performClick();

            Screens.await(() -> screen.entries().size() == 1);
            final OperationEntry entry = screen.entries().get(0);
            assertEquals(OperationKind.CREATE, entry.kind());
            assertEquals("neues-repo", entry.title());
            assertEquals(new File(workspace, "neues-repo").getAbsolutePath(), entry.directory());
            Screens.await(() -> fragment.getChildFragmentManager().findFragmentByTag("NewRepoSheet") == null);
            Snackbars.tapAction(fragment, fragment.getString(R.string.new_repo_started));
            assertEquals(R.id.activityFragment, tabs.getSelectedItemId());
            // Das Anlegen arbeitet hier mit den Konten der App, die das Test-Konto nicht kennen: Der Vorgang scheitert sichtbar,
            // statt Erfolg zu melden.
            screen.awaitAllFinished(1);
            assertEquals(OperationState.FAILED, screen.entries().get(0).state());
            assertEquals(GitFailureKind.AUTH, screen.entries().get(0).failure().kind());
        });
    }

    @Test
    public void theChosenAccountAndFolderAreUsed() throws Exception {
        account("erste");
        final Account second = account("zweite");
        final File first = screen.workspace();
        final File other = folder.newFolder("zweiter-ordner");
        screen.services.workspace().addRoot(other);

        screen.open((fragment, root) -> {
            final View sheet = openSheet(fragment, root);
            name(sheet, "neu");
            assertEquals(View.VISIBLE, sheet.findViewById(R.id.account_change).getVisibility());
            assertEquals(View.VISIBLE, sheet.findViewById(R.id.target_change).getVisibility());

            sheet.findViewById(R.id.account_change).performClick();
            AlertDialog dialog = Taps.awaitDialog(fragment.getString(R.string.new_repo_account_label));
            assertEquals(0, dialog.getListView().getCheckedItemPosition());
            Taps.pick(dialog, 1);
            assertEquals(fragment.getString(R.string.new_repo_account, second.label()), Taps.text(sheet, R.id.account));

            sheet.findViewById(R.id.target_change).performClick();
            dialog = Taps.awaitDialog(fragment.getString(R.string.clone_target_label));
            assertEquals(List.of(first.getAbsolutePath(), other.getAbsolutePath()), List.of(
                    dialog.getListView().getAdapter().getItem(0).toString(),
                    dialog.getListView().getAdapter().getItem(1).toString()));
            Taps.pick(dialog, 1);
            assertEquals(new File(other, "neu").getAbsolutePath(), Taps.text(sheet, R.id.target_path));

            sheet.findViewById(R.id.confirm).performClick();

            Screens.await(() -> screen.entries().size() == 1);
            assertEquals(new File(other, "neu").getAbsolutePath(), screen.entries().get(0).directory());
            assertNull("Ein neues Repo wird nirgends angelegt, bevor der Vorgang läuft",
                    new File(first, "neu").list());
        });
    }

    /* Hilfen --------------------------------------------------------------------------------------- */

    private Account account(
            final String login
    ) {
        return secrets.add(ProviderType.GITHUB, "github.com", login, Account.Status.ACTIVE, List.of("repo"));
    }

    private static View openSheet(
            final Fragment fragment,
            final View root
    ) {
        menu(root, R.id.action_new_repo);
        Screens.await(() -> sheet(fragment) != null);
        return sheet(fragment);
    }

    private static View sheet(
            final Fragment fragment
    ) {
        final Fragment found = fragment.getChildFragmentManager().findFragmentByTag("NewRepoSheet");
        return found instanceof DialogFragment ? found.getView() : null;
    }

    private static void name(
            final View sheet,
            final String name
    ) {
        ((EditText) sheet.findViewById(R.id.name)).setText(name);
    }

    private static void assertRefused(
            final View sheet,
            final String name,
            final String message
    ) {
        name(sheet, name);
        sheet.findViewById(R.id.confirm).performClick();
        assertEquals(message, String.valueOf(((TextInputLayout) sheet.findViewById(R.id.name_layout)).getError()));
    }
}
