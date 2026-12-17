package de.lembergmax.gitmax.ui.repo;

import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.PopupMenu;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.transition.MaterialSharedAxis;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.databinding.FragmentRepoDetailBinding;
import de.lembergmax.gitmax.domain.IgnoreRules;
import de.lembergmax.gitmax.domain.ReleaseAddress;
import de.lembergmax.gitmax.domain.model.BranchInfo;
import de.lembergmax.gitmax.domain.model.ChangedFile;
import de.lembergmax.gitmax.domain.model.DiscardOutcome;
import de.lembergmax.gitmax.domain.model.GitFailureKind;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.ops.OperationEntry;
import de.lembergmax.gitmax.ops.OperationKind;
import de.lembergmax.gitmax.ui.common.Event;
import de.lembergmax.gitmax.ui.common.HostKeyDialog;
import de.lembergmax.gitmax.ui.common.Motion;
import de.lembergmax.gitmax.ui.common.TypedConfirmDialog;
import de.lembergmax.gitmax.ui.common.Toolbars;
import de.lembergmax.gitmax.ui.advanced.AdvancedFragment;
import de.lembergmax.gitmax.ui.advanced.ConflictsFragment;
import de.lembergmax.gitmax.ui.advanced.DiffFragment;
import de.lembergmax.gitmax.ui.advanced.DiffViewModel;
import de.lembergmax.gitmax.ui.ci.CiAlertToggle;
import de.lembergmax.gitmax.ui.ci.CiArguments;
import de.lembergmax.gitmax.ui.files.FilesFragment;
import de.lembergmax.gitmax.ui.forge.ForgeCreateFragment;
import de.lembergmax.gitmax.ui.forge.ForgeListFragment;
import de.lembergmax.gitmax.ui.sync.SyncDialogFragment;
import de.lembergmax.gitmax.ui.releases.ReleaseArguments;

import java.util.ArrayList;
import java.util.List;

/**
 * Ein Repo im Detail: Zustand, die drei Hauptaktionen (Aktualisieren, Committen, Pushen) und die Liste der
 * Änderungen mit Vormerken und Verwerfen.
 */
public final class RepoDetailFragment extends Fragment {

    /** Pfad des Repos als Argument. */
    public static final String ARG_DIRECTORY = "directory";

    /** Ergebnis-Schlüssel: das Repo wurde vom Gerät gelöscht; „Lokal“ meldet es. */
    public static final String RESULT_DELETED_KEY = "repo_deleted";

    /** Ergebnis-Schlüssel: der Dateieditor bittet darum, den Commit-Dialog zu öffnen. */
    public static final String REQUEST_COMMIT_KEY = "request_commit";

    /** Im Ergebnis von {@link #REQUEST_COMMIT_KEY}: die gerade gespeicherte Datei, die vorgemerkt und committet werden soll. */
    public static final String REQUEST_COMMIT_PATH = "path";

    /** So lange bleibt „Rückgängig“ nach dem Verwerfen in der Snackbar stehen. */
    private static final int UNDO_SNACKBAR_MS = 10_000;

    /** So viele Dateinamen nennt die Rückfrage für Dateien ohne Sicherung. */
    private static final int LISTED_UNSAVED_NAMES = 3;

    private FragmentRepoDetailBinding binding;
    private RepoDetailViewModel viewModel;
    private RepoDetailAdapter adapter;
    private OnBackPressedCallback leaveSelection;
    private CiAlertToggle ciAlert;
    private boolean selecting;

    public RepoDetailFragment() {
        super(R.layout.fragment_repo_detail);
    }

