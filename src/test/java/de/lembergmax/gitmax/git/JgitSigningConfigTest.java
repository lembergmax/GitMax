package de.lembergmax.gitmax.git;

import static de.lembergmax.gitmax.git.SignatureChecks.assertUnsigned;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import de.lembergmax.gitmax.domain.CloneJournal;
import de.lembergmax.gitmax.domain.model.CommitIdentity;
import de.lembergmax.gitmax.domain.model.CommitRequest;
import de.lembergmax.gitmax.domain.model.SshKeyInfo;
import de.lembergmax.gitmax.domain.model.SshKeyType;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.StoredConfig;
import org.eclipse.jgit.util.SystemReader;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Optional;

/**
 * Signier-Einstellungen aus einer Repo-Konfiguration oder der globalen Datei dürfen weder ein fremdes Programm starten noch
 * einen Vorgang unbrauchbar machen, und sie stellen das eingeschaltete Signieren nicht still ab.
 */
public final class JgitSigningConfigTest {

    private static final CommitIdentity MAX = new CommitIdentity("Max", "max@example.invalid");

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private SystemReader originalReader;
    private SigningSetup signing;
    private JgitEngine engine;
    private JgitAdvanced advanced;
    private TestRepo repo;
    private File gitHome;

    @Before
    public void setUp() throws Exception {
        originalReader = SystemReader.getInstance();
        gitHome = folder.newFolder("git-home");
        SystemReader.setInstance(new AppSystemReader(originalReader, gitHome));
        signing = new SigningSetup();
        final IdentitySource identity = directory -> Optional.of(MAX);
        engine = new JgitEngine(GitCredentials.NONE, file -> false, CloneJournal.NONE, identity);
        advanced = new JgitAdvanced(identity);
        repo = TestRepo.init(folder.newFolder("repo"));
        repo.commit("datei.txt", "eins\n", "Erste Datei", TestRepo.ANNA);
        // Die Identität trägt die App selbst in die Repo-Konfiguration ein; steht sie schon da, bleibt die Datei vergleichbar.
        configure("user", null, "name", MAX.name());
        configure("user", null, "email", MAX.email());
    }

    @After
    public void tearDown() {
        signing.close();
        SystemReader.setInstance(originalReader);
    }

    @Test
    public void foreignSigningSettingsStartNoProgramAndUseNoOtherKey() throws Exception {
        final File marker = new File(folder.getRoot(), "gestartet");
        final String command = "touch '" + marker.getAbsolutePath().replace('\\', '/') + "'";
        configure("commit", null, "gpgsign", "true");
        configure("tag", null, "gpgsign", "true");
        configure("tag", null, "forcesignannotated", "true");
        configure("gpg", null, "program", command);
        configure("gpg", "ssh", "program", command);
        configure("gpg", "ssh", "defaultKeyCommand", command);
        for (final String format : List.of("openpgp", "x509", "ssh")) {
            configure("gpg", null, "format", format);
            configure("user", null, "signingkey", format.equals("ssh") ? "" : "ABCDEF0123456789");

            mergeABranch(format);
            assertUnsigned(repo.directory(), "HEAD");
        }
        advanced.createTag(repo.directory(), "v1", null, "Version 1", MAX);
        assertEquals(0, signing.commitSignatures());

        final SshKeyInfo key = signing.turnOn(SshKeyType.ED25519);
        configure("user", null, "signingkey", new File(folder.getRoot(), "fremder-schluessel").getAbsolutePath());
        mergeABranch("signiert");
        advanced.createTag(repo.directory(), "v2", null, "Version 2", MAX);

        SignatureChecks.assertSigned(repo.directory(), "HEAD", key, MAX.email());
        assertFalse("Kein Programm aus der Konfiguration lief", marker.exists());
    }

    @Test
    public void unreadableValuesBreakNothingAndStayInTheFile() throws Exception {
        configure("gpg", null, "format", "raetsel");
        configure("commit", null, "gpgsign", "vielleicht");
        configure("tag", null, "gpgsign", "manchmal");
        configure("tag", null, "forcesignannotated", "selten");
        final String before = configText();

        commitFile("neu.txt", "Neu");
        mergeABranch("feature");
        // Der Merge-Commit selbst lässt sich nicht rückgängig machen, sein erster Elternteil schon.
        advanced.revert(repo.directory(), "HEAD~1");
        advanced.createTag(repo.directory(), "v1", null, "Version 1", MAX);

        assertUnsigned(repo.directory(), "HEAD");
        assertEquals(before, configText());

        final SshKeyInfo key = signing.turnOn(SshKeyType.ED25519);
        mergeABranch("zweiter");
        SignatureChecks.assertSigned(repo.directory(), "HEAD", key, MAX.email());
        assertEquals(before, configText());
    }

    @Test
    public void aRepoCannotSwitchSigningOffSilently() throws Exception {
        configure("commit", null, "gpgsign", "false");
        final String before = configText();
        final SshKeyInfo key = signing.turnOn(SshKeyType.ED25519);

        commitFile("neu.txt", "Neu");
        SignatureChecks.assertSigned(repo.directory(), "HEAD", key, MAX.email());
        mergeABranch("feature");
        SignatureChecks.assertSigned(repo.directory(), "HEAD", key, MAX.email());

        assertEquals(before, configText());
    }

    @Test
    public void theGlobalFileCannotBreakCommitsEither() throws Exception {
        Files.write(new File(gitHome, ".gitconfig").toPath(),
                "[commit]\n\tgpgsign = vielleicht\n[gpg]\n\tformat = raetsel\n\tprogram = nirgends\n[tag]\n\tgpgsign = true\n"
                        .getBytes(StandardCharsets.UTF_8));

        commitFile("neu.txt", "Neu");
        mergeABranch("feature");
        advanced.createTag(repo.directory(), "v1", null, "Version 1", MAX);

        assertUnsigned(repo.directory(), "HEAD");
    }

    /** Legt einen Zweig an und führt ihn zusammen: Den Merge-Commit legt JGit selbst an, nach seiner Konfiguration. */
    private void mergeABranch(
            final String branch
    ) throws Exception {
        repo.createBranch(branch);
        commitFile(branch + ".txt", "Auf " + branch);
        repo.checkout("main");
        commitFile("main-" + branch + ".txt", "Auf main neben " + branch);
        advanced.merge(repo.directory(), branch);
    }

    private void commitFile(
            final String path,
            final String message
    ) throws Exception {
        repo.write(path, message + "\n");
        engine.stage(repo.directory(), List.of(path));
        engine.commit(new CommitRequest(repo.directory(), message, MAX, false));
    }

    private void configure(
            final String section,
            final String subsection,
            final String name,
            final String value
    ) throws IOException {
        try (Git git = repo.open()) {
            final StoredConfig config = git.getRepository().getConfig();
            config.setString(section, subsection, name, value);
            config.save();
        }
    }

    private String configText() throws IOException {
        return new String(Files.readAllBytes(new File(repo.directory(), ".git/config").toPath()), StandardCharsets.UTF_8);
    }
}
