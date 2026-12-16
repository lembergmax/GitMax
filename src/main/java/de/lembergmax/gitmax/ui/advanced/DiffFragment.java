package de.lembergmax.gitmax.ui.advanced;

import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.transition.MaterialSharedAxis;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.databinding.FragmentDiffBinding;
import de.lembergmax.gitmax.domain.model.DiffHunk;
import de.lembergmax.gitmax.domain.model.DiffLine;
import de.lembergmax.gitmax.domain.model.FileDiff;
import de.lembergmax.gitmax.domain.model.LineStaging;
import de.lembergmax.gitmax.domain.model.PatchHunk;
import de.lembergmax.gitmax.ui.common.AdaptiveRow;
import de.lembergmax.gitmax.ui.common.Event;
import de.lembergmax.gitmax.ui.common.InsetsPadding;
import de.lembergmax.gitmax.ui.common.Motion;
import de.lembergmax.gitmax.ui.common.Toolbars;

import java.util.Optional;
import java.util.Set;

/**
 * Der Diff einer Datei, Zeile für Zeile; ab 600 dp Breite auch nebeneinander. Bei Änderungen der Arbeitskopie lassen sich
 * Abschnitte und einzelne Zeilen vormerken bzw. wieder herausnehmen.
 */
public final class DiffFragment extends Fragment {

    /** Pfad des Repos. */
    public static final String ARG_DIRECTORY = "directory";

    /** Woher der Diff kommt, siehe {@link DiffViewModel.Mode}. */
    public static final String ARG_MODE = "mode";

    /** Kennung des Commits bei {@link DiffViewModel.Mode#COMMIT}. */
    public static final String ARG_COMMIT = "commit";

    /** Pfad der Datei im Repo. */
    public static final String ARG_PATH = "path";

    private static final int WIDE_DP = 600;

    private FragmentDiffBinding binding;
    private DiffViewModel viewModel;
    private DiffAdapter adapter;
    private DiffViewModel.Mode mode;
    private boolean sideBySide;

    public DiffFragment() {
        super(R.layout.fragment_diff);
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
        sideBySide = requireContext().getResources().getConfiguration().screenWidthDp >= WIDE_DP;
    }

    @Override
    public void onViewCreated(
            @NonNull final View view,
            @Nullable final Bundle savedInstanceState
    ) {
        super.onViewCreated(view, savedInstanceState);
        binding = FragmentDiffBinding.bind(view);
        viewModel = new ViewModelProvider(this).get(DiffViewModel.class);
        final String directory = requireArguments().getString(ARG_DIRECTORY);
        final String path = requireArguments().getString(ARG_PATH);
        final String modeName = requireArguments().getString(ARG_MODE);
        if (directory == null || path == null || modeName == null) {
            throw new IllegalStateException("No diff specified");
        }
        mode = DiffViewModel.Mode.valueOf(modeName);
        viewModel.init(directory, mode, requireArguments().getString(ARG_COMMIT), path);

        Toolbars.setupBack(this, binding.toolbar);
        binding.toolbar.setTitle(path.substring(path.lastIndexOf('/') + 1));
        binding.toolbar.setSubtitle(path);
        final Menu menu = binding.toolbar.getMenu();
        final boolean wide = requireContext().getResources().getConfiguration().screenWidthDp >= WIDE_DP;
        menu.findItem(R.id.action_side_by_side).setVisible(wide);
        menu.findItem(R.id.action_side_by_side).setChecked(sideBySide);
        // Das ViewModel überlebt die Drehung, das neu aufgebaute Menü nicht: ohne das stünde der Haken falsch.
        menu.findItem(R.id.action_ignore_whitespace).setChecked(viewModel.ignoreWhitespace());
        binding.toolbar.setOnMenuItemClickListener(this::onMenuItem);

        adapter = new DiffAdapter(new DiffAdapter.Listener() {
            @Override
            public void onLineTapped(
                    final int change
            ) {
                viewModel.toggle(change);
            }

            @Override
            public void onHunk(
                    @NonNull final PatchHunk hunk
            ) {
                viewModel.applyHunk(hunk);
            }
        });
        binding.list.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.list.setAdapter(adapter);
        binding.list.setItemAnimator(null);
        InsetsPadding.apply(binding.list, false, true, false);
        InsetsPadding.apply(binding.selectionBar, false, true, false);
        AdaptiveRow.apply(binding.selectionActions);
        binding.selectionClear.setOnClickListener(button -> viewModel.clearSelection());
        binding.selectionApply.setOnClickListener(button -> viewModel.applySelection());
        binding.hintAction.setOnClickListener(button -> viewModel.applyWholeFile());

        viewModel.content().observe(getViewLifecycleOwner(), this::render);
        viewModel.selection().observe(getViewLifecycleOwner(), this::renderSelection);
        viewModel.loading().observe(getViewLifecycleOwner(), loading -> renderLoading(Boolean.TRUE.equals(loading)));
        viewModel.messages().observe(getViewLifecycleOwner(), this::showMessage);
    }

    @Override
    public void onDestroyView() {
        binding = null;
        adapter = null;
        super.onDestroyView();
    }

