package de.lembergmax.gitmax.ui.search;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.MenuItem;
import android.view.View;
import android.view.inputmethod.InputMethodManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.android.material.transition.MaterialSharedAxis;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.databinding.FragmentRepoSearchBinding;
import de.lembergmax.gitmax.domain.model.SearchHit;
import de.lembergmax.gitmax.domain.model.SearchResult;
import de.lembergmax.gitmax.ui.common.Motion;
import de.lembergmax.gitmax.ui.common.Toolbars;
import de.lembergmax.gitmax.ui.viewer.FileViewerFragment;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Suche in den Dateien eines Repos: Eingabe, Schalter für die Schreibweise und die Treffer mit Sprung in den Viewer. */
public final class RepoSearchFragment extends Fragment {

    /** Pfad des Repos. */
    public static final String ARG_DIRECTORY = "directory";

    private FragmentRepoSearchBinding binding;
    private RepoSearchViewModel viewModel;
    private SearchHitAdapter adapter;

    public RepoSearchFragment() {
        super(R.layout.fragment_repo_search);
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
        binding = FragmentRepoSearchBinding.bind(view);
        viewModel = new ViewModelProvider(this).get(RepoSearchViewModel.class);
        final String directory = requireArguments().getString(ARG_DIRECTORY);
        if (directory == null) {
            throw new IllegalStateException("No repo path passed");
        }
        viewModel.init(directory);

        Toolbars.setupBack(this, binding.toolbar);
        binding.toolbar.setSubtitle(new File(directory).getName());
        binding.toolbar.setOnMenuItemClickListener(this::onMenuItem);
        setupInput();

        adapter = new SearchHitAdapter(this::open);
        binding.list.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.list.setAdapter(adapter);
        binding.list.setItemAnimator(null);

        viewModel.state().observe(getViewLifecycleOwner(), this::render);
    }

    @Override
    public void onDestroyView() {
        binding = null;
        adapter = null;
        super.onDestroyView();
    }

