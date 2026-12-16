package de.lembergmax.gitmax.ui.update;

import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.format.Formatter;
import android.view.View;
import android.widget.Button;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentManager;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.databinding.DialogUpdateBinding;
import de.lembergmax.gitmax.update.UpdateException;
import de.lembergmax.gitmax.update.UpdateService;

/** Der Dialog zur Aktualisierung: sagt, was es gibt, lädt es und startet die Installation. */
public final class UpdateDialogFragment extends DialogFragment {

    private static final String TAG = "update";
    private static final String ARG_USE_FOUND = "use_found";

    private DialogUpdateBinding binding;
    private UpdateViewModel viewModel;

    /**
     * Zeigt den Dialog, wenn er nicht schon offen ist.
     *
     * @param useFound eine beim Start gefundene Version anbieten; {@code false} sucht neu
     */
    public static void show(
            @NonNull final FragmentManager manager,
            final boolean useFound
    ) {
        if (manager.findFragmentByTag(TAG) != null || manager.isStateSaved()) {
            return;
        }
        final Bundle arguments = new Bundle();
        arguments.putBoolean(ARG_USE_FOUND, useFound);
        final UpdateDialogFragment dialog = new UpdateDialogFragment();
        dialog.setArguments(arguments);
        dialog.show(manager, TAG);
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(
            @Nullable final Bundle savedInstanceState
    ) {
        binding = DialogUpdateBinding.inflate(requireActivity().getLayoutInflater());
        viewModel = new ViewModelProvider(this).get(UpdateViewModel.class);
        // Die Knöpfe werden je Zustand gesetzt; ohne eigenen Zuhörer schlösse jeder Tipp den Dialog.
        return new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.update_title)
                .setView(binding.getRoot())
                .setPositiveButton(R.string.activity_close, null)
                .setNegativeButton(R.string.activity_cancel, null)
                .create();
    }

    @Override
    public void onStart() {
        super.onStart();
        viewModel.state().observe(this, this::render);
        viewModel.start(requireArguments().getBoolean(ARG_USE_FOUND));
    }

    @Override
    public void onStop() {
        viewModel.state().removeObservers(this);
        super.onStop();
    }

    @Override
    public void onResume() {
        super.onResume();
        // Nach der Freigabe „Apps installieren“ soll der Dialog den Knopf zum Installieren zeigen.
        final UpdateViewModel.State state = viewModel.state().getValue();
        if (state != null) {
            render(state);
        }
    }

    private void render(
            @NonNull final UpdateViewModel.State state
    ) {
        final Context context = requireContext();
        binding.progress.setVisibility(state.phase() == UpdateViewModel.Phase.CHECKING
                || state.phase() == UpdateViewModel.Phase.DOWNLOADING ? View.VISIBLE : View.GONE);
        binding.progress.setIndeterminate(state.phase() == UpdateViewModel.Phase.CHECKING);
        switch (state.phase()) {
            case CHECKING:
                binding.message.setText(R.string.update_checking);
                button(AlertDialog.BUTTON_POSITIVE, 0, null);
                button(AlertDialog.BUTTON_NEGATIVE, R.string.activity_cancel, this::abort);
                break;
            case UP_TO_DATE:
                binding.message.setText(getString(R.string.update_up_to_date, viewModel.currentVersion()));
                button(AlertDialog.BUTTON_POSITIVE, R.string.activity_close, this::dismiss);
                button(AlertDialog.BUTTON_NEGATIVE, 0, null);
                break;
            case UNSUPPORTED:
                binding.message.setText(R.string.update_unsupported);
                button(AlertDialog.BUTTON_POSITIVE, R.string.update_action_github, this::openReleasesPage);
                button(AlertDialog.BUTTON_NEGATIVE, R.string.activity_close, this::dismiss);
                break;
            case AVAILABLE:
                binding.message.setText(getString(R.string.update_available, state.release().version().toString(),
                        Formatter.formatShortFileSize(context, state.release().sizeBytes()), viewModel.currentVersion()));
                button(AlertDialog.BUTTON_POSITIVE, R.string.update_action_update, viewModel::download);
                button(AlertDialog.BUTTON_NEGATIVE, R.string.update_action_later, this::dismiss);
                break;
            case DOWNLOADING:
                binding.message.setText(getString(R.string.update_downloading, state.percent()));
                binding.progress.setProgressCompat(state.percent(), false);
                button(AlertDialog.BUTTON_POSITIVE, 0, null);
                button(AlertDialog.BUTTON_NEGATIVE, R.string.activity_cancel, this::abort);
                break;
            case READY:
                renderReady(state);
                break;
            case FAILED:
            default:
                binding.message.setText(failureText(state.failure()));
                button(AlertDialog.BUTTON_POSITIVE, R.string.update_action_retry,
                        state.release() == null ? viewModel::search : viewModel::download);
                button(AlertDialog.BUTTON_NEGATIVE, R.string.activity_close, this::dismiss);
                break;
        }
    }

    private void renderReady(
            final UpdateViewModel.State state
    ) {
        final boolean allowed = ApkInstaller.allowed(requireContext());
        binding.message.setText(allowed ? getString(R.string.update_ready, state.release().version().toString())
                : getString(R.string.update_permission));
        if (allowed) {
            button(AlertDialog.BUTTON_POSITIVE, R.string.update_action_install, () -> install(state));
            if (viewModel.offerInstall()) {
                install(state);
            }
        } else {
            button(AlertDialog.BUTTON_POSITIVE, R.string.update_action_allow,
                    () -> ApkInstaller.openPermissionSettings(requireContext()));
        }
        button(AlertDialog.BUTTON_NEGATIVE, R.string.update_action_later, this::dismiss);
    }

    private void install(
            final UpdateViewModel.State state
    ) {
        if (!ApkInstaller.install(requireContext(), state.apk())) {
            binding.message.setText(R.string.update_no_installer);
        }
    }

    /** Text und Wirkung eines Knopfs; ohne Text ist er ausgeblendet. */
    private void button(
            final int which,
            @StringRes final int label,
            @Nullable final Runnable action
    ) {
        final Button button = ((AlertDialog) requireDialog()).getButton(which);
        button.setVisibility(label == 0 ? View.GONE : View.VISIBLE);
        if (label != 0) {
            button.setText(label);
            button.setOnClickListener(view -> action.run());
        }
    }

    private void abort() {
        viewModel.cancel();
        dismiss();
    }

    private void openReleasesPage() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(UpdateService.RELEASES_PAGE)));
        } catch (final ActivityNotFoundException noBrowser) {
            binding.message.setText(R.string.repo_web_no_browser);
        }
    }

    @StringRes
    private static int failureText(
            @Nullable final UpdateException.Kind kind
    ) {
        if (kind == null) {
            return R.string.update_failed_network;
        }
        switch (kind) {
            case RATE_LIMITED:
                return R.string.update_failed_rate;
            case DAMAGED:
                return R.string.update_failed_damaged;
            case UNSUITABLE:
                return R.string.update_failed_unsuitable;
            case NETWORK:
            case CANCELLED:
            default:
                return R.string.update_failed_network;
        }
    }
}