    private boolean onMenuItem(
            @NonNull final MenuItem item
    ) {
        if (item.getItemId() == R.id.action_ignore_whitespace) {
            item.setChecked(!item.isChecked());
            viewModel.setIgnoreWhitespace(item.isChecked());
            return true;
        }
        if (item.getItemId() == R.id.action_side_by_side) {
            item.setChecked(!item.isChecked());
            sideBySide = item.isChecked();
            final DiffViewModel.Content content = viewModel.content().getValue();
            if (content != null) {
                render(content);
            }
            return true;
        }
        return false;
    }

    private void render(
            @NonNull final DiffViewModel.Content content
    ) {
        final FileDiff diff = content.diff();
        final int hunkAction = !content.selectable() ? 0
                : mode == DiffViewModel.Mode.STAGED ? R.string.diff_unstage_hunk : R.string.diff_stage_hunk;
        adapter.submit(content.hunks(), sideBySide, hunkAction);
        final boolean noLines = diff.hunks().isEmpty();
        binding.empty.setVisibility(noLines ? View.VISIBLE : View.GONE);
        binding.list.setVisibility(noLines ? View.GONE : View.VISIBLE);
        if (diff.binary()) {
            binding.emptyTitle.setText(R.string.diff_binary_title);
            binding.emptyBody.setText(R.string.diff_binary_body);
        } else if (diff.tooLarge()) {
            binding.emptyTitle.setText(R.string.diff_too_large_title);
            binding.emptyBody.setText(R.string.diff_too_large_body);
        } else {
            binding.emptyTitle.setText(R.string.diff_empty_title);
            binding.emptyBody.setText(R.string.diff_empty_body);
        }
        int added = 0;
        int removed = 0;
        for (final DiffHunk hunk : diff.hunks()) {
            for (final DiffLine line : hunk.lines()) {
                added += line.type() == DiffLine.Type.ADDED ? 1 : 0;
                removed += line.type() == DiffLine.Type.REMOVED ? 1 : 0;
            }
        }
        binding.toolbar.setSubtitle(noLines ? diff.path() : "+" + added + " −" + removed + " · " + diff.path());
        renderHint(content);
    }

    /** Sagt, warum sich keine Zeilen wählen lassen, und bietet die ganze Datei an, wo das gefahrlos ist. */
    private void renderHint(
            final DiffViewModel.Content content
    ) {
        final Optional<LineStaging.Reason> reason = content.wholeFileOnly();
        final boolean shown = mode != DiffViewModel.Mode.COMMIT && (content.whitespaceIgnored() || reason.isPresent());
        binding.hint.setVisibility(shown ? View.VISIBLE : View.GONE);
        if (!shown) {
            return;
        }
        binding.hintText.setText(reason.map(DiffFragment::explanation).orElse(R.string.diff_whole_whitespace));
        // Eine Konfliktdatei vorzumerken hieße, sie samt Markierungen als gelöst abzulegen.
        final boolean wholeFile = reason.isPresent() && reason.get() != LineStaging.Reason.CONFLICT;
        binding.hintAction.setVisibility(wholeFile ? View.VISIBLE : View.GONE);
        binding.hintAction.setText(mode == DiffViewModel.Mode.STAGED ? R.string.diff_unstage_file : R.string.diff_stage_file);
    }

    @StringRes
    private static int explanation(
            final LineStaging.Reason reason
    ) {
        switch (reason) {
            case DELETED:
                return R.string.diff_whole_deleted;
            case BINARY:
                return R.string.diff_whole_binary;
            case TOO_LARGE:
                return R.string.diff_whole_too_large;
            case LFS:
                return R.string.diff_whole_lfs;
            case FILTER:
                return R.string.diff_whole_filter;
            case CONFLICT:
                return R.string.diff_whole_conflict;
            case SPECIAL:
                return R.string.diff_whole_special;
            case PATH_CLASH:
                return R.string.diff_whole_path_clash;
            case NO_LINES:
            default:
                return R.string.diff_whole_no_lines;
        }
    }

    private void renderSelection(
            @NonNull final Set<Integer> selected
    ) {
        adapter.setSelected(selected);
        binding.selectionBar.setVisibility(selected.isEmpty() ? View.GONE : View.VISIBLE);
        if (selected.isEmpty()) {
            return;
        }
        binding.selectionCount.setText(getResources().getQuantityString(
                R.plurals.diff_lines_selected, selected.size(), selected.size()));
        binding.selectionApply.setText(mode == DiffViewModel.Mode.STAGED
                ? R.string.diff_unstage_selection : R.string.diff_stage_selection);
    }

    private void renderLoading(
            final boolean loading
    ) {
        binding.progress.setVisibility(loading ? View.VISIBLE : View.INVISIBLE);
        adapter.setEnabled(!loading);
        binding.selectionApply.setEnabled(!loading);
        binding.selectionClear.setEnabled(!loading);
        binding.hintAction.setEnabled(!loading);
    }

    private void showMessage(
            @Nullable final Event<String> event
    ) {
        final String message = event == null ? null : event.consume();
        if (message != null) {
            final Snackbar snackbar = Snackbar.make(binding.getRoot(), message, Snackbar.LENGTH_LONG);
            if (binding.selectionBar.getVisibility() == View.VISIBLE) {
                snackbar.setAnchorView(binding.selectionBar);
            }
            snackbar.show();
        }
    }
}
