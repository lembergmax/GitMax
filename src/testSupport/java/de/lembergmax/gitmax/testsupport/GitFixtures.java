package de.lembergmax.gitmax.testsupport;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.git.GitCredentials;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.Config;
import org.eclipse.jgit.lib.GpgConfig;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.lib.SignatureVerifiers;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.signing.ssh.SshSignatureVerifierFactory;
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider;
import org.eclipse.jgit.util.FileUtils;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Map;

/**
 * Bereitet Remotes für Gerätetests vor. Liegt in der App (nur Debug und {@code minified}, nie im
 * Release), damit R8 die JGit-Aufrufe zusammen mit der Engine sieht und die Tests gegen die
 * geschrumpfte App dieselben Wege nehmen wie die Nutzer.
 */
public final class GitFixtures {

    private static final PersonIdent IDENT = new PersonIdent("Fixture", "fixture@example.invalid");

    private GitFixtures() {
    }

    /**
     * Prüft die SSH-Signatur eines Commits mit JGits Prüfer, unabhängig vom Signierer der App.
     *
     * @param publicKey öffentlicher Schlüssel als Zeile im {@code authorized_keys}-Format
     * @param email     Adresse, unter der der Schlüssel zugelassen ist (die des Committers)
     * @return {@code false} auch dann, wenn der Commit gar nicht signiert ist
     */
    public static boolean signatureVerifies(
            @NonNull final File repo,
            @NonNull final String revision,
            @NonNull final String publicKey,
            @NonNull final String email
    ) throws Exception {
        // Ausdrücklich angemeldet: R8 behält den Prüfer so, auch ohne die Suche über Dienstdateien.
        SignatureVerifiers.set(GpgConfig.GpgFormat.SSH, new SshSignatureVerifierFactory().create());
        final File allowedSigners = File.createTempFile("allowed_signers", null);
        try (Git git = Git.open(repo); RevWalk walk = new RevWalk(git.getRepository())) {
            final RevCommit commit = walk.parseCommit(git.getRepository().resolve(revision));
            if (commit.getRawGpgSignature() == null) {
                return false;
            }
            write(allowedSigners, email + " namespaces=\"git\" " + publicKey + "\n");
            final Config config = new Config();
            config.setString("gpg", "ssh", "allowedSignersFile", allowedSigners.getAbsolutePath());
            return SignatureVerifiers.verify(git.getRepository(), new GpgConfig(config), commit).verified();
        } finally {
            Files.delete(allowedSigners.toPath());
        }
    }

    /** Legt ein leeres Bare-Repo mit dem Branch {@code main} an. */
    @NonNull
    public static File createBareRemote(
            @NonNull final File directory
    ) throws Exception {
        Git.init().setBare(true).setInitialBranch("main").setDirectory(directory).call().close();
        return directory;
    }

    /**
     * Füllt das Remote mit einem typischen Projekt: Umlaut, Leerzeichen, ausführbare Datei und ein
     * Symlink. Die Arbeitskopie entsteht in {@code scratch} (App-Speicher, dort sind Symlinks erlaubt)
     * und wird danach gelöscht.
     */
    public static void seedTypicalProject(
            @NonNull final File remote,
            @NonNull final File scratch
    ) throws Exception {
        seed(remote, scratch, work -> {
            write(new File(work, "README.md"), "# Beispiel\n");
            write(new File(work, "dir/file.txt"), "inner\n");
            write(new File(work, "sp ace.txt"), "space\n");
            write(new File(work, "ümläut.txt"), "umlaut\n");
            final File script = new File(work, "run.sh");
            write(script, "#!/bin/sh\n");
            if (!script.setExecutable(true)) {
                throw new IOException("Ausführbares Bit nicht setzbar");
            }
            Files.createSymbolicLink(new File(work, "link").toPath(), new File("README.md").toPath());
        });
    }

    /** Füllt das Remote mit einer einzigen Datei; der Pfad darf auf dem Telefonspeicher verbotene Zeichen haben. */
    public static void seedWithFile(
            @NonNull final File remote,
            @NonNull final File scratch,
            @NonNull final String path,
            @NonNull final String content
    ) throws Exception {
        seed(remote, scratch, work -> write(new File(work, path), content));
    }

