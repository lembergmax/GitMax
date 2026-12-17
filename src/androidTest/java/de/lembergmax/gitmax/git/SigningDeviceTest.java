package de.lembergmax.gitmax.git;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.platform.app.InstrumentationRegistry;

import de.lembergmax.gitmax.domain.CloneJournal;
import de.lembergmax.gitmax.domain.GitFailureException;
import de.lembergmax.gitmax.domain.model.CommitIdentity;
import de.lembergmax.gitmax.domain.model.CommitRequest;
import de.lembergmax.gitmax.domain.model.GitFailureKind;
import de.lembergmax.gitmax.domain.model.SignatureKind;
import de.lembergmax.gitmax.domain.model.SshKeyInfo;
import de.lembergmax.gitmax.domain.model.SshKeyType;
import de.lembergmax.gitmax.git.signing.CommitSigning;
import de.lembergmax.gitmax.git.signing.StoredSigningKeys;
import de.lembergmax.gitmax.git.ssh.SshKeyStore;
import de.lembergmax.gitmax.storage.AppSettings;
import de.lembergmax.gitmax.storage.KeystoreSecretCipher;
import de.lembergmax.gitmax.storage.SecretVault;
import de.lembergmax.gitmax.storage.SharedPreferencesKeyValueStore;
import de.lembergmax.gitmax.testsupport.GitFixtures;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Prüft das Signieren auf dem Gerät: Schlüssel aus dem Android-Keystore-Tresor, Ed25519 und RSA unter der Android-Laufzeit
 * (und unter R8), Commit, Amend und ein von JGit selbst angelegter Merge-Commit. Nutzt nur öffentliche App-Klassen und
 * {@link GitFixtures}, damit derselbe Test gegen den R8-Build läuft.
 */
public final class SigningDeviceTest {

    private static final CommitIdentity MAX = new CommitIdentity("Max", "max@example.invalid");

    private Context context;
    private SshKeyStore keys;
    private AppSettings settings;
    private JgitEngine engine;
    private JgitAdvanced advanced;
    private File base;
    private File repo;
    private String suffix;

    @Before
    public void setUp() throws Exception {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        JgitEnvironment.install(context);
        suffix = UUID.randomUUID().toString();
        final SharedPreferencesKeyValueStore metadata = new SharedPreferencesKeyValueStore(context, "signing_test_meta_" + suffix);
        keys = new SshKeyStore(metadata,
                new SecretVault(new SharedPreferencesKeyValueStore(context, "signing_test_secrets_" + suffix), new KeystoreSecretCipher()),
                System::currentTimeMillis, () -> UUID.randomUUID().toString());
        settings = new AppSettings(metadata);
        CommitSigning.install(new StoredSigningKeys(settings, keys));
        final IdentitySource identity = directory -> Optional.of(MAX);
        engine = new JgitEngine(GitCredentials.NONE, file -> false, CloneJournal.NONE, identity);
        advanced = new JgitAdvanced(identity);
        base = new File(context.getCacheDir(), "signing-test-" + suffix);
        repo = new File(base, "repo");
        assertTrue(base.mkdirs());
        engine.initRepository(repo, "main", null);
    }

    @After
    public void tearDown() throws IOException {
        CommitSigning.uninstall();
        for (final SshKeyInfo key : keys.list()) {
            keys.remove(key.id());
        }
        if (base.exists()) {
            try (Stream<Path> walk = Files.walk(base.toPath())) {
                walk.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
            }
        }
        // Die Tests laufen im Prozess der App: ihre Preferences-Dateien lägen sonst für immer in deren Daten.
        context.deleteSharedPreferences("signing_test_meta_" + suffix);
        context.deleteSharedPreferences("signing_test_secrets_" + suffix);
    }

    @Test
    public void commitsAndMergesAreSignedWithEd25519() throws Exception {
        signsCommitsAndMerges(SshKeyType.ED25519);
    }

    @Test
    public void commitsAndMergesAreSignedWithRsa() throws Exception {
        signsCommitsAndMerges(SshKeyType.RSA);
    }

    @Test
    public void aDeletedKeyStopsTheCommit() throws Exception {
        commit("erste.txt", "Erste", false);
        final SshKeyInfo key = turnOn(SshKeyType.ED25519);
        keys.remove(key.id());

        final GitFailureException failure = assertThrows(GitFailureException.class, () -> commit("zweite.txt", "Zweite", false));

        assertEquals(failure.getMessage(), GitFailureKind.SIGNING_FAILED, failure.kind());
        assertEquals(SignatureKind.NONE, advanced.commit(repo, "HEAD").signature());
        assertEquals("Erste", advanced.commit(repo, "HEAD").info().message().strip());
    }

    private void signsCommitsAndMerges(
            final SshKeyType type
    ) throws Exception {
        final SshKeyInfo key = turnOn(type);

        commit("erste.txt", "Erste", false);
        assertSigned(key);
        commit("erste.txt", "Erste, geändert", true);
        assertSigned(key);

        advanced.createBranch(repo, "feature", null, true);
        commit("feature.txt", "Feature", false);
        advanced.checkoutBranch(repo, "main");
        commit("main.txt", "Main", false);
        advanced.merge(repo, "feature");

        assertSigned(key);
        assertEquals(2, advanced.commit(repo, "HEAD").info().parents().size());
    }

    private SshKeyInfo turnOn(
            final SshKeyType type
    ) throws Exception {
        final SshKeyInfo key = keys.generate(type.name(), type);
        settings.setSigningKeyId(key.id());
        settings.setSignCommits(true);
        return key;
    }

    private void assertSigned(
            final SshKeyInfo key
    ) throws Exception {
        assertEquals(SignatureKind.SSH, advanced.commit(repo, "HEAD").signature());
        assertTrue(GitFixtures.signatureVerifies(repo, "HEAD", key.publicKey(), MAX.email()));
    }

    private void commit(
            final String path,
            final String message,
            final boolean amend
    ) throws Exception {
        Files.write(new File(repo, path).toPath(), (message + "\n").getBytes(StandardCharsets.UTF_8));
        engine.stage(repo, List.of(path));
        engine.commit(new CommitRequest(repo, message, MAX, amend));
    }
}
