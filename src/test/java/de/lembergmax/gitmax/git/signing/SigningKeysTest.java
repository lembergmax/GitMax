package de.lembergmax.gitmax.git.signing;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import de.lembergmax.gitmax.domain.GitFailureException;
import de.lembergmax.gitmax.domain.SigningFailedException;
import de.lembergmax.gitmax.domain.model.GitFailureKind;
import de.lembergmax.gitmax.domain.model.SshKeyInfo;
import de.lembergmax.gitmax.domain.model.SshKeyType;
import de.lembergmax.gitmax.git.ssh.SshKeyStore;
import de.lembergmax.gitmax.storage.AesTestCipher;
import de.lembergmax.gitmax.storage.AppSettings;
import de.lembergmax.gitmax.storage.MemoryKeyValueStore;
import de.lembergmax.gitmax.storage.SecretVault;

import org.apache.sshd.common.config.keys.KeyUtils;
import org.eclipse.jgit.lib.Config;
import org.eclipse.jgit.lib.GpgConfig;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.lib.Signers;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyPair;
import java.util.concurrent.TimeUnit;

/** Woher der Schlüssel kommt, was ohne ihn passiert und was der Signierer für JGit tut. */
public final class SigningKeysTest {

    private static final byte[] PAYLOAD = "tree 4b825dc642cb6eb9a060e54bf8d69288fbee4904\n\nx\n".getBytes(StandardCharsets.UTF_8);

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private final MemoryKeyValueStore vaultStore = new MemoryKeyValueStore();
    private final AesTestCipher cipher = new AesTestCipher();
    private AppSettings settings;
    private SshKeyStore keys;
    private StoredSigningKeys stored;

    @Before
    public void setUp() {
        settings = new AppSettings(new MemoryKeyValueStore());
        keys = new SshKeyStore(new MemoryKeyValueStore(), new SecretVault(vaultStore, cipher), () -> 1L, () -> "key-1");
        stored = new StoredSigningKeys(settings, keys);
    }

    @After
    public void tearDown() {
        CommitSigning.uninstall();
    }

    @Test
    public void withoutAChosenOrExistingKeyNothingIsSigned() throws Exception {
        assertFalse(stored.enabled());
        assertThrows(SigningFailedException.class, stored::load);

        settings.setSigningKeyId("gibt-es-nicht");

        assertThrows(SigningFailedException.class, stored::load);
    }

    @Test
    public void anUnreadableVaultFailsInsteadOfPickingAnotherKey() throws Exception {
        choose(SshKeyType.ED25519);
        cipher.makeUnavailable();

        final SigningFailedException failure = assertThrows(SigningFailedException.class, stored::load);

        assertEquals("The signing key cannot be read", failure.getMessage());
    }

    @Test
    public void aKeyWhosePrivatePartIsGoneFails() throws Exception {
        final SshKeyInfo key = choose(SshKeyType.ED25519);
        new SecretVault(vaultStore, cipher).remove("ssh.key." + key.id());

        assertThrows(SigningFailedException.class, stored::load);
    }

    @Test
    public void theSignatureIsAnSshArmorThatOpenSshAccepts() throws Exception {
        assertOpenSshAccepts(KeyUtils.generateKeyPair("ssh-rsa", 2048));
        assertOpenSshAccepts(KeyUtils.generateKeyPair("ssh-ed25519", 256));
        // Importierte ECDSA-Schlüssel dürfen auch signieren.
        assertOpenSshAccepts(KeyUtils.generateKeyPair("ecdsa-sha2-nistp256", 256));
        assertOpenSshAccepts(KeyUtils.generateKeyPair("ecdsa-sha2-nistp521", 521));
    }

    @Test
    public void jgitFindsTheSignerOfTheAppForEveryFormat() throws Exception {
        CommitSigning.register();

        for (final GpgConfig.GpgFormat format : GpgConfig.GpgFormat.values()) {
            assertTrue(Signers.get(format) instanceof AppCommitSigner);
        }
    }

    @Test
    public void theSignerSignsOnlyWhileSigningIsOn() throws Exception {
        choose(SshKeyType.ED25519);
        CommitSigning.install(stored);
        final GpgConfig config = new GpgConfig(new Config());
        final PersonIdent committer = new PersonIdent("Max", "max@example.invalid");
        final AppCommitSigner signer = new AppCommitSigner();
        try (Repository repository = new FileRepositoryBuilder().setGitDir(folder.newFolder("leer.git")).build()) {
            assertFalse(signer.canLocateSigningKey(repository, config, committer, null, null));
            assertThrows(SigningFailedException.class,
                    () -> signer.sign(repository, config, PAYLOAD, committer, null, null));

            settings.setSignCommits(true);

            assertTrue(signer.canLocateSigningKey(repository, config, committer, "egal", null));
            assertTrue(signer.sign(repository, config, PAYLOAD, committer, "egal", null).toExternalString()
                    .startsWith("-----BEGIN SSH SIGNATURE-----"));
        }
    }

    @Test
    public void theCheckWithoutARepoNamesTheProblem() throws Exception {
        CommitSigning.install(stored);
        CommitSigning.requireUsableKey();

        settings.setSignCommits(true);

        final GitFailureException failure = assertThrows(GitFailureException.class, CommitSigning::requireUsableKey);
        assertEquals(GitFailureKind.SIGNING_FAILED, failure.kind());
    }

    private SshKeyInfo choose(
            final SshKeyType type
    ) throws Exception {
        final SshKeyInfo key = keys.generate("Signieren", type);
        settings.setSigningKeyId(key.id());
        return key;
    }

    /** {@code ssh-keygen -Y check-novalidate} prüft Format und Signatur gegen den im Block genannten Schlüssel. */
    private void assertOpenSshAccepts(
            final KeyPair pair
    ) throws Exception {
        final File signature = folder.newFile();
        final File payload = folder.newFile();
        final File output = folder.newFile();
        Files.write(signature.toPath(), SshSignature.sign(pair, PAYLOAD));
        Files.write(payload.toPath(), PAYLOAD);
        final Process process;
        try {
            process = new ProcessBuilder("ssh-keygen", "-Y", "check-novalidate", "-n", "git", "-s", signature.getAbsolutePath())
                    .redirectInput(payload)
                    .redirectErrorStream(true)
                    .redirectOutput(output)
                    .start();
        } catch (final IOException missing) {
            Assume.assumeNoException("ssh-keygen fehlt", missing);
            return;
        }
        assertTrue(process.waitFor(30, TimeUnit.SECONDS));
        assertEquals(new String(Files.readAllBytes(output.toPath()), StandardCharsets.UTF_8), 0, process.exitValue());
    }
}
