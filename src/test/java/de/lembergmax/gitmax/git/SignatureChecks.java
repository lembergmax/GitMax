package de.lembergmax.gitmax.git;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import de.lembergmax.gitmax.domain.model.SshKeyInfo;
import de.lembergmax.gitmax.testsupport.GitFixtures;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevWalk;
import org.junit.Assume;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.TimeUnit;

/**
 * Prüft Signaturen unabhängig vom Signierer der App: mit JGits SSH-Prüfer und, wo vorhanden, mit
 * {@code ssh-keygen -Y verify}.
 */
final class SignatureChecks {

    private static final long TIMEOUT_SECONDS = 30L;

    private SignatureChecks() {
    }

    static void assertSigned(
            final File directory,
            final String revision,
            final SshKeyInfo key,
            final String email
    ) throws Exception {
        assertTrue("JGit prüft die Signatur von " + revision,
                GitFixtures.signatureVerifies(directory, revision, key.publicKey(), email));
        verifyWithSshKeygen(directory, revision, key, email);
    }

    static void assertUnsigned(
            final File directory,
            final String revision
    ) throws IOException {
        try (Git git = Git.open(directory); RevWalk walk = new RevWalk(git.getRepository())) {
            assertNull(walk.parseCommit(git.getRepository().resolve(revision)).getRawGpgSignature());
        }
    }

    /** Die zweite Prüfung mit OpenSSH; ohne {@code ssh-keygen} auf dem Rechner gilt der Test als übersprungen. */
    private static void verifyWithSshKeygen(
            final File directory,
            final String revision,
            final SshKeyInfo key,
            final String email
    ) throws Exception {
        final byte[] raw;
        final byte[] armored;
        try (Git git = Git.open(directory); RevWalk walk = new RevWalk(git.getRepository())) {
            final RevCommit commit = walk.parseCommit(git.getRepository().resolve(revision));
            raw = commit.getRawBuffer();
            armored = commit.getRawGpgSignature();
        }
        final File scratch = Files.createTempDirectory("ssh-verify").toFile();
        final File allowed = new File(scratch, "allowed_signers");
        final File signature = new File(scratch, "commit.sig");
        final File payload = new File(scratch, "commit.txt");
        final File output = new File(scratch, "ausgabe.txt");
        try {
            Files.write(allowed.toPath(), (email + " " + key.publicKey() + "\n").getBytes(StandardCharsets.UTF_8));
            Files.write(signature.toPath(), armored);
            Files.write(payload.toPath(), withoutSignatureHeader(raw));
            final Process process;
            try {
                process = new ProcessBuilder("ssh-keygen", "-Y", "verify", "-f", allowed.getAbsolutePath(), "-I", email,
                        "-n", "git", "-s", signature.getAbsolutePath())
                        .redirectInput(payload)
                        .redirectErrorStream(true)
                        .redirectOutput(output)
                        .start();
            } catch (final IOException missing) {
                Assume.assumeNoException("ssh-keygen fehlt", missing);
                return;
            }
            assertTrue(process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            assertEquals(new String(Files.readAllBytes(output.toPath()), StandardCharsets.UTF_8), 0, process.exitValue());
        } finally {
            for (final File file : new File[] {allowed, signature, payload, output, scratch}) {
                Files.deleteIfExists(file.toPath());
            }
        }
    }

    /** Der Commit ohne den Kopf {@code gpgsig} samt Fortsetzungszeilen: genau das wurde signiert. */
    private static byte[] withoutSignatureHeader(
            final byte[] raw
    ) {
        final StringBuilder kept = new StringBuilder();
        boolean inHeader = true;
        boolean skipping = false;
        for (final String line : new String(raw, StandardCharsets.UTF_8).split("(?<=\n)")) {
            inHeader = inHeader && !line.equals("\n");
            skipping = inHeader && (line.startsWith("gpgsig ") || skipping && line.startsWith(" "));
            if (!skipping) {
                kept.append(line);
            }
        }
        return kept.toString().getBytes(StandardCharsets.UTF_8);
    }
}
