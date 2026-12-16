package de.lembergmax.gitmax.git;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import de.lembergmax.gitmax.domain.CloneJournal;
import de.lembergmax.gitmax.domain.GitFailureException;
import de.lembergmax.gitmax.domain.GitLfs;
import de.lembergmax.gitmax.domain.RemoteUrl;
import de.lembergmax.gitmax.domain.model.GitFailureKind;
import de.lembergmax.gitmax.domain.model.LfsMissing;
import de.lembergmax.gitmax.domain.model.PushRequest;
import de.lembergmax.gitmax.domain.model.UpdateRequest;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.attributes.FilterCommandFactory;
import org.eclipse.jgit.attributes.FilterCommandRegistry;
import org.eclipse.jgit.transport.CredentialsProvider;
import org.eclipse.jgit.transport.RefSpec;
import org.eclipse.jgit.transport.URIish;
import org.eclipse.jgit.util.SystemReader;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Prüft Git LFS in der Engine gegen lokale Bare-Repos und einen kleinen LFS-Server. */
public final class JgitLfsTest {

    private static final byte[] VIDEO = "Bild und Ton\n".repeat(20_000).getBytes(StandardCharsets.UTF_8);
    private static final byte[] PHOTO = "Pixel für Pixel\n".repeat(3_000).getBytes(StandardCharsets.UTF_8);

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private SystemReader originalReader;
    private LfsTestServer server;
    private JgitEngine engine;
    private File remote;
    private File seed;
    private File work;
    private String videoOid;

    @Before
    public void setUp() throws Exception {
        originalReader = SystemReader.getInstance();
        SystemReader.setInstance(new AppSystemReader(originalReader, folder.newFolder("git-home")));
        server = new LfsTestServer();
        videoOid = server.put(VIDEO);
        server.put(PHOTO);
        remote = folder.newFolder("remote.git");
        Git.init().setBare(true).setInitialBranch("main").setDirectory(remote).call().close();
        seed = folder.newFolder("seed");
        try (Git git = Git.init().setInitialBranch("main").setDirectory(seed).call()) {
            git.remoteAdd().setName("origin").setUri(new URIish(remote.getAbsolutePath())).call();
            write(seed, ".gitattributes", "*.bin filter=lfs diff=lfs merge=lfs -text\n");
            write(seed, "video.bin", pointer(VIDEO));
            write(seed, "photo.bin", pointer(PHOTO));
            write(seed, "beispiel.txt", pointer(VIDEO));
            commit(git, "Start");
            git.push().setRemote("origin").setRefSpecs(new RefSpec("main:main")).call();
        }
        work = new File(folder.getRoot(), "work");
        try (Git git = Git.cloneRepository().setURI(remote.getAbsolutePath()).setDirectory(work).call()) {
            git.getRepository().getConfig().setString("lfs", null, "url", server.lfsUrl());
            git.getRepository().getConfig().save();
        }
        engine = engine(true);
    }

    @After
    public void tearDown() {
        server.close();
        SystemReader.setInstance(originalReader);
    }

    @Test
    public void onlyTrackedFilesThatAreStillPointersCountAsMissing() throws Exception {
        assertEquals(new LfsMissing(2, VIDEO.length + PHOTO.length), engine.lfsMissing(work));
        assertTrue(server.requests().isEmpty());
    }

    @Test
    public void aRepoWithoutLfsHasNothingMissing() throws Exception {
        final File plain = folder.newFolder("plain");
        try (Git git = Git.init().setInitialBranch("main").setDirectory(plain).call()) {
            write(plain, "beispiel.txt", pointer(VIDEO));
            commit(git, "Start");
        }

        assertEquals(LfsMissing.NONE, engine.lfsMissing(plain));
    }

