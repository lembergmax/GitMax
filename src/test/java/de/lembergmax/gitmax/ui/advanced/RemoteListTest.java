package de.lembergmax.gitmax.ui.advanced;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

import android.app.Application;
import android.os.Bundle;
import android.view.View;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.Toolbar;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.domain.model.Account;
import de.lembergmax.gitmax.domain.model.AccountEndpoint;
import de.lembergmax.gitmax.domain.model.CommitIdentity;
import de.lembergmax.gitmax.domain.model.GitFailureKind;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.ops.OperationEntry;
import de.lembergmax.gitmax.ops.OperationTexts;
import de.lembergmax.gitmax.storage.AccountJsonCodec;
import de.lembergmax.gitmax.storage.SharedPreferencesKeyValueStore;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.Taps;

import org.eclipse.jgit.api.Git;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.IOException;
import java.util.List;

/** Die Remote-Liste: hinzufügen, Adresse ändern, zwischen HTTPS, HTTP und SSH umstellen, umbenennen und entfernen. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class RemoteListTest {

    private static final String ADDRESS = "https://github.com/max/app.git";

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final Application app = ApplicationProvider.getApplicationContext();
    private File repo;

    @Before
    public void setUp() throws Exception {
        repo = AdvancedRepo.create(folder.newFolder("projekt"));
    }

    @Test
    public void aNewRemoteNeverKeepsCredentialsFromTheAddress() {
        open((fragment, root) -> {
            assertEquals(text(R.string.remotes_empty_title), Taps.text(root, R.id.empty_title));

            add(root, "origin", "https://max:geheim@github.com/max/app.git");

            row(root, "origin");
            assertEquals(ADDRESS, url("origin"));
            assertEquals(ADDRESS, Taps.text(row(root, "origin"), R.id.subtitle));
        });
    }

    @Test
    public void aSecondRemoteWithTheSameNameIsRefused() throws Exception {
        remote("origin", ADDRESS);

        open((fragment, root) -> {
            add(root, "origin", "https://github.com/max/other.git");

            Taps.awaitSnackbar(fragment, failure(GitFailureKind.ALREADY_EXISTS));
            assertEquals(ADDRESS, url("origin"));
        });
    }

    @Test
    public void theAddressCanBeChanged() throws Exception {
        remote("origin", ADDRESS);

        open((fragment, root) -> {
            act(root, "origin", R.string.remotes_set_url);
            final AlertDialog dialog = Taps.dialog();
            assertEquals(ADDRESS, Taps.fields(dialog).get(0).getText().toString());

            Taps.fields(dialog).get(0).setText(" https://github.com/max/neu.git ");
            Taps.confirm(dialog);

            Taps.awaitSnackbar(fragment, text(R.string.remotes_url_changed));
            assertEquals("https://github.com/max/neu.git", url("origin"));
        });
    }

    @Test
    public void theTransportSwitchesBetweenHttpsAndSsh() throws Exception {
        remote("origin", ADDRESS);

        open((fragment, root) -> {
            act(root, "origin", R.string.remotes_switch_ssh);
            Taps.awaitSnackbar(fragment, text(R.string.remotes_switched));
            assertEquals("git@github.com:max/app.git", url("origin"));
            Screens.await(() -> Taps.text(row(root, "origin"), R.id.subtitle).equals("git@github.com:max/app.git"));

            act(root, "origin", R.string.remotes_switch_https);
            Screens.await(() -> ADDRESS.equals(url("origin")));
        });
    }

    @Test
    public void aServerWithoutHttpsIsSwitchedBackToHttp() throws Exception {
        linkUnencrypted("git.example.test");
        remote("origin", "git@git.example.test:max/app.git");

        open((fragment, root) -> {
            act(root, "origin", R.string.remotes_switch_http);

            Screens.await(() -> "http://git.example.test/max/app.git".equals(url("origin")));
        });
    }

    @Test
    public void anAddressWithoutAHostOffersNoTransportSwitch() throws Exception {
        remote("lokal", "/srv/git/app.git");

        open((fragment, root) -> {
            tap(root, "lokal");

            assertEquals(List.of(text(R.string.remotes_set_url), text(R.string.remotes_rename), text(R.string.remotes_remove)),
                    Taps.menuLabels());
        });
    }

    @Test
    public void renamingKeepsTheAddress() throws Exception {
        remote("origin", ADDRESS);

        open((fragment, root) -> {
            act(root, "origin", R.string.remotes_rename);
            final AlertDialog dialog = Taps.dialog();
            assertEquals("origin", Taps.fields(dialog).get(0).getText().toString());
            Taps.fields(dialog).get(0).setText("upstream");
            Taps.confirm(dialog);

            Taps.awaitSnackbar(fragment, text(R.string.remotes_renamed));
            assertNull(url("origin"));
            assertEquals(ADDRESS, url("upstream"));
        });
    }

    @Test
    public void removingAsksFirst() throws Exception {
        remote("origin", ADDRESS);

        open((fragment, root) -> {
            act(root, "origin", R.string.remotes_remove);
            assertEquals(app.getString(R.string.remotes_remove_body, "origin"), Taps.message(Taps.dialog()));
            Taps.cancel(Taps.dialog());
            assertEquals(ADDRESS, url("origin"));

            act(root, "origin", R.string.remotes_remove);
            Taps.confirm(Taps.dialog());

            Taps.awaitSnackbar(fragment, text(R.string.remotes_removed));
            assertNull(url("origin"));
            Screens.await(() -> root.findViewById(R.id.empty).getVisibility() == View.VISIBLE);
            assertFalse(Taps.items(root, R.id.list).stream().anyMatch(View::isShown));
        });
    }

    /* ------------------------------------------------------------------------------------------ */

    private void open(
            final Taps.Screen test
    ) {
        final Bundle arguments = new Bundle();
        arguments.putString(AdvancedListFragment.ARG_DIRECTORY, repo.getAbsolutePath());
        arguments.putString(AdvancedListFragment.ARG_KIND, ListSources.REMOTES);
        Screens.launch(AdvancedListFragment.class, arguments).onFragment(fragment -> {
            final View root = fragment.requireView();
            Screens.await(() -> root.findViewById(R.id.progress).getVisibility() == View.INVISIBLE);
            Taps.run(test, fragment, root);
        });
    }

    private static void add(
            final View root,
            final String name,
            final String url
    ) {
        ((Toolbar) root.findViewById(R.id.toolbar)).getMenu().performIdentifierAction(R.id.action_create, 0);
        final AlertDialog dialog = Taps.dialog();
        Taps.fields(dialog).get(0).setText(name);
        Taps.fields(dialog).get(1).setText(url);
        Taps.confirm(dialog);
    }

    private static View row(
            final View root,
            final String name
    ) {
        Screens.await(() -> Taps.item(root, R.id.list, R.id.title, name) != null);
        return Taps.item(root, R.id.list, R.id.title, name);
    }

    private static void tap(
            final View root,
            final String name
    ) {
        row(root, name).findViewById(R.id.row).performClick();
    }

    private void act(
            final View root,
            final String name,
            final int action
    ) {
        tap(root, name);
        Taps.choose(text(action));
    }

    private void remote(
            final String name,
            final String address
    ) throws Exception {
        try (Git git = Git.open(repo)) {
            git.getRepository().getConfig().setString("remote", name, "url", address);
            git.getRepository().getConfig().save();
        }
    }

    private String url(
            final String remote
    ) {
        try (Git git = Git.open(repo)) {
            return git.getRepository().getConfig().getString("remote", remote, "url");
        } catch (final IOException unreadable) {
            throw new IllegalStateException(unreadable);
        }
    }

    /** Trägt ein Konto ein, das ausdrücklich unverschlüsselt (HTTP) verknüpft ist. */
    private void linkUnencrypted(
            final String host
    ) {
        final AccountEndpoint endpoint = AccountEndpoint.fromHostInput(ProviderType.GITLAB, "http://" + host).orElseThrow();
        final Account account = new Account("konto", endpoint, "max", 1L, "Max",
                new CommitIdentity("Max", "max@example.invalid"), List.of(), Account.Status.ACTIVE);
        new SharedPreferencesKeyValueStore(app, "gitmax_state").put("accounts.v1", AccountJsonCodec.encode(List.of(account)));
    }

    private String text(
            final int id
    ) {
        return app.getString(id);
    }

    private String failure(
            final GitFailureKind kind
    ) {
        return OperationTexts.failure(app, new OperationEntry.Failure(kind, "", List.of()));
    }
}