    /**
     * Füllt das Remote mit {@code smallCount} kleinen und {@code largeCount} großen Dateien aus Zufallsbytes
     * (nicht komprimierbar) in einem normalen Repo, das direkt als Quelle für einen Klon dient. Dateien über der Stromgrenze von JGit werden beim Auschecken als Datenstrom gelesen.
     */
    public static void seedWithBinaryFiles(
            @NonNull final File repo,
            final int smallCount,
            final int largeCount,
            final int largeBytes
    ) throws Exception {
        try (Git git = Git.init().setInitialBranch("main").setDirectory(repo).call()) {
            final java.util.Random random = new java.util.Random(7);
            for (int i = 0; i < smallCount + largeCount; i++) {
                final byte[] content = new byte[i < largeCount ? largeBytes : 2048];
                random.nextBytes(content);
                Files.write(new File(repo, "datei" + i + ".bin").toPath(), content);
            }
            git.add().addFilepattern(".").call();
            git.commit().setMessage("Ausgangsstand").setAuthor(IDENT).setCommitter(IDENT).call();
            // Als Paket packen: so liefert der Server im Test die Objekte wie ein echter.
            git.gc().call();
        }
    }

    /** Füllt das Remote mit den genannten Dateien (Pfad und Inhalt). */
    public static void seedWithFiles(
            @NonNull final File remote,
            @NonNull final File scratch,
            @NonNull final Map<String, String> files
    ) throws Exception {
        seed(remote, scratch, work -> {
            for (final Map.Entry<String, String> file : files.entrySet()) {
                write(new File(work, file.getKey()), file.getValue());
            }
        });
    }

    /** Setzt einen Wert in der Konfiguration eines Repos. */
    public static void configure(
            @NonNull final File repo,
            @NonNull final String section,
            @NonNull final String name,
            @NonNull final String value
    ) throws Exception {
        try (Git git = Git.open(repo)) {
            git.getRepository().getConfig().setString(section, null, name, value);
            git.getRepository().getConfig().save();
        }
    }

    /** Zugangsdaten, die für jede Adresse gelten; nur für Testserver. */
    @NonNull
    public static GitCredentials credentials(
            @NonNull final String login,
            @NonNull final String token
    ) {
        return url -> new UsernamePasswordCredentialsProvider(login, token);
    }

    /** Die im Index vermerkte Größe einer Datei; {@code 0}, solange Git ihren Stand für unsicher hält. */
    public static long indexedLength(
            @NonNull final File repo,
            @NonNull final String path
    ) throws Exception {
        try (Git git = Git.open(repo)) {
            return git.getRepository().readDirCache().getEntry(path).getLength();
        }
    }

    /** Commit-Kennung des Branches im Bare-Repo. */
    @NonNull
    public static String branchHead(
            @NonNull final File remote,
            @NonNull final String branch
    ) throws Exception {
        try (Git git = Git.open(remote)) {
            return git.getRepository().resolve("refs/heads/" + branch).getName();
        }
    }

    private interface Filler {

        void fill(
                File work
        ) throws Exception;
    }

    private static void seed(
            final File remote,
            final File scratch,
            final Filler filler
    ) throws Exception {
        try (Git git = Git.init().setInitialBranch("main").setDirectory(scratch).call()) {
            filler.fill(scratch);
            git.add().addFilepattern(".").call();
            git.commit().setMessage("Ausgangsstand").setAuthor(IDENT).setCommitter(IDENT).call();
            git.push().setRemote(remote.toURI().toString()).add("main").call();
        } finally {
            FileUtils.delete(scratch, FileUtils.RECURSIVE | FileUtils.SKIP_MISSING | FileUtils.IGNORE_ERRORS);
        }
    }

    private static void write(
            final File file,
            final String content
    ) throws IOException {
        final File parent = file.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("Ordner nicht anlegbar: " + parent);
        }
        Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));
    }
}