    @Test
    public void downloadingPutsTheContentsInPlaceAndTheTreeStaysClean() throws Exception {
        engine.downloadLfs(work, GitProgress.NONE);

        assertArrayEquals(VIDEO, read("video.bin"));
        assertArrayEquals(PHOTO, read("photo.bin"));
        assertEquals(pointer(VIDEO), new String(read("beispiel.txt"), StandardCharsets.UTF_8));
        assertEquals(LfsMissing.NONE, engine.lfsMissing(work));
        try (Git git = Git.open(work)) {
            assertEquals(VIDEO.length, git.getRepository().readDirCache().getEntry("video.bin").getLength());
            assertTrue(git.status().call().getModified().toString(), git.status().call().isClean());
            assertFalse(git.getRepository().getConfig().toText().contains(LfsTestServer.TOKEN));
        }

        final int requests = server.requests().size();
        engine.downloadLfs(work, GitProgress.NONE);
        assertEquals(requests, server.requests().size());
    }

    @Test
    public void theAddressComesFromTheRemoteWhenNoneIsConfigured() throws Exception {
        try (Git git = Git.open(work)) {
            git.getRepository().getConfig().unset("lfs", null, "url");
            git.getRepository().getConfig().setString("remote", "origin", "url", server.repoUrl());
            git.getRepository().getConfig().save();
        }

        engine.downloadLfs(work, GitProgress.NONE);

        assertArrayEquals(VIDEO, read("video.bin"));
    }

    @Test
    public void anInterruptedDownloadIsContinued() throws Exception {
        final File partial = new File(work, ".git/lfs/incomplete/" + videoOid + ".part");
        Files.createDirectories(partial.getParentFile().toPath());
        Files.write(partial.toPath(), java.util.Arrays.copyOf(VIDEO, 1000));

        engine.downloadLfs(work, GitProgress.NONE);

        assertArrayEquals(VIDEO, read("video.bin"));
        assertEquals("bytes=1000-", server.requests("GET", videoOid).get(0).header("Range"));
        assertFalse(partial.exists());
    }

    @Test
    public void aServerThatIgnoresTheRangeStartsOver() throws Exception {
        server.honorRange = false;
        final File partial = new File(work, ".git/lfs/incomplete/" + videoOid + ".part");
        Files.createDirectories(partial.getParentFile().toPath());
        Files.write(partial.toPath(), "Unsinn".getBytes(StandardCharsets.UTF_8));

        engine.downloadLfs(work, GitProgress.NONE);

        assertArrayEquals(VIDEO, read("video.bin"));
    }

    @Test
    public void damagedContentIsNotPutInPlace() throws Exception {
        server.corrupt = true;

        assertEquals(GitFailureKind.LFS_MISSING, assertThrows(GitFailureException.class,
                () -> engine.downloadLfs(work, GitProgress.NONE)).kind());

        assertEquals(2, engine.lfsMissing(work).files());
        assertFalse(new File(work, ".git/lfs/incomplete/" + videoOid + ".part").exists());
    }

    @Test
    public void aForeignHostDoesNotGetTheToken() throws Exception {
        server.objectHost = "localhost";

        engine.downloadLfs(work, GitProgress.NONE);

        assertArrayEquals(VIDEO, read("video.bin"));
        assertFalse(server.requests("GET", "/storage/").isEmpty());
        assertTrue(server.requests("GET", "/storage/").stream()
                .allMatch(request -> request.header("Authorization") == null));
    }

    @Test
    public void withoutAnAccountTheServerRefuses() {
        assertEquals(GitFailureKind.AUTH, assertThrows(GitFailureException.class,
                () -> engine(false).downloadLfs(work, GitProgress.NONE)).kind());
    }

    @Test
    public void cancellingKeepsWhatIsThereAndDoesNotBreakTheRepo() throws Exception {
        final GitProgress cancel = new GitProgress() {
            private boolean cancelled;

            @Override
            public void onProgress(
                    final Phase phase,
                    final float fraction
            ) {
                cancelled = fraction > 0;
            }

            @Override
            public boolean isCancelled() {
                return cancelled;
            }
        };

        assertEquals(GitFailureKind.CANCELLED,
                assertThrows(GitFailureException.class, () -> engine.downloadLfs(work, cancel)).kind());

        try (Git git = Git.open(work)) {
            assertTrue(git.status().call().isClean());
        }
    }