    @Override
    public void onCreate(
            @Nullable final Bundle savedInstanceState
    ) {
        super.onCreate(savedInstanceState);
        ciAlert = new CiAlertToggle(this);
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
        binding = FragmentRepoDetailBinding.bind(view);
        viewModel = new ViewModelProvider(this).get(RepoDetailViewModel.class);
        final String directory = requireArguments().getString(ARG_DIRECTORY);
        if (directory == null) {
            throw new IllegalStateException("No repo path passed");
        }
        viewModel.init(directory);

        Toolbars.setupBack(this, binding.toolbar);
        // Mit aktiver Auswahl hebt der Pfeil links sie auf, sonst führt er zurück.
        binding.toolbar.setNavigationOnClickListener(button -> {
            if (selecting) {
                viewModel.clearSelection();
            } else {
                NavHostFragment.findNavController(this).navigateUp();
            }
        });
        binding.toolbar.setOnMenuItemClickListener(this::onMenuItem);
        leaveSelection = new OnBackPressedCallback(false) {
            @Override
            public void handleOnBackPressed() {
                viewModel.clearSelection();
            }
        };
        requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(), leaveSelection);

        adapter = new RepoDetailAdapter(new Actions());
        binding.list.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.list.setAdapter(adapter);
        binding.list.setItemAnimator(null);

        getChildFragmentManager().setFragmentResultListener(CommitSheetFragment.RESULT_KEY, getViewLifecycleOwner(),
                (key, result) -> Snackbar.make(binding.getRoot(),
                        getString(R.string.commit_done, result.getString(CommitSheetFragment.RESULT_ID, "")),
                        Snackbar.LENGTH_LONG).show());

        getParentFragmentManager().setFragmentResultListener(REQUEST_COMMIT_KEY, getViewLifecycleOwner(),
                (key, result) -> {
                    final String path = result.getString(REQUEST_COMMIT_PATH);
                    if (path == null) {
                        CommitSheetFragment.show(getChildFragmentManager());
                        return;
                    }
                    // Vormerken und Neuladen laufen hier nacheinander; das Sheet committet nur Vorgemerktes, nie „alle“.
                    viewModel.stage(path);
                    CommitSheetFragment.showForStagedOnly(getChildFragmentManager());
                });

        getParentFragmentManager().setFragmentResultListener(ConflictsFragment.RESULT_KEY, getViewLifecycleOwner(),
                (key, result) -> Snackbar.make(binding.getRoot(),
                        result.getString(ConflictsFragment.RESULT_TEXT, ""), Snackbar.LENGTH_LONG).show());

