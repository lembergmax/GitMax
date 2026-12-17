package de.lembergmax.gitmax.ui.settings;

import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.databinding.FragmentSettingsBinding;
import de.lembergmax.gitmax.domain.model.SshKeyInfo;
import de.lembergmax.gitmax.git.ssh.SshKeyStore;
import de.lembergmax.gitmax.storage.AppSettings;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Der Abschnitt „Commits signieren“ der Einstellungen. Eingeschaltet wird nur mit einem gewählten Schlüssel; gibt es keinen,
 * führt ein Hinweis zu den SSH-Schlüsseln.
 */
final class SigningSettingsSection {

    private final Fragment host;
    private final AppSettings settings;
    private final SshKeyStore keys;
    private final Runnable openKeys;
    @Nullable
    private FragmentSettingsBinding binding;

    SigningSettingsSection(
            @NonNull final Fragment host,
            @NonNull final AppSettings settings,
            @NonNull final SshKeyStore keys,
            @NonNull final Runnable openKeys
    ) {
        this.host = Objects.requireNonNull(host, "host");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.keys = Objects.requireNonNull(keys, "keys");
        this.openKeys = Objects.requireNonNull(openKeys, "openKeys");
    }

    void bind(
            @NonNull final FragmentSettingsBinding views
    ) {
        binding = Objects.requireNonNull(views, "views");
        views.rowSigningKey.icon.setImageResource(R.drawable.ic_key);
        views.rowSigningKey.title.setText(R.string.signing_key_title);
        views.rowSigningKey.getRoot().setOnClickListener(row -> chooseKey());
        views.switchSignCommits.setOnCheckedChangeListener((button, checked) -> {
            if (checked != settings.signCommits()) {
                if (checked) {
                    turnOn();
                } else {
                    settings.setSignCommits(false);
                    render();
                }
            }
        });
    }

    void unbind() {
        binding = null;
    }

    /** Zeigt den gespeicherten Stand. */
    void render() {
        if (binding == null) {
            return;
        }
        final boolean enabled = settings.signCommits();
        binding.switchSignCommits.setChecked(enabled);
        binding.rowSigningKey.getRoot().setVisibility(enabled ? View.VISIBLE : View.GONE);
        if (enabled) {
            final Optional<SshKeyInfo> chosen = chosen(keys.list());
            binding.rowSigningKey.summary.setText(chosen.isPresent()
                    ? chosen.get().label()
                    : host.getString(R.string.signing_key_missing));
        }
    }

    private Optional<SshKeyInfo> chosen(
            final List<SshKeyInfo> available
    ) {
        final Optional<String> id = settings.signingKeyId();
        return available.stream().filter(key -> id.filter(key.id()::equals).isPresent()).findFirst();
    }

    /** Mit genau einem (oder dem früher gewählten) Schlüssel sofort, sonst erst nach der Wahl. */
    private void turnOn() {
        final List<SshKeyInfo> available = keys.list();
        final Optional<SshKeyInfo> earlier = chosen(available);
        if (available.isEmpty()) {
            render();
            new MaterialAlertDialogBuilder(host.requireContext())
                    .setTitle(R.string.signing_no_keys_title)
                    .setMessage(R.string.signing_no_keys_body)
                    .setPositiveButton(R.string.signing_manage_keys, (dialog, which) -> openKeys.run())
                    .setNegativeButton(R.string.activity_cancel, null)
                    .show();
        } else if (earlier.isPresent()) {
            enableWith(earlier.get());
        } else if (available.size() == 1) {
            enableWith(available.get(0));
        } else {
            render();
            chooseKey();
        }
    }

    private void chooseKey() {
        final List<SshKeyInfo> available = keys.list();
        if (available.isEmpty()) {
            openKeys.run();
            return;
        }
        final String[] labels = available.stream().map(SshKeyInfo::label).toArray(String[]::new);
        final int checked = chosen(available).map(available::indexOf).orElse(-1);
        new MaterialAlertDialogBuilder(host.requireContext())
                .setTitle(R.string.signing_choose_title)
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    dialog.dismiss();
                    enableWith(available.get(which));
                })
                .setNegativeButton(R.string.activity_cancel, null)
                .show();
    }

    private void enableWith(
            final SshKeyInfo key
    ) {
        settings.setSigningKeyId(key.id());
        settings.setSignCommits(true);
        render();
    }
}
