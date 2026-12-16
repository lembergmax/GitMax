package de.lembergmax.gitmax.ui.forge;

import android.app.Dialog;
import android.os.Bundle;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentManager;
import androidx.lifecycle.LifecycleOwner;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.databinding.DialogForgeMergeBinding;
import de.lembergmax.gitmax.domain.model.MergeCommand;
import de.lembergmax.gitmax.domain.model.MergeMethod;

import java.util.Objects;
import java.util.function.Consumer;

/**
 * Bestätigung vor dem Mergen: Titel, Ziel-Branch und Stand der Prüfungen, dazu die Art und ob der Quell-Branch gelöscht wird.
 * Die Wahl geht als Fragment-Ergebnis an den Aufrufer.
 */
public final class MergeDialogFragment extends DialogFragment {

    private static final String RESULT_KEY = "forge_merge";
    private static final String RESULT_METHOD = "method";
    private static final String RESULT_DELETE = "delete";
    private static final String RESULT_SHA = "sha";
    private static final String TAG = "MergeDialog";

    static void show(
            @NonNull final FragmentManager manager,
            @NonNull final MergePrompt prompt
    ) {
        final MergeDialogFragment dialog = new MergeDialogFragment();
        dialog.setArguments(prompt.toBundle());
        dialog.show(manager, TAG);
    }

    /** Empfängt die bestätigte Wahl, solange der Besitzer lebt. */
    static void listen(
            @NonNull final FragmentManager manager,
            @NonNull final LifecycleOwner owner,
            @NonNull final Consumer<MergeCommand> onConfirmed
    ) {
        Objects.requireNonNull(onConfirmed, "onConfirmed");
        manager.setFragmentResultListener(RESULT_KEY, owner, (key, result) -> onConfirmed.accept(new MergeCommand(
                MergeMethod.valueOf(result.getString(RESULT_METHOD, MergeMethod.MERGE.name())),
                result.getString(RESULT_SHA, ""), result.getBoolean(RESULT_DELETE))));
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(
            @Nullable final Bundle savedInstanceState
    ) {
        final MergePrompt prompt = MergePrompt.from(requireArguments());
        final DialogForgeMergeBinding binding = DialogForgeMergeBinding.inflate(getLayoutInflater());
        fill(binding, prompt);
        return new MaterialAlertDialogBuilder(requireContext())
                .setTitle(getString(R.string.forge_merge_title, prompt.number()))
                .setView(binding.getRoot())
                .setPositiveButton(R.string.forge_merge, (dialog, which) -> confirm(binding, prompt))
                .setNegativeButton(R.string.activity_cancel, null)
                .create();
    }

    private void fill(
            final DialogForgeMergeBinding binding,
            final MergePrompt prompt
    ) {
        binding.summary.setText(getString(R.string.forge_merge_into, prompt.title(), prompt.source(), prompt.target()));
        binding.checks.setText(ForgeTexts.ciLabel(prompt.ci()));
        final String warning = ForgeWriteTexts.blocker(requireContext(), prompt.blocker(), prompt.target());
        binding.warning.setVisibility(warning.isEmpty() ? View.GONE : View.VISIBLE);
        binding.warning.setText(warning);

        binding.methodMerge.setVisibility(prompt.methods().contains(MergeMethod.MERGE) ? View.VISIBLE : View.GONE);
        binding.methodSquash.setVisibility(prompt.methods().contains(MergeMethod.SQUASH) ? View.VISIBLE : View.GONE);
        binding.methodRebase.setVisibility(prompt.methods().contains(MergeMethod.REBASE) ? View.VISIBLE : View.GONE);
        binding.methodRebase.setText(prompt.gitlab() ? R.string.forge_method_fast_forward : R.string.forge_method_rebase);
        // Nach einer Drehung stellt der Dialog die eigene Wahl des Nutzers über diese Vorgabe.
        binding.methods.check(buttonOf(prompt.methods().isEmpty() ? MergeMethod.MERGE : prompt.methods().get(0)));

        binding.deleteBranch.setVisibility(prompt.offersDelete() ? View.VISIBLE : View.GONE);
        binding.deleteBranch.setText(getString(R.string.forge_merge_delete, prompt.source()));
        binding.note.setVisibility(prompt.note() == MergePrompt.Note.NONE ? View.GONE : View.VISIBLE);
        if (prompt.note() != MergePrompt.Note.NONE) {
            binding.note.setText(prompt.note() == MergePrompt.Note.SERVER_DELETES
                    ? R.string.forge_merge_server_deletes : R.string.forge_merge_request_deletes);
        }
    }

    private void confirm(
            final DialogForgeMergeBinding binding,
            final MergePrompt prompt
    ) {
        final int checked = binding.methods.getCheckedRadioButtonId();
        final MergeMethod method = checked == R.id.method_squash ? MergeMethod.SQUASH
                : checked == R.id.method_rebase ? MergeMethod.REBASE : MergeMethod.MERGE;
        final Bundle result = new Bundle();
        result.putString(RESULT_METHOD, method.name());
        result.putBoolean(RESULT_DELETE, prompt.offersDelete() && binding.deleteBranch.isChecked());
        result.putString(RESULT_SHA, prompt.sha());
        getParentFragmentManager().setFragmentResult(RESULT_KEY, result);
    }

    private static int buttonOf(
            final MergeMethod method
    ) {
        switch (method) {
            case SQUASH:
                return R.id.method_squash;
            case REBASE:
                return R.id.method_rebase;
            case MERGE:
            default:
                return R.id.method_merge;
        }
    }
}