    /**
     * Eingabe und Schalter zeigen den Stand des ViewModels (im Layout {@code saveEnabled="false"}): Stellte Android sie selbst
     * nacheinander wieder her, begänne die Suche beim Zurückkommen von vorn.
     */
    private void setupInput() {
        binding.searchInput.setText(viewModel.query());
        binding.searchInput.setSelection(binding.searchInput.length());
        binding.matchCase.setChecked(viewModel.caseSensitive());
        binding.searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(
                    final CharSequence text,
                    final int start,
                    final int count,
                    final int after
            ) {
                // nichts vorzubereiten
            }

            @Override
            public void onTextChanged(
                    final CharSequence text,
                    final int start,
                    final int before,
                    final int count
            ) {
                viewModel.setQuery(String.valueOf(text), binding.matchCase.isChecked());
            }

            @Override
            public void afterTextChanged(
                    final Editable editable
            ) {
                // nichts nachzuarbeiten
            }
        });
        binding.searchInput.setOnEditorActionListener((input, actionId, event) -> {
            viewModel.searchNow();
            hideKeyboard();
            return true;
        });
        binding.matchCase.setOnCheckedChangeListener((button, checked) ->
                viewModel.setQuery(String.valueOf(binding.searchInput.getText()), checked));
        if (viewModel.query().isEmpty()) {
            binding.searchInput.requestFocus();
            binding.searchInput.post(this::showKeyboard);
        }
    }

    private boolean onMenuItem(
            @NonNull final MenuItem item
    ) {
        if (item.getItemId() == R.id.action_stop_search) {
            viewModel.stop();
            return true;
        }
        return false;
    }

    private void render(
            @NonNull final RepoSearchViewModel.UiState state
    ) {
        final boolean searching = state.status() == RepoSearchViewModel.Status.SEARCHING;
        binding.progress.setVisibility(searching ? View.VISIBLE : View.INVISIBLE);
        binding.toolbar.getMenu().findItem(R.id.action_stop_search).setVisible(searching);
        final List<SearchHit> hits = state.result().hits();
        adapter.submitList(hits);

        final String status = statusText(state);
        binding.status.setText(status);
        binding.status.setVisibility(status.isEmpty() ? View.GONE : View.VISIBLE);

        final boolean nothingToShow = hits.isEmpty() && !searching;
        binding.empty.setVisibility(nothingToShow ? View.VISIBLE : View.GONE);
        binding.list.setVisibility(nothingToShow ? View.GONE : View.VISIBLE);
        if (nothingToShow) {
            showEmpty(state);
        }
    }

    private void showEmpty(
            @NonNull final RepoSearchViewModel.UiState state
    ) {
        final int title;
        final String body;
        switch (state.status()) {
            case DONE:
                title = R.string.search_files_none_title;
                body = getString(R.string.search_files_none_body);
                break;
            case STOPPED:
                title = R.string.search_files_stopped;
                body = "";
                break;
            case FAILED:
                title = R.string.search_files_failed_title;
                body = state.failure();
                break;
            case IDLE:
            default:
                title = R.string.search_files_idle_title;
                body = getString(R.string.search_files_idle_body);
                break;
        }
        binding.emptyTitle.setText(title);
        binding.emptyBody.setText(body);
        binding.emptyBody.setVisibility(body.isEmpty() ? View.GONE : View.VISIBLE);
    }

    /** Die Zeile über den Treffern: wie viele es sind, ob welche fehlen und was nicht durchsucht wurde. */
    private String statusText(
            @NonNull final RepoSearchViewModel.UiState state
    ) {
        final SearchResult result = state.result();
        final List<String> lines = new ArrayList<>();
        switch (state.status()) {
            case SEARCHING:
                return getString(R.string.search_files_searching);
            case STOPPED:
                lines.add(getString(R.string.search_files_stopped));
                break;
            case DONE:
                break;
            case IDLE:
            case FAILED:
            default:
                return "";
        }
        final int count = result.hits().size();
        if (result.truncated()) {
            lines.add(getString(R.string.search_files_truncated, count));
        } else if (count > 0) {
            lines.add(getResources().getQuantityString(R.plurals.search_files_matches, count, count));
        }
        final List<String> skipped = new ArrayList<>();
        addSkipped(skipped, R.plurals.search_files_skipped_binary, result.skippedBinary());
        addSkipped(skipped, R.plurals.search_files_skipped_large, result.skippedLarge());
        addSkipped(skipped, R.plurals.search_files_skipped_unreadable, result.skippedUnreadable());
        if (!skipped.isEmpty()) {
            lines.add(getString(R.string.search_files_skipped, String.join(", ", skipped)));
        }
        return String.join("\n", lines);
    }

    private void addSkipped(
            @NonNull final List<String> parts,
            final int plural,
            final int count
    ) {
        if (count > 0) {
            parts.add(getResources().getQuantityString(plural, count, count));
        }
    }

    private void open(
            @NonNull final SearchHit hit
    ) {
        hideKeyboard();
        final Bundle arguments = new Bundle();
        arguments.putString(FileViewerFragment.ARG_DIRECTORY, requireArguments().getString(ARG_DIRECTORY));
        arguments.putString(FileViewerFragment.ARG_PATH, hit.path());
        arguments.putInt(FileViewerFragment.ARG_LINE, hit.line());
        NavHostFragment.findNavController(this).navigate(R.id.fileViewerFragment, arguments);
    }

    private void showKeyboard() {
        if (binding != null) {
            requireContext().getSystemService(InputMethodManager.class)
                    .showSoftInput(binding.searchInput, InputMethodManager.SHOW_IMPLICIT);
        }
    }

    private void hideKeyboard() {
        requireContext().getSystemService(InputMethodManager.class)
                .hideSoftInputFromWindow(binding.searchInput.getWindowToken(), 0);
    }
}
