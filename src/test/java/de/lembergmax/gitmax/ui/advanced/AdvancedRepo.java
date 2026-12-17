package de.lembergmax.gitmax.ui.advanced;

import de.lembergmax.gitmax.ui.SyncRepos;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.lib.RepositoryState;
import org.eclipse.jgit.revwalk.RevCommit;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/** Repos für die Tests von „Erweitert“ und das Nachsehen, was danach darin steht. */
final class AdvancedRepo {

    static final String FILE = "datei.txt";

    private AdvancedRepo() {
    }

    /** Ein Repo auf {@code main} mit einem Commit „Erster Stand“, der {@link #FILE} mit „eins“ enthält. */
    static File create(
            final File directory
    ) throws Exception {
        Git.init().setInitialBranch("main").setDirectory(directory).call().close();
        commit(directory, FILE, "eins\n", "Erster Stand");
        return directory;
    }

    static void commit(
            final File repo,
            final String path,
            final String content,
            final String message
    ) throws Exception {
        SyncRepos.write(repo, path, content);
        SyncRepos.commitAll(repo, message);
    }

    /** Legt den Branch vom aktuellen Stand an, committet darauf und kehrt auf den vorigen zurück. */
    static void branch(
            final File repo,
            final String name,
            final String path,
            final String content,
            final String message
    ) throws Exception {
        final String before = currentBranch(repo);
        try (Git git = Git.open(repo)) {
            git.checkout().setCreateBranch(true).setName(name).call();
        }
        commit(repo, path, content, message);
        try (Git git = Git.open(repo)) {
            git.checkout().setName(before).call();
        }
    }

    static void checkout(
            final File repo,
            final String name
    ) throws Exception {
        try (Git git = Git.open(repo)) {
            git.checkout().setName(name).call();
        }
    }

    static String currentBranch(
            final File repo
    ) throws IOException {
        try (Git git = Git.open(repo)) {
            return git.getRepository().getBranch();
        }
    }

    /** Die Kennung der Revision oder {@code null}, wenn es sie nicht gibt. */
    static String id(
            final File repo,
            final String revision
    ) {
        try (Git git = Git.open(repo)) {
            final ObjectId id = git.getRepository().resolve(revision);
            return id == null ? null : id.getName();
        } catch (final IOException unreadable) {
            throw new IllegalStateException(unreadable);
        }
    }

    static boolean exists(
            final File repo,
            final String fullRef
    ) {
        try (Git git = Git.open(repo)) {
            final Ref ref = git.getRepository().exactRef(fullRef);
            return ref != null;
        } catch (final IOException unreadable) {
            throw new IllegalStateException(unreadable);
        }
    }

    static boolean branchExists(
            final File repo,
            final String name
    ) {
        return exists(repo, Constants.R_HEADS + name);
    }

    static RepositoryState state(
            final File repo
    ) {
        try (Git git = Git.open(repo)) {
            final Repository repository = git.getRepository();
            return repository.getRepositoryState();
        } catch (final IOException unreadable) {
            throw new IllegalStateException(unreadable);
        }
    }

    /** Die Betreffzeilen ab {@code HEAD}, neueste zuerst. */
    static List<String> log(
            final File repo
    ) throws Exception {
        try (Git git = Git.open(repo)) {
            final List<String> subjects = new ArrayList<>();
            for (final RevCommit commit : git.log().call()) {
                subjects.add(commit.getShortMessage());
            }
            return subjects;
        }
    }

    /** Leer, solange die Datei nicht lesbar ist: Beim Auschecken im Hintergrund gibt es sie unter Windows kurz nicht. */
    static String read(
            final File repo,
            final String path
    ) {
        try {
            return new String(Files.readAllBytes(new File(repo, path).toPath()), StandardCharsets.UTF_8);
        } catch (final IOException checkingOut) {
            return "";
        }
    }
}
