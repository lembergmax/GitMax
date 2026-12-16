package de.lembergmax.gitmax.ui.ci;

import android.os.Bundle;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.android.material.transition.MaterialSharedAxis;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.databinding.FragmentCiBinding;
import de.lembergmax.gitmax.ui.common.Motion;
import de.lembergmax.gitmax.ui.common.Toolbars;

/** Die letzten CI-Läufe eines Repos oder eines Pull-/Merge-Requests. */
public final class CiRunsFragment extends Fragment {

    private FragmentCiBinding binding;
    private CiRunsViewModel viewModel;
    private CiRunsAdapter adapter;

    public CiRunsFragment() {
        super(R.layout.fragment_ci);
    }

    @Override
    public void onCreate(
            @Nullable final Bundle savedInstanceState
    ) {
        super.onCreate(savedInstanceState);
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
        binding = FragmentCiBinding.bind(view);
        viewModel = new ViewModelProvider(this).get(CiRunsViewModel.class);
        viewModel.start(requireArguments());

        Toolbars.setupBack(this, binding.toolbar);
        binding.toolbar.setOnMenuItemClickListener(item -> {
            if (item.getItemId() != R.id.action_reload) {
                return false;
            }
            viewModel.load();
            return true;
        });
        adapter = new CiRunsAdapter(run -> {
            final CiRunsViewModel.State state = viewModel.state().getValue();
            if (state.project() != null) {
                NavHostFragment.findNavController(this).navigate(R.id.ciRunFragment,
                        CiArguments.run(state.project().target(), run.id()));
            }
        });
        binding.list.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.list.setAdapter(adapter);
        binding.list.setItemAnimator(null);
        binding.retry.setOnClickListener(button -> viewModel.load());
        viewModel.state().observe(getViewLifecycleOwner(), this::render);
        // Zustände ändern sich rasch; wer zurückkommt, soll den neuen sehen.
        viewModel.load();
    }

    @Override
    public void onDestroyView() {
        binding = null;
        adapter = null;
        super.onDestroyView();
    }

    private void render(
            @NonNull final CiRunsViewModel.State state
    ) {
        final CiViewModel.Project project = state.project();
        if (project == null) {
            binding.toolbar.setTitle(R.string.ci_request_runs);
            binding.toolbar.setSubtitle(null);
        } else {
            binding.toolbar.setTitle(project.gitlab() ? R.string.ci_title_gitlab : R.string.ci_title_github);
            final String path = project.target().project().path();
            binding.toolbar.setSubtitle(state.request().isEmpty() ? path : path + " " + state.request());
        }
        binding.progress.setVisibility(state.loading() ? View.VISIBLE : View.INVISIBLE);
        adapter.show(state.runs());
        final boolean empty = !state.loading() && state.runs().isEmpty();
        binding.empty.setVisibility(empty ? View.VISIBLE : View.GONE);
        binding.list.setVisibility(empty ? View.GONE : View.VISIBLE);
        if (empty) {
            final boolean failed = state.error() != null;
            binding.emptyTitle.setText(failed ? R.string.forge_failed_title : R.string.ci_empty_title);
            binding.emptyBody.setText(failed ? state.error() : getString(R.string.ci_empty_body));
            binding.retry.setVisibility(failed ? View.VISIBLE : View.GONE);
        }
    }
}
