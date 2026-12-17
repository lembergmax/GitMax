package de.lembergmax.gitmax.ui.ci;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.transition.MaterialSharedAxis;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.databinding.FragmentCiBinding;
import de.lembergmax.gitmax.domain.model.CiLog;
import de.lembergmax.gitmax.ui.common.Motion;
import de.lembergmax.gitmax.ui.common.Toolbars;

import java.util.List;

/** Das Protokoll eines Jobs: reiner Text, nur sein Ende, beim Fehlschlag gleich dorthin gesprungen. */
public final class CiLogFragment extends Fragment {

    private FragmentCiBinding binding;
    private CiLogViewModel viewModel;
    private CiLogAdapter adapter;

    public CiLogFragment() {
        super(R.layout.fragment_ci);
    }

    @Override
    public void onCreate(
            @Nullable final Bundle savedInstanceState
    ) {
        super.onCreate(savedInstanceState);
        setEnterTransition(Motion.sharedAxis(requireContext(), MaterialSharedAxis.X, true));
        setReturnTransition(Motion.sharedAxis(requireContext(), MaterialSharedAxis.X, false));
    }

    @Override
    public void onViewCreated(
            @NonNull final View view,
            @Nullable final Bundle savedInstanceState
    ) {
        super.onViewCreated(view, savedInstanceState);
        binding = FragmentCiBinding.bind(view);
        final Bundle arguments = requireArguments();
        viewModel = new ViewModelProvider(this).get(CiLogViewModel.class);
        viewModel.start(arguments);

        Toolbars.setupBack(this, binding.toolbar);
        binding.toolbar.setTitle(CiArguments.jobName(arguments));
        binding.toolbar.setSubtitle(CiTexts.statusLabel(CiArguments.jobStatus(arguments)));
        binding.toolbar.getMenu().findItem(R.id.action_open_web)
                .setVisible(CiTexts.isWebAddress(CiArguments.jobUrl(arguments)));
        binding.toolbar.setOnMenuItemClickListener(this::onMenuItem);
        adapter = new CiLogAdapter();
        binding.list.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.list.setAdapter(adapter);
        binding.list.setItemAnimator(null);
        binding.retry.setOnClickListener(button -> viewModel.load());
        viewModel.state().observe(getViewLifecycleOwner(), this::render);
    }

    @Override
    public void onDestroyView() {
        binding = null;
        adapter = null;
        super.onDestroyView();
    }

    private void render(
            @NonNull final CiLogViewModel.State state
    ) {
        final CiLog log = state.log();
        binding.progress.setVisibility(state.loading() ? View.VISIBLE : View.INVISIBLE);
        binding.toolbar.getMenu().findItem(R.id.action_copy_log).setVisible(log != null);
        binding.notice.setVisibility(log != null && log.truncated() ? View.VISIBLE : View.GONE);
        adapter.show(log == null ? List.of() : log.rows());
        final boolean empty = !state.loading() && log == null;
        binding.empty.setVisibility(empty ? View.VISIBLE : View.GONE);
        binding.list.setVisibility(empty ? View.GONE : View.VISIBLE);
        if (empty) {
            binding.emptyTitle.setText(state.title());
            binding.emptyBody.setText(state.body());
            binding.retry.setVisibility(View.VISIBLE);
        }
        if (viewModel.consumeJumpToEnd()) {
            binding.list.scrollToPosition(adapter.getItemCount() - 1);
        }
    }

    private boolean onMenuItem(
            @NonNull final MenuItem item
    ) {
        if (item.getItemId() == R.id.action_reload) {
            viewModel.load();
        } else if (item.getItemId() == R.id.action_copy_log) {
            copyVisibleLines();
        } else if (item.getItemId() == R.id.action_open_web) {
            CiTexts.openWeb(binding.getRoot(), CiArguments.jobUrl(requireArguments()));
        } else {
            return false;
        }
        return true;
    }

    /**
     * Kopiert, was gerade auf dem Bildschirm steht. Das ganze Protokoll passte nicht sicher in die Zwischenablage: Android
     * begrenzt, was sich auf einmal übergeben lässt.
     */
    private void copyVisibleLines() {
        final CiLog log = viewModel.state().getValue().log();
        final LinearLayoutManager layout = (LinearLayoutManager) binding.list.getLayoutManager();
        final int first = layout.findFirstVisibleItemPosition();
        final int last = layout.findLastVisibleItemPosition();
        if (log == null || first == RecyclerView.NO_POSITION) {
            return;
        }
        final String text = log.text(first, last);
        requireContext().getSystemService(ClipboardManager.class)
                .setPrimaryClip(ClipData.newPlainText(binding.toolbar.getTitle(), text));
        final int lines = (int) text.chars().filter(character -> character == '\n').count() + 1;
        Snackbar.make(binding.getRoot(), getResources().getQuantityString(R.plurals.ci_log_copied, lines, lines),
                Snackbar.LENGTH_SHORT).show();
    }
}
