package de.lembergmax.gitmax.ui.forge;

import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.android.material.tabs.TabLayout;
import com.google.android.material.transition.MaterialSharedAxis;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.databinding.FragmentForgeListBinding;
import de.lembergmax.gitmax.ui.common.Motion;
import de.lembergmax.gitmax.ui.common.Toolbars;

import java.io.File;

/** Pull-/Merge-Requests und Issues eines Repos, oder ohne Repo die offenen Requests aller Konten. */
public final class ForgeListFragment extends Fragment {

    public static final String ARG_DIRECTORY = "directory";

    /** Ergebnis-Schlüssel: Ein Request wurde angelegt oder gemergt, die Liste ist veraltet. */
    static final String RESULT_CHANGED = "forge_changed";

    private FragmentForgeListBinding binding;
    private ForgeListViewModel viewModel;
    private ForgeAdapter adapter;

    public ForgeListFragment() {
        super(R.layout.fragment_forge_list);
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
        binding = FragmentForgeListBinding.bind(view);
        final String directory = getArguments() == null ? null : getArguments().getString(ARG_DIRECTORY);
        final boolean overview = directory == null;
        viewModel = new ViewModelProvider(this).get(ForgeListViewModel.class);
        viewModel.start(overview ? null : new File(directory));

        Toolbars.setupBack(this, binding.toolbar);
        binding.toolbar.setTitle(overview ? R.string.forge_overview_title : R.string.forge_title_github);
        binding.toolbar.setOnMenuItemClickListener(item -> {
            if (item.getItemId() != R.id.action_new_request) {
                return false;
            }
            final Bundle arguments = new Bundle();
            arguments.putString(ForgeCreateFragment.ARG_DIRECTORY, directory);
            NavHostFragment.findNavController(this).navigate(R.id.forgeCreateFragment, arguments);
            return true;
        });
        getParentFragmentManager().setFragmentResultListener(RESULT_CHANGED, getViewLifecycleOwner(),
                (key, result) -> viewModel.load());
        adapter = new ForgeAdapter(new ForgeAdapter.Listener() {
            @Override
            public void onClick(
                    @NonNull final ForgeListViewModel.Row row
            ) {
                NavHostFragment.findNavController(ForgeListFragment.this).navigate(R.id.forgeDetailFragment,
                        ForgeArguments.of(row.entry()));
            }

            @Override
            public void onShown(
                    @NonNull final ForgeListViewModel.Row row
            ) {
                viewModel.shown(row.entry());
            }
        }, overview);
        binding.list.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.list.setAdapter(adapter);
        binding.list.setItemAnimator(null);
        binding.retry.setOnClickListener(button -> viewModel.load());
        if (!overview) {
            setupTabs();
        }
        viewModel.state().observe(getViewLifecycleOwner(), this::render);
    }

    @Override
    public void onDestroyView() {
        binding = null;
        adapter = null;
        super.onDestroyView();
    }

    private void setupTabs() {
        final TabLayout tabs = binding.tabs;
        tabs.setVisibility(View.VISIBLE);
        final TabLayout.Tab requests = tabs.newTab().setText(R.string.forge_tab_requests_github);
        final TabLayout.Tab issues = tabs.newTab().setText(R.string.forge_tab_issues);
        tabs.addTab(requests, !viewModel.showsIssues());
        tabs.addTab(issues, viewModel.showsIssues());
        tabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(
                    final TabLayout.Tab tab
            ) {
                viewModel.showIssues(tab == issues);
            }

            @Override
            public void onTabUnselected(
                    final TabLayout.Tab tab
            ) {
                // nichts zu tun
            }

            @Override
            public void onTabReselected(
                    final TabLayout.Tab tab
            ) {
                viewModel.load();
            }
        });
    }

    private void render(
            @NonNull final ForgeListViewModel.State state
    ) {
        final boolean overview = binding.tabs.getVisibility() != View.VISIBLE;
        if (!overview) {
            binding.toolbar.setTitle(state.gitlab() ? R.string.forge_title_gitlab : R.string.forge_title_github);
            binding.tabs.getTabAt(0).setText(state.gitlab() ? R.string.forge_tab_requests_gitlab : R.string.forge_tab_requests_github);
        }
        binding.progress.setVisibility(state.loading() ? View.VISIBLE : View.INVISIBLE);
        final MenuItem create = binding.toolbar.getMenu().findItem(R.id.action_new_request);
        create.setVisible(!overview && state.canCreate() && !viewModel.showsIssues());
        create.setTitle(state.gitlab() ? R.string.forge_new_request_gitlab : R.string.forge_new_request_github);
        adapter.submitList(state.rows());
        final boolean empty = !state.loading() && state.rows().isEmpty();
        binding.empty.setVisibility(empty ? View.VISIBLE : View.GONE);
        binding.list.setVisibility(empty ? View.GONE : View.VISIBLE);
        if (empty) {
            final boolean failed = state.error() != null;
            binding.emptyTitle.setText(failed ? R.string.forge_failed_title
                    : viewModel.showsIssues() ? R.string.forge_empty_issues : R.string.forge_empty_requests);
            binding.emptyBody.setText(failed ? state.error() : state.notice() != null ? state.notice() : "");
            binding.retry.setVisibility(failed || state.notice() != null ? View.VISIBLE : View.GONE);
        }
        // Fehlen Konten in einer nicht leeren Übersicht, sagt es der Untertitel.
        binding.toolbar.setSubtitle(overview && !empty ? state.notice() : null);
    }
}