        viewModel.state().observe(getViewLifecycleOwner(), this::render);
        viewModel.messages().observe(getViewLifecycleOwner(), this::showMessage);
        viewModel.discardPrompts().observe(getViewLifecycleOwner(), event -> {
            final RepoDetailViewModel.DiscardPrompt prompt = event == null ? null : event.consume();
            if (prompt != null) {
                showDiscardPrompt(prompt);
            }
        });
        viewModel.discardOutcomes().observe(getViewLifecycleOwner(), this::showDiscardOutcome);
        viewModel.branchChoices().observe(getViewLifecycleOwner(), event -> {
            final List<BranchInfo> branches = event == null ? null : event.consume();
            if (branches != null) {
                showBranchPicker(branches);
            }
        });
        viewModel.deletions().observe(getViewLifecycleOwner(), event -> {
            if (event != null && event.consume() != null) {
                getParentFragmentManager().setFragmentResult(RESULT_DELETED_KEY, new Bundle());
                NavHostFragment.findNavController(this).popBackStack();
            }
        });
    }

    @Override
    public void onResume() {
        super.onResume();
        viewModel.reload();
    }

    @Override
    public void onDestroyView() {
        binding = null;
        adapter = null;
        leaveSelection = null;
        super.onDestroyView();
    }

    private void render(
            @NonNull final RepoDetailViewModel.UiState state
    ) {
        selecting = !state.selection().isEmpty();
        leaveSelection.setEnabled(selecting);
        binding.toolbar.setTitle(selecting ? getString(R.string.repo_selected_count, state.selection().size()) : state.name());
        binding.toolbar.setNavigationIcon(selecting ? R.drawable.ic_close : R.drawable.ic_arrow_back);
        binding.toolbar.setNavigationContentDescription(selecting ? R.string.repo_selection_clear : R.string.navigate_back);
        binding.progress.setVisibility(state.loading() ? View.VISIBLE : View.INVISIBLE);
        binding.unreadable.setVisibility(state.unreadable() ? View.VISIBLE : View.GONE);
        binding.list.setVisibility(state.unreadable() ? View.GONE : View.VISIBLE);
        renderMenu(state);
        if (!state.unreadable()) {
            adapter.submitList(RepoDetailAdapter.itemsFor(state));
        }
    }

    /** Zeigt die Einträge der Kopfleiste: mit Auswahl nur deren Aktionen, sonst die des Repos. */
    private void renderMenu(
            @NonNull final RepoDetailViewModel.UiState state
    ) {
        final Menu menu = binding.toolbar.getMenu();
        final boolean inProgress = state.tree() != null && state.tree().inProgress();
        menu.findItem(R.id.action_stage_selected).setVisible(selecting
                && (RepoDetailAdapter.selectionIncludes(state.selection(), RepoDetailAdapter.Section.UNSTAGED)
                || RepoDetailAdapter.selectionIncludes(state.selection(), RepoDetailAdapter.Section.UNTRACKED)));
        menu.findItem(R.id.action_unstage_selected).setVisible(selecting
                && RepoDetailAdapter.selectionIncludes(state.selection(), RepoDetailAdapter.Section.STAGED));
        menu.findItem(R.id.action_discard_selected).setVisible(selecting);
        menu.findItem(R.id.action_select_all_changes).setVisible(selecting);
        menu.findItem(R.id.action_files).setVisible(!selecting);
        menu.findItem(R.id.action_fetch).setVisible(!selecting);
        menu.findItem(R.id.action_advanced).setVisible(!selecting);
        menu.findItem(R.id.action_copy_path).setVisible(!selecting);
        final MenuItem forge = menu.findItem(R.id.action_forge);
        forge.setVisible(!selecting && state.forge() != null);
        forge.setTitle(state.forge() == ProviderType.GITLAB ? R.string.forge_title_gitlab : R.string.forge_title_github);
        final MenuItem newRequest = menu.findItem(R.id.action_new_request);
        newRequest.setVisible(!selecting && viewModel.offersNewRequest());
        newRequest.setTitle(state.forge() == ProviderType.GITLAB
                ? R.string.repo_menu_new_request_gitlab : R.string.repo_menu_new_request_github);
        final MenuItem ciRuns = menu.findItem(R.id.action_ci);
        ciRuns.setVisible(!selecting && state.forge() != null);
        ciRuns.setTitle(state.forge() == ProviderType.GITLAB ? R.string.ci_title_gitlab : R.string.ci_title_github);
        final MenuItem alert = menu.findItem(R.id.action_ci_alert);
        alert.setVisible(!selecting && state.forge() != null);
        alert.setChecked(ciAlert.isOn(viewModel.directory()));
        // Mit Konto, oder öffentlich auf github.com und gitlab.com.
        menu.findItem(R.id.action_releases).setVisible(!selecting
                && (state.forge() != null || ReleaseAddress.parse(state.webUrl()).isPresent()));
        menu.findItem(R.id.action_open_web).setVisible(!selecting && state.webUrl() != null);
        menu.findItem(R.id.action_copy_link).setVisible(!selecting && state.webUrl() != null);
        menu.findItem(R.id.action_force_push).setVisible(!selecting);
        menu.findItem(R.id.action_delete_repo).setVisible(!selecting);
        menu.findItem(R.id.action_resolve_conflicts).setVisible(!selecting && inProgress);
        menu.findItem(R.id.action_abort_merge).setVisible(!selecting && inProgress);
        menu.findItem(R.id.action_discard_all).setVisible(!selecting && !allChanges(state).isEmpty());
        menu.findItem(R.id.action_undo_discard).setVisible(!selecting && state.canUndoDiscard());
    }

    private boolean onMenuItem(
            @NonNull final MenuItem item
    ) {
        final int id = item.getItemId();
        if (id == R.id.action_files) {
            final Bundle arguments = new Bundle();
            arguments.putString(FilesFragment.ARG_DIRECTORY, viewModel.directory().getAbsolutePath());
            NavHostFragment.findNavController(this).navigate(R.id.filesFragment, arguments);
        } else if (id == R.id.action_forge) {
            final Bundle arguments = new Bundle();
            arguments.putString(ForgeListFragment.ARG_DIRECTORY, viewModel.directory().getAbsolutePath());
            NavHostFragment.findNavController(this).navigate(R.id.forgeListFragment, arguments);
        } else if (id == R.id.action_new_request) {
            final Bundle arguments = new Bundle();
            arguments.putString(ForgeCreateFragment.ARG_DIRECTORY, viewModel.directory().getAbsolutePath());
            NavHostFragment.findNavController(this).navigate(R.id.forgeCreateFragment, arguments);
        } else if (id == R.id.action_ci) {
            NavHostFragment.findNavController(this).navigate(R.id.ciRunsFragment, CiArguments.repo(viewModel.directory()));
        } else if (id == R.id.action_ci_alert) {
            ciAlert.toggle(viewModel.directory(), item, binding.getRoot());
        } else if (id == R.id.action_releases) {
            NavHostFragment.findNavController(this).navigate(R.id.releasesFragment,
                    ReleaseArguments.forDirectory(viewModel.directory()));
        } else if (id == R.id.action_advanced) {
            final Bundle arguments = new Bundle();
            arguments.putString(AdvancedFragment.ARG_DIRECTORY, viewModel.directory().getAbsolutePath());
            NavHostFragment.findNavController(this).navigate(R.id.advancedFragment, arguments);
        } else if (id == R.id.action_fetch) {
            viewModel.fetch();
        } else if (id == R.id.action_resolve_conflicts) {
            openConflicts();
        } else if (id == R.id.action_abort_merge) {
            confirmAbort();
        } else if (id == R.id.action_stage_selected) {
            viewModel.stageSelected();
        } else if (id == R.id.action_unstage_selected) {
            viewModel.unstageSelected();
        } else if (id == R.id.action_discard_selected) {
            viewModel.requestDiscardSelected();
        } else if (id == R.id.action_select_all_changes) {
            viewModel.selectAllChanges();
        } else if (id == R.id.action_discard_all) {
            viewModel.requestDiscard(allChanges(viewModel.state().getValue()));
        } else if (id == R.id.action_undo_discard) {
            viewModel.undoDiscard();
        } else if (id == R.id.action_force_push) {
            confirmForcePush();
        } else if (id == R.id.action_delete_repo) {
            confirmDelete();
        } else if (id == R.id.action_open_web) {
            openWebPage();
        } else if (id == R.id.action_copy_link) {
            copyWebLink();
        } else if (id == R.id.action_copy_path) {
            final ClipboardManager clipboard = requireContext().getSystemService(ClipboardManager.class);
            clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.repo_menu_copy_path),
                    viewModel.directory().getAbsolutePath()));
            Snackbar.make(binding.getRoot(), R.string.repo_path_copied, Snackbar.LENGTH_SHORT).show();
        } else {
            return false;
        }
        return true;
    }

    /** Öffnet die Seite des Repos beim Anbieter im Browser. */
    private void openWebPage() {
        final RepoDetailViewModel.UiState state = viewModel.state().getValue();
        if (state == null || state.webUrl() == null) {
            return;
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(state.webUrl())));
        } catch (final ActivityNotFoundException noBrowser) {
            Snackbar.make(binding.getRoot(), R.string.repo_web_no_browser, Snackbar.LENGTH_LONG).show();
        }
    }

    private void copyWebLink() {
        final RepoDetailViewModel.UiState state = viewModel.state().getValue();
        if (state == null || state.webUrl() == null) {
            return;
        }
        final ClipboardManager clipboard = requireContext().getSystemService(ClipboardManager.class);
        clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.repo_menu_copy_link), state.webUrl()));
        Snackbar.make(binding.getRoot(), R.string.repo_link_copied, Snackbar.LENGTH_SHORT).show();
    }

    private void startSync() {
        SyncDialogFragment.show(getChildFragmentManager(), List.of(viewModel.directory()), false);
    }

    /**
     * Wiederholt einen gescheiterten Vorgang. Einen Sync kennt die Warteschlange nach einem Neustart der App nicht mehr; dann
     * fragt der Dialog neu nach, statt mit einer alten Nachricht zu committen.
     */
    private void retry(
            @NonNull final OperationEntry failure
    ) {
        if (failure.kind() == OperationKind.SYNC && !viewModel.canRetry(failure)) {
            startSync();
        } else {
            viewModel.retry(failure);
        }
    }

    private void openConflicts() {
        final Bundle arguments = new Bundle();
        arguments.putString(ConflictsFragment.ARG_DIRECTORY, viewModel.directory().getAbsolutePath());
        NavHostFragment.findNavController(this).navigate(R.id.conflictsFragment, arguments);
    }

    private void openDiff(
            @NonNull final RepoDetailAdapter.Section section,
            @NonNull final ChangedFile file
    ) {
        final Bundle arguments = new Bundle();
        arguments.putString(DiffFragment.ARG_DIRECTORY, viewModel.directory().getAbsolutePath());
        arguments.putString(DiffFragment.ARG_MODE, (section == RepoDetailAdapter.Section.STAGED
                ? DiffViewModel.Mode.STAGED : DiffViewModel.Mode.WORKTREE).name());
        arguments.putString(DiffFragment.ARG_PATH, file.path());
        NavHostFragment.findNavController(this).navigate(R.id.diffFragment, arguments);
    }

    private void confirmAbort() {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.repo_abort_title)
                .setMessage(R.string.repo_abort_body)
                .setPositiveButton(R.string.repo_abort_confirm, (dialog, which) -> {
                    viewModel.abortMerge();
                    Snackbar.make(binding.getRoot(), R.string.repo_aborted, Snackbar.LENGTH_SHORT).show();
                })
                .setNegativeButton(R.string.repo_abort_keep, null)
                .show();
    }

    private void confirmForcePush() {
        TypedConfirmDialog.show(requireContext(), getLayoutInflater(), R.string.repo_force_push_title,
                getString(R.string.repo_force_push_body), viewModel.directory().getName(), R.string.repo_force_push_confirm, () -> {
                    viewModel.forcePush();
                    Snackbar.make(binding.getRoot(), R.string.repo_force_push_started, Snackbar.LENGTH_SHORT).show();
                });
    }

    private void confirmDelete() {
        final String name = viewModel.directory().getName();
        TypedConfirmDialog.show(requireContext(), getLayoutInflater(), R.string.repo_delete_title,
                getString(R.string.repo_delete_body, name), name, R.string.repo_delete_confirm, viewModel::deleteFromDevice);
    }

    /** Alle Änderungen, die sich verwerfen lassen: vorgemerkt, verändert und neu (Konflikte nicht). */
    private static List<ChangedFile> allChanges(
            @Nullable final RepoDetailViewModel.UiState state
    ) {
        final List<ChangedFile> all = new ArrayList<>();
        if (state != null && state.tree() != null) {
            all.addAll(state.tree().staged());
            all.addAll(state.tree().unstaged());
            all.addAll(state.tree().untracked());
        }
        return all;
    }

    /** Die Auswahl im Kopf: der aktuelle Branch ist markiert, ein Tipp auf einen anderen wechselt sofort. */
    private void showBranchPicker(
            @NonNull final List<BranchInfo> branches
    ) {
        if (branches.isEmpty()) {
            Snackbar.make(binding.getRoot(), R.string.branches_empty_body, Snackbar.LENGTH_LONG).show();
            return;
        }
        final String[] names = branches.stream().map(BranchInfo::name).toArray(String[]::new);
        int current = -1;
        for (int index = 0; index < names.length; index += 1) {
            if (branches.get(index).current()) {
                current = index;
            }
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.repo_switch_title)
                .setSingleChoiceItems(names, current, (dialog, which) -> {
                    dialog.dismiss();
                    viewModel.switchBranch(branches.get(which));
                })
                .setNegativeButton(R.string.activity_cancel, null)
                .show();
    }

    private void showDiscardPrompt(
            @NonNull final RepoDetailViewModel.DiscardPrompt prompt
    ) {
        final int count = prompt.paths().size();
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(getResources().getQuantityString(R.plurals.repo_discard_title_count, count, count))
                .setMessage(discardMessage(prompt))
                .setPositiveButton(R.string.repo_discard_confirm, (dialog, which) -> viewModel.discard(prompt.paths()))
                .setNegativeButton(R.string.activity_cancel, null)
                .show();
    }

    private String discardMessage(
            @NonNull final RepoDetailViewModel.DiscardPrompt prompt
    ) {
        final List<String> lines = new ArrayList<>();
        if (prompt.changed() > 0) {
            lines.add(getResources().getQuantityString(R.plurals.repo_discard_body_changed, prompt.changed(), prompt.changed()));
        }
        if (prompt.created() > 0) {
            lines.add(getResources().getQuantityString(R.plurals.repo_discard_body_created, prompt.created(), prompt.created()));
        }
        if (prompt.unsaved().size() < prompt.paths().size()) {
            lines.add(getString(R.string.repo_discard_body_undo));
        }
        if (!prompt.unsaved().isEmpty()) {
            final List<String> unsaved = prompt.unsaved();
            final String names = String.join(", ", unsaved.subList(0, Math.min(unsaved.size(), LISTED_UNSAVED_NAMES)))
                    + (unsaved.size() > LISTED_UNSAVED_NAMES ? " …" : "");
            lines.add(getResources().getQuantityString(R.plurals.repo_discard_body_unsaved, unsaved.size(), unsaved.size(), names));
        }
        return String.join("\n\n", lines);
    }

    /** Fragt, was ignoriert werden soll: die Datei, ihr Ordner oder alle Dateien mit ihrer Endung. */
    private void chooseIgnore(
            @NonNull final ChangedFile file
    ) {
        final List<IgnoreRules.Choice> choices = IgnoreRules.choices(file.path());
        final String[] labels = new String[choices.size()];
        for (int index = 0; index < labels.length; index += 1) {
            final IgnoreRules.Choice choice = choices.get(index);
            switch (choice.scope()) {
                case FOLDER:
                    labels[index] = getString(R.string.repo_ignore_folder, choice.label());
                    break;
                case EXTENSION:
                    labels[index] = getString(R.string.repo_ignore_extension, choice.label());
                    break;
                case FILE:
                default:
                    labels[index] = getString(R.string.repo_ignore_file, choice.label());
                    break;
            }
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.repo_ignore_title)
                .setItems(labels, (dialog, which) -> viewModel.ignore(choices.get(which).pattern()))
                .setNegativeButton(R.string.activity_cancel, null)
                .show();
    }

    private void showDiscardOutcome(
            @Nullable final Event<DiscardOutcome> event
    ) {
        final DiscardOutcome outcome = event == null ? null : event.consume();
        if (outcome == null) {
            return;
        }
        final Snackbar bar = Snackbar.make(binding.getRoot(),
                getResources().getQuantityString(R.plurals.repo_discarded, outcome.discarded(), outcome.discarded()), UNDO_SNACKBAR_MS);
        if (outcome.saved() > 0) {
            bar.setAction(R.string.repo_discard_undo, view -> viewModel.undoDiscard());
        }
        bar.show();
    }

    private void showMessage(
            @Nullable final Event<String> event
    ) {
        final String message = event == null ? null : event.consume();
        if (message != null) {
            Snackbar.make(binding.getRoot(), message, Snackbar.LENGTH_LONG).show();
        }
    }

    /** Verbindet die Bedienung der Liste mit dem ViewModel. */
    private final class Actions implements RepoDetailAdapter.Listener {

        @Override
        public void onUpdate() {
            viewModel.update(false);
        }

        @Override
        public void onCommit() {
            CommitSheetFragment.show(getChildFragmentManager());
        }

        @Override
        public void onBranchClick() {
            viewModel.requestBranches();
        }

        @Override
        public void onLfsDownload() {
            viewModel.downloadLfs();
        }

        @Override
        public void onPush() {
            if (!viewModel.push()) {
                Snackbar.make(binding.getRoot(), R.string.repo_nothing_to_push, Snackbar.LENGTH_SHORT).show();
            }
        }

        @Override
        public void onFailureAction() {
            final RepoDetailViewModel.UiState state = viewModel.state().getValue();
            final OperationEntry failure = state == null ? null : state.failure();
            if (failure == null || failure.failure() == null) {
                return;
            }
            final GitFailureKind kind = failure.failure().kind();
            if (kind == GitFailureKind.HOST_KEY_UNKNOWN || kind == GitFailureKind.HOST_KEY_CHANGED) {
                final String host = failure.failure().paths().isEmpty() ? "" : failure.failure().paths().get(0);
                HostKeyDialog.show(requireContext(), viewModel.knownHosts(), host, binding.getRoot(), () -> {
                    viewModel.dismissFailure();
                    retry(failure);
                });
                return;
            }
            viewModel.dismissFailure();
            if (kind == GitFailureKind.METERED_NETWORK) {
                retry(failure);
                return;
            }
            if (kind == GitFailureKind.SSH_NO_KEY || kind == GitFailureKind.SSH_REJECTED) {
                NavHostFragment.findNavController(RepoDetailFragment.this).navigate(R.id.sshKeysFragment);
                return;
            }
            if (kind == GitFailureKind.CONFLICT || kind == GitFailureKind.MERGE_IN_PROGRESS) {
                openConflicts();
                return;
            }
            if (kind == GitFailureKind.REMOTE_CHANGED) {
                viewModel.fetch();
                return;
            }
            if (failure.kind() == OperationKind.SYNC) {
                startSync();
                return;
            }
            viewModel.update(failure.failure().kind() == GitFailureKind.DIRTY_TREE);
        }

        @Override
        public void onSync() {
            startSync();
        }

        @Override
        public void onFailureDismiss() {
            viewModel.dismissFailure();
        }

        @Override
        public void onFileClick(
                @NonNull final RepoDetailAdapter.Section section,
                @NonNull final ChangedFile file
        ) {
            if (selecting) {
                viewModel.toggleSelection(RepoDetailAdapter.keyOf(section, file));
            } else {
                viewModel.toggle(file, section == RepoDetailAdapter.Section.STAGED);
            }
        }

        @Override
        public void onToggle(
                @NonNull final RepoDetailAdapter.Section section,
                @NonNull final ChangedFile file
        ) {
            viewModel.toggle(file, section == RepoDetailAdapter.Section.STAGED);
        }

        @Override
        public void onFileMenu(
                @NonNull final View anchor,
                @NonNull final RepoDetailAdapter.Section section,
                @NonNull final ChangedFile file
        ) {
            final PopupMenu menu = new PopupMenu(requireContext(), anchor);
            menu.getMenu().add(0, 1, 0, R.string.repo_file_diff);
            if (section != RepoDetailAdapter.Section.CONFLICTS) {
                menu.getMenu().add(0, 2, 1, R.string.repo_discard);
                menu.getMenu().add(0, 3, 2, R.string.repo_file_select);
            }
            if (section == RepoDetailAdapter.Section.UNTRACKED) {
                menu.getMenu().add(0, 4, 3, R.string.repo_ignore);
            }
            menu.setOnMenuItemClickListener(item -> {
                if (item.getItemId() == 1) {
                    openDiff(section, file);
                } else if (item.getItemId() == 2) {
                    viewModel.requestDiscard(List.of(file));
                } else if (item.getItemId() == 4) {
                    chooseIgnore(file);
                } else {
                    viewModel.toggleSelection(RepoDetailAdapter.keyOf(section, file));
                }
                return true;
            });
            menu.show();
        }

        @Override
        public void onSectionMenu(
                @NonNull final View anchor,
                @NonNull final RepoDetailAdapter.Section section,
                @NonNull final List<ChangedFile> files
        ) {
            final PopupMenu menu = new PopupMenu(requireContext(), anchor);
            menu.getMenu().add(0, 1, 0, R.string.repo_discard_section);
            menu.setOnMenuItemClickListener(item -> {
                viewModel.requestDiscard(files);
                return true;
            });
            menu.show();
        }

        @Override
        public void onSectionAction(
                @NonNull final RepoDetailAdapter.Section section,
                @NonNull final List<ChangedFile> files
        ) {
            if (section == RepoDetailAdapter.Section.CONFLICTS) {
                openConflicts();
            } else if (section == RepoDetailAdapter.Section.STAGED) {
                viewModel.unstageAll(files);
            } else {
                viewModel.stageAll(files);
            }
        }
    }
}
