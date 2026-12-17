package de.lembergmax.gitmax.ui;

import android.app.Application;

import androidx.test.core.app.ApplicationProvider;

import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.domain.model.Account;
import de.lembergmax.gitmax.domain.model.AccountEndpoint;
import de.lembergmax.gitmax.domain.model.CommitIdentity;
import de.lembergmax.gitmax.domain.model.NewRepo;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.domain.model.RemoteRepo;
import de.lembergmax.gitmax.git.ssh.SshKeyStore;
import de.lembergmax.gitmax.provider.GitProviderClient;
import de.lembergmax.gitmax.provider.ProviderClients;
import de.lembergmax.gitmax.provider.ProviderException;
import de.lembergmax.gitmax.provider.ProviderProfile;
import de.lembergmax.gitmax.repository.AccountRepository;
import de.lembergmax.gitmax.storage.AccountJsonCodec;
import de.lembergmax.gitmax.storage.MemoryKeyValueStore;
import de.lembergmax.gitmax.storage.SecretCipher;
import de.lembergmax.gitmax.storage.SecretVault;
import de.lembergmax.gitmax.storage.VaultException;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

/**
 * Gemeinsames der Tests zu Konten und SSH-Schlüsseln: Speicher im Arbeitsspeicher statt Android-Keystore (den es unter Robolectric
 * nicht gibt). Die App der laufenden Tests nutzt danach diese Konten und Schlüssel.
 */
public final class SecretsFixture {

    public final Application app = ApplicationProvider.getApplicationContext();
    public final ServiceLocator services = ServiceLocator.from(app);
    /** Alles, was Konten und Schlüssel „verschlüsselt“ ablegen. */
    public final MemoryKeyValueStore secrets = new MemoryKeyValueStore();
    public final AccountRepository accounts;
    public final SshKeyStore sshKeys;

    private final MemoryKeyValueStore state = new MemoryKeyValueStore();
    private final SwitchableCipher cipher = new SwitchableCipher();
    private final AtomicInteger ids = new AtomicInteger();

    /** Spricht mit Test-Servern auf 127.0.0.1; jede andere Adresse bricht ab, damit kein Test ins Netz greift. */
    public SecretsFixture() {
        this(SecretsFixture::localOnly);
    }

    public SecretsFixture(
            final Function<ProviderType, GitProviderClient> clients
    ) {
        this.accounts = new AccountRepository(state, new SecretVault(secrets, cipher), clients,
                () -> "konto-" + ids.incrementAndGet());
        this.sshKeys = new SshKeyStore(new MemoryKeyValueStore(), new SecretVault(secrets, cipher), () -> 1000L,
                () -> "schluessel-" + ids.incrementAndGet());
        services.replaceAccounts(accounts);
        services.replaceSshKeys(sshKeys);
    }

    /** Ab jetzt scheitert jedes Ver- und Entschlüsseln, wie bei einem verlorenen Keystore-Schlüssel. */
    public void breakKeystore() {
        cipher.broken = true;
    }

    /** Der gespeicherte Token eines Kontos; leer, wenn keiner da ist. */
    public String token(
            final String accountId
    ) {
        try {
            return new SecretVault(secrets, cipher).get("token." + accountId).orElse("");
        } catch (final VaultException unreadable) {
            throw new IllegalStateException(unreadable);
        }
    }

    /** Legt ein verknüpftes Konto samt Token an, ohne einen Anbieter zu fragen. */
    public Account add(
            final ProviderType provider,
            final String server,
            final String login,
            final Account.Status status,
            final List<String> scopes
    ) {
        final AccountEndpoint endpoint = AccountEndpoint.fromHostInput(provider, server).orElseThrow();
        final int number = ids.incrementAndGet();
        final Account account = new Account("konto-" + number, endpoint, login, number, "Anzeige " + login,
                new CommitIdentity("Anzeige " + login, login + "@example.org"), scopes, status);
        final List<Account> all = new ArrayList<>(accounts.all());
        all.add(account);
        state.put("accounts.v1", AccountJsonCodec.encode(all));
        try {
            new SecretVault(secrets, cipher).put("token." + account.id(), "alter-token-" + login);
        } catch (final VaultException impossible) {
            throw new IllegalStateException(impossible);
        }
        return account;
    }

    private static GitProviderClient localOnly(
            final ProviderType provider
    ) {
        final GitProviderClient real = ProviderClients.forProvider(provider);
        return new ProfileClient((endpoint, token) -> {
            if (!endpoint.host().startsWith("127.0.0.1")) {
                throw new AssertionError("Ein Test darf nicht ins Netz: " + endpoint.host());
            }
            return real.fetchProfile(endpoint, token);
        });
    }

    /** Die Profilabfrage eines Test-Anbieters. */
    public interface Profiles {

        ProviderProfile fetch(
                AccountEndpoint endpoint,
                String token
        ) throws ProviderException;
    }

    /** Ein Anbieter, der nur das Profil kennt; mehr brauchen Verknüpfen und Erneuern nicht. */
    public static final class ProfileClient implements GitProviderClient {

        private final Profiles profiles;

        public ProfileClient(
                final Profiles profiles
        ) {
            this.profiles = profiles;
        }

        @Override
        public ProviderProfile fetchProfile(
                final AccountEndpoint endpoint,
                final String token
        ) throws ProviderException {
            return profiles.fetch(endpoint, token);
        }

        @Override
        public List<RemoteRepo> listRepositories(
                final String accountId,
                final AccountEndpoint endpoint,
                final String token,
                final ListListener listener
        ) {
            throw new UnsupportedOperationException("not needed");
        }

        @Override
        public RemoteRepo createRepository(
                final String accountId,
                final AccountEndpoint endpoint,
                final String token,
                final NewRepo request
        ) {
            throw new UnsupportedOperationException("not needed");
        }
    }

    /** Speichert unverschlüsselt, solange der „Keystore“ funktioniert. */
    private static final class SwitchableCipher implements SecretCipher {

        private volatile boolean broken;

        @Override
        public byte[] encrypt(
                final byte[] plain,
                final byte[] aad
        ) throws VaultException {
            failIfBroken();
            return plain.clone();
        }

        @Override
        public byte[] decrypt(
                final byte[] sealed,
                final byte[] aad
        ) throws VaultException {
            failIfBroken();
            return sealed.clone();
        }

        private void failIfBroken() throws VaultException {
            if (broken) {
                throw new VaultException(VaultException.Kind.UNAVAILABLE, "Test keystore is gone", null);
            }
        }
    }
}
