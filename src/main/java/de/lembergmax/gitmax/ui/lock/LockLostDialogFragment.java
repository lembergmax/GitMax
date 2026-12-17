package de.lembergmax.gitmax.ui.lock;

import android.app.Dialog;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentManager;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import de.lembergmax.gitmax.R;

/** Sagt einmal, dass sich die App-Sperre ausgeschaltet hat, weil das Gerät keine Bildschirmsperre mehr hat. */
public final class LockLostDialogFragment extends DialogFragment {

    private static final String TAG = "app_lock_lost";

    static void show(
            @NonNull final FragmentManager manager
    ) {
        new LockLostDialogFragment().show(manager, TAG);
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(
            @Nullable final Bundle savedInstanceState
    ) {
        return new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.lock_lost_title)
                .setMessage(R.string.lock_lost_body)
                .setPositiveButton(R.string.activity_close, null)
                .create();
    }
}
