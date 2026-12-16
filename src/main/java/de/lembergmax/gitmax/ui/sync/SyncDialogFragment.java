package de.lembergmax.gitmax.ui.sync;

import android.app.Dialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.databinding.DialogSyncBinding;
import de.lembergmax.gitmax.domain.model.CommitIdentity;
import de.lembergmax.gitmax.ui.common.IdentityDialog;
import de.lembergmax.gitmax.ui.common.NotificationGate;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Bestätigt „Synchronisieren“ für ein oder mehrere Repos, eines nach dem anderen: Commit-Nachricht und Identität, wenn es
 * etwas zu committen gibt. Ohne Änderungen startet der Vorgang ohne Rückfrage, außer der Aufrufer verlangt sie (Aufruf von
 * außen, etwa aus dem Widget). Das Ergebnis geht an den Fragment-Manager, in dem der Dialog gezeigt wurde.
 */
public final class SyncDialogFragment extends DialogFragment {

    /** Schlüssel des Fragment-Ergebnisses, wenn der Dialog fertig oder abgebrochen ist. */
    public static final String RESULT_KEY = "sync_dialog_result";

    /** Im Ergebnis: Zahl der eingereihten Vorgänge. */
    public static final String RESULT_STARTED = "started";

    private static final String TAG = "SyncDialog";
    private static final String ARG_REPOS = "repos";
    private static final String ARG_ALWAYS_CONFIRM = "always_confirm";

    private DialogSyncBinding binding;
    private SyncViewModel viewModel;
    private NotificationGate notificationGate;
    private boolean finished;

    /**
     * Zeigt den Dialog; ein schon offener wird ersetzt.
     *
     * @param manager       erhält das Ergebnis unter {@link #RESULT_KEY}
     * @param repos         die Repos in der Reihenfolge, in der sie drankommen
     * @param alwaysConfirm auch ohne Änderungen erst nach Bestätigung starten
     */
    public static void show(
            @NonNull final FragmentManager manager,
            @NonNull final List<File> repos,
            final boolean alwaysConfirm
    ) {
        Objects.requireNonNull(manager, "manager");
        Objects.requireNonNull(repos, "repos");
        final Fragment open = manager.findFragmentByTag(TAG);
        if (open instanceof DialogFragment previous) {
            previous.dismissAllowingStateLoss();
        }
        final ArrayList<String> paths = new ArrayList<>(repos.size());
        for (final File repo : repos) {
            paths.add(repo.getAbsolutePath());
        }
        final Bundle arguments = new Bundle();
        arguments.putStringArrayList(ARG_REPOS, paths);
        arguments.putBoolean(ARG_ALWAYS_CONFIRM, alwaysConfirm);
        final SyncDialogFragment dialog = new SyncDialogFragment();
        dialog.setArguments(arguments);
        dialog.show(manager, TAG);
    }

    @Override
    public void onCreate(
            @Nullable final Bundle savedInstanceState
    ) {
        super.onCreate(savedInstanceState);
        notificationGate = new NotificationGate(this);
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(
            @Nullable final Bundle savedInstanceState
    ) {
        viewModel = new ViewModelProvider(this).get(SyncViewModel.class);
        final List<File> repos = new ArrayList<>();
        final ArrayList<String> paths = requireArguments().getStringArrayList(ARG_REPOS);
        if (paths != null) {
            paths.forEach(path -> repos.add(new File(path)));
        }
        viewModel.init(repos);

        binding = DialogSyncBinding.inflate(getLayoutInflater());
        binding.message.addTextChangedListener(new MessageWatcher());
        binding.identityChange.setOnClickListener(button -> askForIdentity(false));
        final AlertDialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.sync_action)
                .setView(binding.getRoot())
                .setPositiveButton(R.string.sync_action, null)
                .setNegativeButton(R.string.activity_cancel, null)
                .setNeutralButton(R.string.sync_skip, null)
                .create();
        // Die Knöpfe gibt es erst, wenn der Dialog steht; der Zustand kommt frühestens dann an.
        viewModel.state().observe(this, this::render);
        return dialog;
    }

    @Override
    public void onCancel(
            @NonNull final DialogInterface dialog
    ) {
        super.onCancel(dialog);
        report();
    }

