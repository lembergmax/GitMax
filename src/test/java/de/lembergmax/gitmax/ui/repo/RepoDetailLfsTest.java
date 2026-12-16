package de.lembergmax.gitmax.ui.repo;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.databinding.FragmentRepoDetailBinding;
import de.lembergmax.gitmax.domain.GitLfs;
import de.lembergmax.gitmax.ops.OperationEntry;
import de.lembergmax.gitmax.ops.OperationKind;
import de.lembergmax.gitmax.ui.AllFilesAccessShadow;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;

import org.eclipse.jgit.api.Git;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

/** Prüft den Hinweis auf nicht geladene LFS-Dateien im Kopf eines Repos. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35, shadows = AllFilesAccessShadow.class)
public final class RepoDetailLfsTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    private final Application app = ApplicationProvider.getApplicationContext();
    private File repo;

    @Before
    public void setUp() throws Exception {
        repo = folder.newFolder("projekt");
        write(".gitattributes", "*.bin filter=lfs diff=lfs merge=lfs -text\n");
        write("eins.bin", new GitLfs.Pointer("1".repeat(64), 3_000_000L).encode());
        write("zwei.bin", new GitLfs.Pointer("2".repeat(64), 2_000_000L).encode());
        try (Git git = Git.init().setInitialBranch("main").setDirectory(repo).call()) {
            git.add().addFilepattern(".").call();
            git.commit().setMessage("Start").setAuthor("T", "t@example.invalid")
                    .setCommitter("T", "t@example.invalid").call();
        }
    }

    @Test
    public void missingFilesAreNamedAndCanBeLoaded() {
        final Bundle arguments = new Bundle();
        arguments.putString("directory", repo.getAbsolutePath());

        Screens.launch(RepoDetailFragment.class, arguments).onFragment(fragment -> {
            final FragmentRepoDetailBinding binding = FragmentRepoDetailBinding.bind(fragment.requireView());
            Screens.await(() -> banner(binding) != null && banner(binding).getVisibility() == View.VISIBLE);
            final TextView note = banner(binding).findViewById(R.id.lfs_note);
            assertTrue(note.getText().toString(), note.getText().toString().startsWith("2 "));

            banner(binding).findViewById(R.id.lfs_download).performClick();

            Screens.await(() -> {
                final List<OperationEntry> entries = ServiceLocator.from(app).operations().entries().getValue();
                return entries != null && entries.stream().anyMatch(entry -> entry.kind() == OperationKind.LFS);
            });
        });
    }

    private static View banner(
            final FragmentRepoDetailBinding binding
    ) {
        ShadowLooper.idleMainLooper();
        final RecyclerView list = binding.list;
        list.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(4000, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, 1080, 4000);
        final RecyclerView.ViewHolder header = list.findViewHolderForAdapterPosition(0);
        return header == null ? null : header.itemView.findViewById(R.id.lfs_banner);
    }

    private void write(
            final String name,
            final String content
    ) throws Exception {
        Files.write(new File(repo, name).toPath(), content.getBytes(StandardCharsets.UTF_8));
    }
}
