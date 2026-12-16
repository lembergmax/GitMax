package de.lembergmax.gitmax.git.lfs;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import de.lembergmax.gitmax.domain.GitLfs;
import de.lembergmax.gitmax.git.AppSystemReader;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.util.SystemReader;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Prüft die eigenen LFS-Filter gegen JGit: Zeiger bleiben Zeiger, Inhalte werden zu Zeigern und kommen wieder zurück. */
public final class LfsFiltersTest {

    private static final String POINTER = new GitLfs.Pointer(
            "4d7a214614ab2935c943f9e0ff69d22eadbb8f32b1258daaa5e2ca24d17e2393", 12345L).encode();
    private static final byte[] CONTENT = "großer Inhalt\n".repeat(400).getBytes(StandardCharsets.UTF_8);

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private SystemReader originalReader;
    private File repo;

    @Before
    public void setUp() throws Exception {
        originalReader = SystemReader.getInstance();
        SystemReader.setInstance(new AppSystemReader(originalReader, folder.newFolder("git-home")));
        repo = folder.newFolder("repo");
        try (Git git = Git.init().setInitialBranch("main").setDirectory(repo).call()) {
            write(".gitattributes", "*.bin filter=lfs diff=lfs merge=lfs -text\n".getBytes(StandardCharsets.UTF_8));
            git.add().addFilepattern(".gitattributes").call();
            commit(git, "Attribute");
        }
    }

    @After
    public void tearDown() {
        SystemReader.setInstance(originalReader);
    }

    @Test
    public void aPointerThatIsNotDownloadedStaysTheSamePointer() throws Exception {
        write("video.bin", POINTER.getBytes(StandardCharsets.UTF_8));
        try (Git git = Git.open(repo)) {
            git.add().addFilepattern("video.bin").call();
            commit(git, "Zeiger");
            final ObjectId before = git.getRepository().resolve("HEAD:video.bin");
            // Ein anderer Zeitstempel zwingt JGit, den Inhalt durch den Filter zu schicken.
            assertTrue(new File(repo, "video.bin").setLastModified(System.currentTimeMillis() - 100_000));

            assertTrue(git.status().call().toString(), git.status().call().isClean());
            git.add().addFilepattern("video.bin").call();
            assertEquals(before, git.getRepository().resolve(git.getRepository().readDirCache()
                    .getEntry("video.bin").getObjectId().getName()));
        }
    }

    @Test
    public void contentIsCommittedAsAPointerAndKeptInTheStore() throws Exception {
        write("video.bin", CONTENT);
        try (Git git = Git.open(repo)) {
            git.add().addFilepattern("video.bin").call();
            commit(git, "Video");

            final String stored = blob(git, "video.bin");
            final GitLfs.Pointer pointer = GitLfs.parsePointer(stored).orElseThrow();
            assertEquals(CONTENT.length, pointer.size());
            assertEquals(pointer.encode(), stored);
            assertArrayEquals(CONTENT, Files.readAllBytes(new LfsStore(git.getRepository()).object(pointer.oid()).toPath()));
            assertTrue(git.status().call().isClean());
        }
    }

    @Test
    public void discardingBringsTheContentBackFromTheStore() throws Exception {
        write("video.bin", CONTENT);
        try (Git git = Git.open(repo)) {
            git.add().addFilepattern("video.bin").call();
            commit(git, "Video");
            write("video.bin", "kaputt".getBytes(StandardCharsets.UTF_8));

            git.checkout().addPath("video.bin").call();

            assertArrayEquals(CONTENT, Files.readAllBytes(new File(repo, "video.bin").toPath()));
            assertTrue(git.status().call().isClean());
        }
    }

    @Test
    public void anEmptyFileStaysEmpty() throws Exception {
        write("leer.bin", new byte[0]);
        try (Git git = Git.open(repo)) {
            git.add().addFilepattern("leer.bin").call();
            commit(git, "leer");

            assertEquals("", blob(git, "leer.bin"));
        }
    }

    @Test
    public void aGitLfsCommandInTheRepoConfigIsNotRun() throws Exception {
        try (Git git = Git.open(repo)) {
            git.getRepository().getConfig().setString("filter", "lfs", "clean", "git-lfs clean -- %f");
            git.getRepository().getConfig().setString("filter", "lfs", "smudge", "git-lfs smudge -- %f");
            git.getRepository().getConfig().save();
        }
        write("video.bin", CONTENT);
        try (Git git = Git.open(repo)) {
            git.add().addFilepattern("video.bin").call();
            commit(git, "Video");

            assertTrue(GitLfs.parsePointer(blob(git, "video.bin")).isPresent());
        }
    }

    private void write(
            final String name,
            final byte[] content
    ) throws Exception {
        Files.write(new File(repo, name).toPath(), content);
    }

    private static void commit(
            final Git git,
            final String message
    ) throws Exception {
        git.commit().setMessage(message).setAuthor("T", "t@example.invalid").setCommitter("T", "t@example.invalid").call();
    }

    private static String blob(
            final Git git,
            final String path
    ) throws Exception {
        return new String(git.getRepository().open(git.getRepository().resolve("HEAD:" + path)).getBytes(),
                StandardCharsets.UTF_8);
    }
}
