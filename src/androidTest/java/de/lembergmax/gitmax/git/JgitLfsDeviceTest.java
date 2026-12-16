package de.lembergmax.gitmax.git;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.Environment;
import android.os.ParcelFileDescriptor;

import androidx.test.platform.app.InstrumentationRegistry;

import de.lembergmax.gitmax.domain.CloneJournal;
import de.lembergmax.gitmax.domain.GitLfs;
import de.lembergmax.gitmax.domain.RemoteUrl;
import de.lembergmax.gitmax.domain.model.CloneRequest;
import de.lembergmax.gitmax.domain.model.CommitIdentity;
import de.lembergmax.gitmax.domain.model.CommitRequest;
import de.lembergmax.gitmax.domain.model.LfsMissing;
import de.lembergmax.gitmax.domain.model.PushRequest;
import de.lembergmax.gitmax.testsupport.GitFixtures;

import org.junit.After;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

/** Git LFS auf dem echten Telefonspeicher: laden, einsetzen, verwerfen, committen und hochladen. */
public final class JgitLfsDeviceTest {

    private File base;
    private File scratch;
    private LfsTestServer server;

    @BeforeClass
    public static void grantAllFilesAccess() throws Exception {
        final String packageName = InstrumentationRegistry.getInstrumentation().getTargetContext().getPackageName();
        try (ParcelFileDescriptor output = InstrumentationRegistry.getInstrumentation().getUiAutomation()
                .executeShellCommand("appops set --uid " + packageName + " MANAGE_EXTERNAL_STORAGE allow");
             InputStream stream = new FileInputStream(output.getFileDescriptor())) {
            stream.readAllBytes();
        }
        assertTrue("Zugriff auf alle Dateien nicht erteilt", Environment.isExternalStorageManager());
    }

    @After
    public void tearDown() throws IOException {
        if (server != null) {
            server.close();
        }
        for (final File root : new File[] {base, scratch}) {
            if (root == null || !root.exists()) {
                continue;
            }
            try (Stream<java.nio.file.Path> walk = Files.walk(root.toPath())) {
                walk.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
            }
        }
    }

    @Test
    public void lfsFilesLandOnPhoneStorageAndTravelBack() throws Exception {
        final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        JgitEnvironment.install(context);
        base = new File(Environment.getExternalStorageDirectory(), "GitMaxTest/" + UUID.randomUUID());
        assertTrue("Testordner nicht anlegbar: " + base, base.mkdirs());
        scratch = new File(context.getCacheDir(), "fixture-" + UUID.randomUUID());
        final byte[] video = "Bild und Ton\n".repeat(300_000).getBytes(StandardCharsets.UTF_8);
        server = new LfsTestServer();
        server.put(video);
        final File remote = GitFixtures.createBareRemote(new File(base, "remote.git"));
        final Map<String, String> files = new LinkedHashMap<>();
        files.put(".gitattributes", "*.bin filter=lfs diff=lfs merge=lfs -text\n");
        files.put("video.bin", new GitLfs.Pointer(LfsTestServer.sha256(video), video.length).encode());
        GitFixtures.seedWithFiles(remote, scratch, files);
        final JgitEngine engine = new JgitEngine(
                GitFixtures.credentials(LfsTestServer.USER, LfsTestServer.TOKEN), JgitEngine::isSharedStoragePath,
                CloneJournal.NONE, IdentitySource.NONE, ignored -> remote.getAbsolutePath());
        final File work = new File(base, "alpha");
        engine.cloneRepository(new CloneRequest(
                RemoteUrl.parse("https://example.invalid/max/alpha.git").orElseThrow(), work, null, false, false),
                GitProgress.NONE);
        GitFixtures.configure(work, "lfs", "url", server.lfsUrl());

        assertEquals(new LfsMissing(1, video.length), engine.lfsMissing(work));
        engine.downloadLfs(work, GitProgress.NONE);

        assertArrayEquals(video, Files.readAllBytes(new File(work, "video.bin").toPath()));
        assertEquals(LfsMissing.NONE, engine.lfsMissing(work));
        assertTrue("Nach dem Laden sauber", engine.status(work).isClean());

        Files.write(new File(work, "video.bin").toPath(), "kaputt".getBytes(StandardCharsets.UTF_8));
        engine.discard(work, List.of("video.bin"));
        assertArrayEquals(video, Files.readAllBytes(new File(work, "video.bin").toPath()));
        assertTrue("Nach dem Verwerfen sauber", engine.status(work).isClean());
        // Sonst läse JGit die Datei bei jeder Statusabfrage ganz; hängt daran, dass sich hier Zeitstempel setzen lassen.
        assertEquals(video.length, GitFixtures.indexedLength(work, "video.bin"));
        assertTrue(engine.status(work).isClean());
        assertEquals(video.length, GitFixtures.indexedLength(work, "video.bin"));

        final byte[] fresh = "ein neuer Film\n".repeat(100_000).getBytes(StandardCharsets.UTF_8);
        Files.write(new File(work, "neu.bin").toPath(), fresh);
        engine.stage(work, List.of("neu.bin"));
        engine.commit(new CommitRequest(work, "Neuer Film", new CommitIdentity("Max", "max@example.invalid"), false));
        engine.push(new PushRequest(work, false, false), GitProgress.NONE);

        assertTrue("Inhalt beim Push hochgeladen", server.has(LfsTestServer.sha256(fresh)));
        assertTrue("Nach dem Push sauber", engine.status(work).isClean());
    }
}