    @Test
    public void discardingAChangeBringsTheDownloadedContentBack() throws Exception {
        engine.downloadLfs(work, GitProgress.NONE);
        write(work, "video.bin", "kaputt");
        final int requests = server.requests().size();

        engine.discard(work, java.util.List.of("video.bin"));

        assertArrayEquals(VIDEO, read("video.bin"));
        assertEquals(requests, server.requests().size());
    }

    @Test
    public void afterAnUpdateOnlyTheNewVersionIsMissing() throws Exception {
        engine.downloadLfs(work, GitProgress.NONE);
        final byte[] next = "Fassung zwei\n".repeat(4_000).getBytes(StandardCharsets.UTF_8);
        server.put(next);
        try (Git git = Git.open(seed)) {
            write(seed, "video.bin", pointer(next));
            commit(git, "Neue Fassung");
            git.push().setRemote("origin").setRefSpecs(new RefSpec("main:main")).call();
        }

        engine.update(new UpdateRequest(work, UpdateRequest.Strategy.MERGE, UpdateRequest.ConflictPolicy.LEAVE, false),
                GitProgress.NONE);

        assertEquals(new LfsMissing(1, next.length), engine.lfsMissing(work));
        engine.downloadLfs(work, GitProgress.NONE);
        assertArrayEquals(next, read("video.bin"));
        assertArrayEquals(PHOTO, read("photo.bin"));
    }

    @Test
    public void switchingBranchesBringsDownloadedContentBack() throws Exception {
        engine.downloadLfs(work, GitProgress.NONE);
        final int requests = server.requests().size();

        try (Git git = Git.open(work)) {
            git.checkout().setCreateBranch(true).setName("ohne").call();
            git.rm().addFilepattern("video.bin").call();
            commit(git, "Ohne Video");
            git.checkout().setName("main").call();

            assertTrue(git.status().call().isClean());
        }
        assertArrayEquals(VIDEO, read("video.bin"));
        assertEquals(requests, server.requests().size());
    }

    @Test
    public void afterSwitchingAndDiscardingAStatusReadsNoLfsContent() throws Exception {
        engine.downloadLfs(work, GitProgress.NONE);
        try (Git git = Git.open(work)) {
            git.checkout().setCreateBranch(true).setName("ohne").call();
            git.rm().addFilepattern("video.bin").call();
            commit(git, "Ohne Video");
            git.checkout().setName("main").call();
        }
        assertStatusReadsNothing("switch");

        write(work, "video.bin", "kaputt");
        engine.discard(work, java.util.List.of("video.bin"));
        assertStatusReadsNothing("discard");

        assertTrue(new File(work, "video.bin").setLastModified(System.currentTimeMillis() - 100_000));
        assertStatusReadsNothing("touched");
    }

    @Test
    public void aChangeOfTheSameSizeStaysVisible() throws Exception {
        engine.downloadLfs(work, GitProgress.NONE);
        final byte[] other = VIDEO.clone();
        other[0] ^= 1;
        Files.write(new File(work, "video.bin").toPath(), other);

        assertEquals("video.bin", engine.status(work).unstaged().get(0).path());
        assertEquals("video.bin", engine.status(work).unstaged().get(0).path());
    }

    /** Nach einem Status der Engine liest ein weiterer keine LFS-Datei mehr durch den Filter. */
    private void assertStatusReadsNothing(
            final String after
    ) throws Exception {
        engine.status(work);
        final String command = "jgit://builtin/lfs/clean";
        final java.util.concurrent.atomic.AtomicInteger runs = new java.util.concurrent.atomic.AtomicInteger();
        final FilterCommandFactory[] original = new FilterCommandFactory[1];
        original[0] = FilterCommandRegistry.register(command, (repository, in, out) -> {
            runs.incrementAndGet();
            return original[0].create(repository, in, out);
        });
        try (Git git = Git.open(work)) {
            assertTrue(after, git.status().call().isClean());
            assertEquals(after, 0, runs.get());
        } finally {
            FilterCommandRegistry.register(command, original[0]);
        }
    }