    private void render(
            @NonNull final SyncViewModel.State state
    ) {
        final AlertDialog dialog = (AlertDialog) getDialog();
        if (dialog == null) {
            return;
        }
        if (state.phase() == SyncViewModel.Phase.DONE) {
            report();
            dismiss();
            return;
        }
        final boolean alwaysConfirm = requireArguments().getBoolean(ARG_ALWAYS_CONFIRM);
        final boolean ready = state.phase() == SyncViewModel.Phase.READY;
        final boolean confirmable = ready && (state.changes() > 0 || alwaysConfirm);
        final boolean commits = ready && state.changes() > 0;
        final boolean refused = state.phase() == SyncViewModel.Phase.REFUSED;

        final String title = getString(R.string.sync_title, state.repo().getName());
        dialog.setTitle(state.total() > 1 ? title + " · " + (state.index() + 1) + "/" + state.total() : title);
        binding.progress.setVisibility(refused || confirmable ? View.GONE : View.VISIBLE);
        binding.info.setText(infoText(state, confirmable));
        binding.messageLayout.setVisibility(commits ? View.VISIBLE : View.GONE);
        binding.identityRow.setVisibility(commits ? View.VISIBLE : View.GONE);
        if (commits) {
            if (!viewModel.message().contentEquals(String.valueOf(binding.message.getText()))) {
                binding.message.setText(viewModel.message());
            }
            renderIdentity(state.identity());
        }

        final Button confirm = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        confirm.setVisibility(confirmable ? View.VISIBLE : View.GONE);
        confirm.setOnClickListener(button -> confirm());
        final Button cancel = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
        cancel.setText(refused && state.total() == 1 ? R.string.activity_close : R.string.activity_cancel);
        cancel.setOnClickListener(button -> dialog.cancel());
        final Button skip = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
        skip.setVisibility(state.total() > 1 ? View.VISIBLE : View.GONE);
        skip.setOnClickListener(button -> viewModel.skip());

        if (ready && !confirmable) {
            start(state.repo());
        }
    }

    private String infoText(
            final SyncViewModel.State state,
            final boolean confirmable
    ) {
        if (state.phase() == SyncViewModel.Phase.REFUSED) {
            return Objects.requireNonNullElse(state.refusal(), "");
        }
        if (!confirmable) {
            return getString(R.string.sync_checking);
        }
        return state.changes() > 0
                ? getResources().getQuantityString(R.plurals.sync_info_commit, state.changes(), state.changes())
                : getString(R.string.sync_info_clean);
    }

    private void renderIdentity(
            @Nullable final CommitIdentity identity
    ) {
        if (identity == null) {
            binding.identity.setText(R.string.commit_identity_missing);
            binding.identityChange.setText(R.string.commit_identity_set);
        } else {
            binding.identity.setText(getString(R.string.commit_identity, identity.name(), identity.email()));
            binding.identityChange.setText(R.string.commit_identity_change);
        }
    }

    private void confirm() {
        final SyncViewModel.State state = viewModel.state().getValue();
        if (state == null || state.phase() != SyncViewModel.Phase.READY) {
            return;
        }
        if (state.changes() > 0) {
            if (viewModel.message().isBlank()) {
                binding.messageLayout.setError(getString(R.string.commit_message_error));
                return;
            }
            if (state.identity() == null) {
                askForIdentity(true);
                return;
            }
        }
        start(state.repo());
    }

    /** Startet den Sync des Repos; der Ordner stellt sicher, dass eine verspätete Antwort kein anderes Repo startet. */
    private void start(
            @NonNull final File repo
    ) {
        notificationGate.run(() -> viewModel.start(repo));
    }

    private void askForIdentity(
            final boolean thenConfirm
    ) {
        final SyncViewModel.State state = viewModel.state().getValue();
        if (state == null) {
            return;
        }
        IdentityDialog.show(requireContext(), getLayoutInflater(), state.identity(), chosen -> {
            viewModel.chooseIdentity(chosen);
            if (thenConfirm) {
                confirm();
            }
        });
    }

    /** Meldet einmal, wie viele Vorgänge der Dialog eingereiht hat. */
    private void report() {
        if (finished) {
            return;
        }
        finished = true;
        final Bundle result = new Bundle();
        result.putInt(RESULT_STARTED, viewModel.started());
        getParentFragmentManager().setFragmentResult(RESULT_KEY, result);
    }

    /** Hält die getippte Nachricht im ViewModel, damit sie eine Drehung übersteht. */
    private final class MessageWatcher implements TextWatcher {

        @Override
        public void beforeTextChanged(
                final CharSequence text,
                final int start,
                final int count,
                final int after
        ) {
            // Nur der neue Text zählt.
        }

        @Override
        public void onTextChanged(
                final CharSequence text,
                final int start,
                final int before,
                final int count
        ) {
            // Nur der neue Text zählt.
        }

        @Override
        public void afterTextChanged(
                final Editable text
        ) {
            viewModel.setMessage(text.toString());
            binding.messageLayout.setError(null);
        }
    }
}
