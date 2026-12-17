package de.lembergmax.gitmax.ui.releases;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.navigation.fragment.NavHostFragment;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.databinding.DialogCloneUrlBinding;
import de.lembergmax.gitmax.domain.ReleaseAddress;

import java.util.Optional;

/** Fragt nach der Adresse eines öffentlichen Repos und öffnet dessen Releases. */
public final class ReleaseAddressDialog {

    private ReleaseAddressDialog() {
    }

    public static void show(
            @NonNull final Fragment fragment
    ) {
        final DialogCloneUrlBinding binding = DialogCloneUrlBinding.inflate(fragment.getLayoutInflater());
        binding.urlLayout.setHint(R.string.releases_address_hint);
        binding.urlLayout.setHelperText(fragment.getString(R.string.releases_address_body));
        final AlertDialog dialog = new MaterialAlertDialogBuilder(fragment.requireContext())
                .setTitle(R.string.releases_by_address)
                .setView(binding.getRoot())
                .setPositiveButton(R.string.releases_address_show, null)
                .setNegativeButton(R.string.activity_cancel, null)
                .create();
        dialog.setOnShowListener(shown -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button -> {
            final Optional<ReleaseAddress> address = ReleaseAddress.parse(String.valueOf(binding.urlInput.getText()));
            if (address.isEmpty()) {
                binding.urlLayout.setError(fragment.getString(R.string.releases_address_invalid));
                return;
            }
            dialog.dismiss();
            NavHostFragment.findNavController(fragment).navigate(R.id.releasesFragment,
                    ReleaseArguments.forPublic(address.get()));
        }));
        dialog.show();
    }
}
