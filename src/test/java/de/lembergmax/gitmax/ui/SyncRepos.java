package de.lembergmax.gitmax.ui;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.PersonIdent;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Repos für Oberflächen-Tests des Synchronisierens und des Widgets: je ein Bare-Repo als Server und ein Klon davon. */
public final class SyncRepos {

    private static final PersonIdent AUTHOR = new PersonIdent("T", "t@example.invalid");

    private SyncRepos() {
    }

    /** Legt unter {@code parent} den Server {@code name.git} und unter {@code workspace} den Klon {@code name} an. */
    public static File clone(
            final File parent,
            final File workspace,
            final String name
    ) throws Exception {
        final File server = server(parent, name);
        Git.init().setBare(true).setInitialBranch("main").setDirectory(server).call().close();
        final File seed = new File(parent, name + "-seed");
        try (Git git = Git.init().setInitialBranch("main").setDirectory(seed).call()) {
            write(seed, "datei.txt", "x\n");
            commitAll(seed, "Start");
            git.push().setRemote(server.getAbsolutePath()).add("main").call();
        }
        final File work = new File(workspace, name);
        Git.cloneRepository().setURI(server.getAbsolutePath()).setDirectory(work).call().close();
        return work;
    }

    public static File server(
            final File parent,
            final String name
    ) {
        return new File(parent, name + ".git");
    }

    public static void write(
            final File repo,
            final String path,
            final String content
    ) throws Exception {
        Files.write(new File(repo, path).toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    public static void commitAll(
            final File repo,
            final String message
    ) throws Exception {
        try (Git git = Git.open(repo)) {
            git.add().addFilepattern(".").call();
            git.commit().setMessage(message).setAuthor(AUTHOR).setCommitter(AUTHOR).call();
        }
    }

    public static String head(
            final File repo
    ) {
        try (Git git = Git.open(repo)) {
            return git.getRepository().resolve("refs/heads/main").getName();
        } catch (final java.io.IOException unreadable) {
            throw new IllegalStateException(unreadable);
        }
    }

    public static String lastMessage(
            final File repo
    ) throws Exception {
        try (Git git = Git.open(repo)) {
            return git.log().setMaxCount(1).call().iterator().next().getFullMessage();
        }
    }
}
