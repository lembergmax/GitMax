package de.lembergmax.gitmax.storage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import de.lembergmax.gitmax.domain.model.Account;
import de.lembergmax.gitmax.domain.model.AccountEndpoint;
import de.lembergmax.gitmax.domain.model.CommitIdentity;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.domain.model.RepoPreferences;
import de.lembergmax.gitmax.domain.model.SettingsBackup;
import de.lembergmax.gitmax.domain.model.SettingsSnapshot;
import de.lembergmax.gitmax.domain.model.UpdateRequest;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

import java.util.List;
import java.util.Map;

public final class SettingsBackupCodecTest {

    private static final CommitIdentity IDENTITY = new CommitIdentity("Max", "max@example.invalid");

    private static Account account(
            final ProviderType provider,
            final String hostInput,
            final long userId
    ) {
        return new Account("id-" + userId, AccountEndpoint.fromHostInput(provider, hostInput).orElseThrow(), "user" + userId,
                userId, "User " + userId, IDENTITY, List.of("repo"), Account.Status.ACTIVE);
    }

    private static SettingsBackup backup() {
        return new SettingsBackup("install-1", 42L, new SettingsSnapshot(
                Map.of("theme", "DARK", "wifiOnly", "true"),
                List.of("/storage/emulated/0/Documents"),
                "/storage/emulated/0/Documents",
                List.of(account(ProviderType.GITHUB, "github.com", 1L),
                        account(ProviderType.GITLAB, "http://gitlab.example.invalid:8080", 2L)),
                List.of(new RepoPreferences("/storage/emulated/0/Documents/a", IDENTITY, UpdateRequest.Strategy.REBASE, false, true),
                        new RepoPreferences("/storage/emulated/0/Documents/b", null, UpdateRequest.Strategy.FAST_FORWARD_ONLY, true, false))));
    }

    @Test
    public void whatIsWrittenComesBackWithAccountsThatStillNeedTheirToken() throws Exception {
        final SettingsBackup read = SettingsBackupCodec.decode(SettingsBackupCodec.encode(backup()));

        assertEquals("install-1", read.installId());
        assertEquals(42L, read.savedAtMillis());
        assertEquals(backup().content().preferences(), read.content().preferences());
        assertEquals(backup().content().workspaceRoots(), read.content().workspaceRoots());
        assertEquals(backup().content().repos(), read.content().repos());
        assertEquals(2, read.content().accounts().size());
        final Account gitlab = read.content().accounts().get(1);
        assertEquals("http://gitlab.example.invalid:8080/api/v4", gitlab.endpoint().apiBaseUrl());
        assertEquals(2L, gitlab.userId());
        assertEquals(IDENTITY, gitlab.identity());
        assertEquals(List.of("repo"), gitlab.scopes());
        assertEquals(Account.Status.SECRET_LOST, gitlab.status());
        assertEquals("https://api.github.com", read.content().accounts().get(0).endpoint().apiBaseUrl());
    }

    @Test
    public void theFileCarriesNeitherAccountIdsNorStatesNorApiAddresses() {
        final String text = SettingsBackupCodec.encode(backup());

        assertFalse(text.contains("id-1"));
        assertFalse(text.contains("ACTIVE"));
        assertFalse(text.contains("apiBaseUrl"));
        assertFalse(text.toLowerCase().contains("token"));
    }

    /** Die Datei liegt im öffentlichen Speicher: Ein untergeschobener Server darf keinen Token bekommen können. */
    @Test
    public void anAccountWhoseHostIsNotAPlainHostNameIsLeftOut() throws Exception {
        for (final String host : new String[]{"evil.example.invalid/api", "user@evil.example.invalid", "https://evil.example.invalid",
                "GitLab.example.invalid", "", "  "}) {
            final SettingsSnapshot snapshot = SettingsBackupCodec.decode(withAccountHost(host)).content();

            assertTrue(host, snapshot.accounts().isEmpty());
        }
    }

    @Test
    public void theApiAddressInAFileIsIgnored() throws Exception {
        final JSONObject root = new JSONObject(SettingsBackupCodec.encode(backup()));
        final JSONObject node = root.getJSONObject("content").getJSONArray("accounts").getJSONObject(0);
        node.put("apiBaseUrl", "https://evil.example.invalid");
        node.put("insecure", true);

        final Account account = SettingsBackupCodec.decode(root.toString()).content().accounts().get(0);

        // Die öffentlichen Hosts sprechen immer HTTPS, was auch in der Datei steht.
        assertEquals("https://api.github.com", account.endpoint().apiBaseUrl());
    }

    @Test
    public void otherFilesAreNoBackups() {
        for (final String text : new String[]{"", "nonsense", "[]", "{}", "{\"format\":\"other\",\"version\":1}",
                "{\"format\":\"gitmax-settings\",\"version\":1}"}) {
            final BackupFormatException thrown = assertThrows(text, BackupFormatException.class,
                    () -> SettingsBackupCodec.decode(text));

            assertEquals(BackupFormatException.Reason.NOT_A_BACKUP, thrown.reason());
        }
    }

    @Test
    public void aNewerFormatIsRefused() {
        final BackupFormatException thrown = assertThrows(BackupFormatException.class,
                () -> SettingsBackupCodec.decode("{\"format\":\"gitmax-settings\",\"version\":2,\"content\":{}}"));

        assertEquals(BackupFormatException.Reason.NEWER_VERSION, thrown.reason());
    }

    @Test
    public void unusableEntriesFallAwayAndTheRestStays() throws Exception {
        final JSONObject root = new JSONObject(SettingsBackupCodec.encode(backup()));
        final JSONObject content = root.getJSONObject("content");
        content.put("accounts", new JSONArray().put("not an object").put(new JSONObject().put("provider", "NOBODY")));
        content.put("repos", new JSONArray()
                .put(new JSONObject().put("path", ""))
                .put(new JSONObject().put("path", "/storage/emulated/0/c").put("strategy", "SQUASH")
                        .put("identityName", "Only a name")));
        content.put("workspaceRoots", new JSONArray().put("").put("/storage/emulated/0/c"));
        content.remove("preferences");

        final SettingsSnapshot snapshot = SettingsBackupCodec.decode(root.toString()).content();

        assertTrue(snapshot.accounts().isEmpty());
        assertTrue(snapshot.preferences().isEmpty());
        assertEquals(List.of("/storage/emulated/0/c"), snapshot.workspaceRoots());
        assertEquals(1, snapshot.repos().size());
        assertNull(snapshot.repos().get(0).identity());
        assertEquals(UpdateRequest.Strategy.MERGE, snapshot.repos().get(0).strategy());
        assertTrue(snapshot.repos().get(0).backgroundFetch());
    }

    @Test
    public void theFingerprintIgnoresWhenAndByWhomItWasWritten() throws Exception {
        final SettingsBackup other = new SettingsBackup("install-2", 99L, backup().content());

        assertEquals(SettingsBackupCodec.fingerprint(backup().content()), SettingsBackupCodec.fingerprint(other.content()));
    }

    private static String withAccountHost(
            final String host
    ) throws JSONException {
        final JSONObject root = new JSONObject(SettingsBackupCodec.encode(backup()));
        final JSONObject content = root.getJSONObject("content");
        final JSONObject node = content.getJSONArray("accounts").getJSONObject(1);
        node.put("host", host);
        content.put("accounts", new JSONArray().put(node));
        return root.toString();
    }
}
