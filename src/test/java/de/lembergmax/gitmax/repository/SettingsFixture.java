package de.lembergmax.gitmax.repository;

import de.lembergmax.gitmax.domain.model.AccountEndpoint;
import de.lembergmax.gitmax.domain.model.CommitIdentity;
import de.lembergmax.gitmax.storage.AccountJsonCodec;
import de.lembergmax.gitmax.storage.AesTestCipher;
import de.lembergmax.gitmax.storage.AppSettings;
import de.lembergmax.gitmax.storage.MemoryKeyValueStore;
import de.lembergmax.gitmax.storage.RepoSettingsStore;
import de.lembergmax.gitmax.storage.SecretVault;
import de.lembergmax.gitmax.storage.WorkspaceStore;

import de.lembergmax.gitmax.domain.model.Account;
import de.lembergmax.gitmax.domain.model.ProviderType;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Eine Installation im Arbeitsspeicher: die Speicher, die eine Sicherung liest und füllt. */
final class SettingsFixture {

    final MemoryKeyValueStore store = new MemoryKeyValueStore();
    final MemoryKeyValueStore secrets = new MemoryKeyValueStore();
    final SecretVault vault = new SecretVault(secrets, new AesTestCipher());
    final AppSettings settings = new AppSettings(store);
    final WorkspaceStore workspace = new WorkspaceStore(store);
    final RepoSettingsStore repoSettings = new RepoSettingsStore(store);
    final List<File> repos = new ArrayList<>();
    final AccountRepository accounts;
    final SettingsTransfer transfer;
    private int ids;

    SettingsFixture(
            final File storage
    ) {
        accounts = new AccountRepository(store, vault, type -> null, () -> "account-" + (ids += 1));
        transfer = new SettingsTransfer(settings, workspace, accounts, repoSettings, roots -> repos, List.of(storage),
                () -> 7_000L);
    }

    /** Legt ein verknüpftes Konto samt Token an, wie es nach „Konto verbinden“ dasteht. */
    void link(
            final ProviderType provider,
            final String host,
            final long userId,
            final String token
    ) throws Exception {
        final String id = "linked-" + userId;
        final List<Account> all = new ArrayList<>(accounts.all());
        all.add(new Account(id, AccountEndpoint.fromHostInput(provider, host).orElseThrow(), "user" + userId, userId,
                "User " + userId, new CommitIdentity("User", "user@example.invalid"), List.of(), Account.Status.ACTIVE));
        store.put("accounts.v1", AccountJsonCodec.encode(all));
        vault.put("token." + id, token);
    }
}