    @Test
    public void pushingSendsTheContentOfNewFiles() throws Exception {
        final byte[] fresh = "ein neuer Film\n".repeat(5_000).getBytes(StandardCharsets.UTF_8);
        commitContent("neu.bin", fresh);

        engine.push(new PushRequest(work, false, false), GitProgress.NONE);

        assertTrue(server.has(LfsTestServer.sha256(fresh)));
        assertEquals(1, server.requests("PUT", "/storage/").size());
        assertEquals(1, server.requests("POST", "/verify").size());
        try (Git git = Git.open(remote)) {
            final String stored = new String(git.getRepository()
                    .open(git.getRepository().resolve("main:neu.bin")).getBytes(), StandardCharsets.UTF_8);
            assertEquals(pointer(fresh), stored);
        }
    }

    @Test
    public void whatTheServerAlreadyHasIsNotSentAgain() throws Exception {
        commitContent("kopie.bin", VIDEO);

        engine.push(new PushRequest(work, false, false), GitProgress.NONE);

        assertTrue(server.requests("PUT", "/storage/").isEmpty());
    }

    @Test
    public void aPointerWithoutContentAnywhereStopsThePush() throws Exception {
        write(work, "fehlt.bin", pointer("nirgends".getBytes(StandardCharsets.UTF_8)));
        try (Git git = Git.open(work)) {
            commit(git, "Zeiger ohne Inhalt");
        }

        assertEquals(GitFailureKind.LFS_MISSING, assertThrows(GitFailureException.class,
                () -> engine.push(new PushRequest(work, false, false), GitProgress.NONE)).kind());

        try (Git git = Git.open(remote)) {
            assertEquals(null, git.getRepository().resolve("main:fehlt.bin"));
        }
    }

    @Test
    public void pushingATagSendsItsContentToo() throws Exception {
        final byte[] fresh = "nur im Tag\n".repeat(500).getBytes(StandardCharsets.UTF_8);
        commitContent("tag.bin", fresh);
        try (Git git = Git.open(work)) {
            git.tag().setName("v1").setAnnotated(true).setMessage("v1").call();
        }

        engine.pushRef(work, "origin", "refs/tags/v1:refs/tags/v1", GitProgress.NONE);

        assertTrue(server.has(LfsTestServer.sha256(fresh)));
    }

    @Test
    public void pushingWithoutLfsFilesAsksTheLfsServerNothing() throws Exception {
        write(work, "notiz.txt", "Hallo");
        try (Git git = Git.open(work)) {
            commit(git, "Notiz");
        }

        engine.push(new PushRequest(work, false, false), GitProgress.NONE);

        assertTrue(server.requests().isEmpty());
    }

    private JgitEngine engine(
            final boolean signedIn
    ) {
        final GitCredentials credentials = new GitCredentials() {
            @Override
            public CredentialsProvider forUrl(
                    final RemoteUrl url
            ) {
                return signedIn
                        ? new HostBoundCredentials("127.0.0.1", LfsTestServer.USER, LfsTestServer.TOKEN, true) : null;
            }
        };
        return new JgitEngine(credentials, file -> false, CloneJournal.NONE, IdentitySource.NONE);
    }

    private void commitContent(
            final String name,
            final byte[] content
    ) throws Exception {
        Files.write(new File(work, name).toPath(), content);
        try (Git git = Git.open(work)) {
            commit(git, name);
        }
    }

    private byte[] read(
            final String name
    ) throws Exception {
        return Files.readAllBytes(new File(work, name).toPath());
    }

    private static String pointer(
            final byte[] content
    ) {
        return new GitLfs.Pointer(LfsTestServer.sha256(content), content.length).encode();
    }

    private static void write(
            final File directory,
            final String name,
            final String content
    ) throws Exception {
        Files.write(new File(directory, name).toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    private static void commit(
            final Git git,
            final String message
    ) throws Exception {
        git.add().addFilepattern(".").call();
        git.commit().setMessage(message).setAuthor("T", "t@example.invalid").setCommitter("T", "t@example.invalid").call();
    }
}
