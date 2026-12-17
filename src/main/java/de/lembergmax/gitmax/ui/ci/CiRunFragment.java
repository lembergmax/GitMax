package de.lembergmax.gitmax.ui.ci;

import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.transition.MaterialSharedAxis;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.databinding.FragmentCiBinding;
import de.lembergmax.gitmax.domain.model.CiJob;
import de.lembergmax.gitmax.ui.common.Event;
import de.lembergmax.gitmax.ui.common.Motion;
import de.lembergmax.gitmax.ui.common.Toolbars;

import java.util.OptionalLong;

/** Ein CI-Lauf: Ergebnis, Jobs, der Weg zu den Protokollen und das Neustarten. */
public final class CiRunFragment extends Fragment {

    private FragmentCiBinding binding;
    private CiRunViewModel viewModel;

    public CiRunFragment() {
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
        viewModel = new ViewModelProvider(this).get(CiRunViewModel.class);
        viewModel.start(requireArguments());

        Toolbars.setupBack(this, binding.toolbar);
        binding.toolbar.setOnMenuItemClickListener(this::onMenuItem);
        final CiRunAdapter adapter = new CiRunAdapter(new CiRunAdapter.Actions() {
            @Override
            public void onOpenLog(
                    @NonNull final CiJob job
            ) {
                openLog(job);
            }

            @Override
            public void onRestartFailed() {
                confirm(getString(R.string.ci_restart_failed_title), getString(R.string.ci_restart_failed_body),
                        OptionalLong.empty());
            }

            @Override
            public void onRestartJob(
                    @NonNull final CiJob job
            ) {
                confirm(getString(R.string.ci_restart_job_title, job.name()), getString(R.string.ci_restart_job_body),
                        OptionalLong.of(job.id()));
            }
        });
        binding.list.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.list.setAdapter(adapter);
        binding.list.setItemAnimator(null);
        binding.retry.setOnClickListener(button -> viewModel.load());
        viewModel.state().observe(getViewLifecycleOwner(), state -> {
            adapter.show(state);
            render(state);
        });
        viewModel.messages().observe(getViewLifecycleOwner(), this::showMessage);
        viewModel.load();
    }

    @Override
    public void onDestroyView() {
        binding = null;
        super.onDestroyView();
    }

    private void render(
            @NonNull final CiRunViewModel.State state
    ) {
        final CiViewModel.Project project = state.project();
        if (project != null) {
            binding.toolbar.setTitle(project.gitlab() ? R.string.ci_title_gitlab : R.string.ci_title_github);
            binding.toolbar.setSubtitle(project.target().project().path());
        }
        binding.progress.setVisibility(state.loading() || state.restarting() ? View.VISIBLE : View.INVISIBLE);
        binding.toolbar.getMenu().findItem(R.id.action_open_web)
                .setVisible(state.run() != null && CiTexts.isWebAddress(state.run().webUrl()));
        final boolean failed = !state.loading() && state.run() == null;
        binding.empty.setVisibility(failed ? View.VISIBLE : View.GONE);
        binding.list.setVisibility(failed ? View.GONE : View.VISIBLE);
        if (failed) {
            binding.emptyTitle.setText(R.string.forge_failed_title);
            binding.emptyBody.setText(state.error());
            binding.retry.setVisibility(View.VISIBLE);
        }
    }

    private boolean onMenuItem(
            @NonNull final MenuItem item
    ) {
        if (item.getItemId() == R.id.action_reload) {
            viewModel.load();
        } else if (item.getItemId() == R.id.action_open_web) {
            final CiRunViewModel.State state = viewModel.state().getValue();
            if (state.run() != null) {
                CiTexts.openWeb(binding.getRoot(), state.run().webUrl());
            }
        } else {
            return false;
        }
        return true;
    }

    private void openLog(
            @NonNull final CiJob job
    ) {
        final CiViewModel.Project project = viewModel.state().getValue().project();
        if (project != null) {
            NavHostFragment.findNavController(this).navigate(R.id.ciLogFragment, CiArguments.job(project.target(), job));
        }
    }

    private void confirm(
            @NonNull final String title,
            @NonNull final String message,
            @NonNull final OptionalLong job
    ) {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(R.string.ci_restart_confirm, (dialog, which) -> viewModel.restart(job))
                .setNegativeButton(R.string.activity_cancel, null)
                .show();
    }

    private void showMessage(
            @Nullable final Event<String> event
    ) {
        final String message = event == null ? null : event.consume();
        if (message != null) {
            Snackbar.make(binding.getRoot(), message, Snackbar.LENGTH_LONG).show();
        }
    }
}
