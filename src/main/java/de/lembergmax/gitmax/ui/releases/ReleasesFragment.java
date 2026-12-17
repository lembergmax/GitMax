package de.lembergmax.gitmax.ui.releases;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.os.Bundle;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.transition.MaterialSharedAxis;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.databinding.FragmentReleasesBinding;
import de.lembergmax.gitmax.download.ReleaseDownloads;
import de.lembergmax.gitmax.ui.common.Motion;
import de.lembergmax.gitmax.ui.common.NotificationGate;
import de.lembergmax.gitmax.ui.common.Toolbars;

/** Die Releases eines Repos: Beschreibung und Dateien, die nach „Downloads“ geladen werden. Installiert wird nichts. */
public final class ReleasesFragment extends Fragment {

    private FragmentReleasesBinding binding;
    private ReleasesViewModel viewModel;
    private ReleaseAdapter adapter;
    private NotificationGate notifications;

    public ReleasesFragment() {
        super(R.layout.fragment_releases);
    }

    @Override
    public void onCreate(
            @Nullable final Bundle savedInstanceState
    ) {
        super.onCreate(savedInstanceState);
        notifications = new NotificationGate(this);
        setEnterTransition(Motion.sharedAxis(requireContext(), MaterialSharedAxis.X, true));
        setReturnTransition(Motion.sharedAxis(requireContext(), MaterialSharedAxis.X, false));
        setExitTransition(Motion.sharedAxis(requireContext(), MaterialSharedAxis.X, true));
        setReenterTransition(Motion.sharedAxis(requireContext(), MaterialSharedAxis.X, false));
    }

    @Override
    public void onViewCreated(
            @NonNull final View view,
            @Nullable final Bundle savedInstanceState
    ) {
        super.onViewCreated(view, savedInstanceState);
        binding = FragmentReleasesBinding.bind(view);
        viewModel = new ViewModelProvider(this).get(ReleasesViewModel.class);
        viewModel.start(requireArguments());

        Toolbars.setupBack(this, binding.toolbar);
        adapter = new ReleaseAdapter(new ReleaseAdapter.Listener() {
            @Override
            public void onToggleNotes(
                    @NonNull final String id
            ) {
                viewModel.toggleNotes(id);
            }

            @Override
            public void onDownload(
                    @NonNull final ReleaseAdapter.Item.File file,
                    final boolean allowMetered
            ) {
                // Einmalig nach Benachrichtigungen fragen: Sie zeigen den Fortschritt, wenn man die App verlässt.
                notifications.run(() -> viewModel.download(file, allowMetered));
            }

            @Override
            public void onCancel(
                    @NonNull final String key
            ) {
                viewModel.cancel(key);
            }

            @Override
            public void onCopyChecksum(
                    @NonNull final String sha256
            ) {
                copy(sha256);
            }
        });
        binding.list.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.list.setAdapter(adapter);
        binding.list.setItemAnimator(null);
        binding.retry.setOnClickListener(button -> viewModel.load());
        viewModel.state().observe(getViewLifecycleOwner(), this::render);
        viewModel.finished().observe(getViewLifecycleOwner(), event -> {
            final ReleaseDownloads.Status status = event == null ? null : event.consume();
            if (status != null) {
                Snackbar.make(binding.getRoot(), getString(status.phase() == ReleaseDownloads.Phase.DONE
                        ? R.string.release_snack_saved : R.string.release_snack_failed, status.name()),
                        Snackbar.LENGTH_LONG).show();
            }
        });
    }

    @Override
    public void onDestroyView() {
        binding = null;
        adapter = null;
        super.onDestroyView();
    }

    private void render(
            @NonNull final ReleasesViewModel.State state
    ) {
        binding.toolbar.setSubtitle(state.repo().isEmpty() ? null : state.repo());
        binding.progress.setVisibility(state.loading() ? View.VISIBLE : View.INVISIBLE);
        adapter.submitList(state.items());
        final boolean empty = !state.loading() && state.items().isEmpty();
        binding.empty.setVisibility(empty ? View.VISIBLE : View.GONE);
        binding.list.setVisibility(empty ? View.GONE : View.VISIBLE);
        if (empty) {
            final boolean failed = state.error() != null;
            binding.emptyTitle.setText(failed ? R.string.releases_failed_title : R.string.releases_empty_title);
            binding.emptyBody.setText(failed ? state.error() : getString(R.string.releases_empty_body));
            binding.retry.setVisibility(failed ? View.VISIBLE : View.GONE);
        }
    }

    private void copy(
            @NonNull final String sha256
    ) {
        final ClipboardManager clipboard = requireContext().getSystemService(ClipboardManager.class);
        clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.release_checksum_copy), sha256));
        Snackbar.make(binding.getRoot(), R.string.release_checksum_copied, Snackbar.LENGTH_SHORT).show();
    }
}
