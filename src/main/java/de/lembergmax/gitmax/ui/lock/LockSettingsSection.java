package de.lembergmax.gitmax.ui.lock;

import android.os.Bundle;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.fragment.app.Fragment;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.databinding.FragmentSettingsBinding;
import de.lembergmax.gitmax.domain.model.LockTimeout;

import java.util.Objects;

/**
 * Der Abschnitt „App-Sperre“ der Einstellungen. Ein- und Ausschalten verlangen eine erfolgreiche Abfrage; bis dahin bleibt der
 * Schalter, wie er war.
 */
public final class LockSettingsSection implements UnlockPrompts.Listener {

    private static final String STATE_CHANGE = "app_lock.change";
    private static final String STATE_TIMEOUT = "app_lock.timeout";

    private final Fragment host;
    private final AppLock lock;
    private final UnlockPrompts.Prompt prompt;
    /** Was nach der laufenden Abfrage gelten soll; {@code null}, wenn keine läuft. */
    @Nullable
    private Boolean wanted;
    /** Die lockerere Zeit, die nach der laufenden Abfrage gelten soll; {@code null}, wenn keine gewählt ist. */
    @Nullable
    private LockTimeout wantedTimeout;
    @Nullable
    private FragmentSettingsBinding binding;

    /** Gehört ins {@code onCreate} des Fragments, damit eine offene Abfrage nach einer Drehung wieder hierher meldet. */
    public LockSettingsSection(
            @NonNull final Fragment host,
            @NonNull final AppLock lock,
            @Nullable final Bundle savedInstanceState
    ) {
        this.host = Objects.requireNonNull(host, "host");
        this.lock = Objects.requireNonNull(lock, "lock");
        this.prompt = lock.prompts().create(host, this);
        if (savedInstanceState != null && savedInstanceState.containsKey(STATE_CHANGE)) {
            this.wanted = savedInstanceState.getBoolean(STATE_CHANGE);
        }
        if (savedInstanceState != null && savedInstanceState.containsKey(STATE_TIMEOUT)) {
            this.wantedTimeout = LockTimeout.valueOf(savedInstanceState.getString(STATE_TIMEOUT));
        }
    }

    public void save(
            @NonNull final Bundle outState
    ) {
        if (wanted != null) {
            outState.putBoolean(STATE_CHANGE, wanted);
        }
        if (wantedTimeout != null) {
            outState.putString(STATE_TIMEOUT, wantedTimeout.name());
        }
    }

    public void bind(
            @NonNull final FragmentSettingsBinding views
    ) {
        binding = Objects.requireNonNull(views, "views");
        views.rowLockTimeout.icon.setImageResource(R.drawable.ic_history);
        views.rowLockTimeout.title.setText(R.string.lock_timeout_title);
        views.rowLockTimeout.getRoot().setOnClickListener(row -> chooseTimeout());
        views.switchAppLock.setOnCheckedChangeListener((button, checked) -> {
            if (checked != lock.isEnabled()) {
                button.setChecked(!checked);
                request(checked);
            }
        });
    }

    public void unbind() {
        binding = null;
    }

    /** Zeigt den gespeicherten Stand. */
    public void render() {
        if (binding == null) {
            return;
        }
        final boolean available = lock.deviceHasScreenLock();
        final boolean enabled = lock.isEnabled();
        binding.switchAppLock.setEnabled(available);
        binding.switchAppLock.setChecked(enabled);
        binding.hintAppLock.setText(available ? R.string.lock_setting_hint : R.string.lock_setting_unavailable);
        binding.rowLockTimeout.getRoot().setVisibility(enabled ? View.VISIBLE : View.GONE);
        binding.rowLockTimeout.summary.setText(label(lock.timeout()));
        host.requireActivity().setRecentsScreenshotEnabled(!enabled);
    }

    @Override
    public void onUnlocked() {
        if (wantedTimeout != null) {
            lock.setTimeout(wantedTimeout);
        } else if (wanted == null) {
            return;
        } else if (wanted) {
            lock.turnOn();
        } else {
            lock.turnOff();
        }
        wanted = null;
        wantedTimeout = null;
        render();
    }

    @Override
    public void onNotUnlocked(
            @NonNull final CharSequence message
    ) {
        wanted = null;
        wantedTimeout = null;
        render();
        if (binding != null && message.length() > 0) {
            Snackbar.make(binding.getRoot(), message, Snackbar.LENGTH_LONG).show();
        }
    }

    private void request(
            final boolean enable
    ) {
        if (!lock.deviceHasScreenLock()) {
            render();
            return;
        }
        wantedTimeout = null;
        wanted = enable;
        prompt.show(enable ? R.string.lock_prompt_enable : R.string.lock_prompt_disable);
    }

    private void chooseTimeout() {
        final LockTimeout[] timeouts = LockTimeout.values();
        final String[] labels = new String[timeouts.length];
        int checked = 0;
        for (int index = 0; index < timeouts.length; index += 1) {
            labels[index] = host.getString(label(timeouts[index]));
            if (timeouts[index] == lock.timeout()) {
                checked = index;
            }
        }
        new MaterialAlertDialogBuilder(host.requireContext())
                .setTitle(R.string.lock_timeout_title)
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    dialog.dismiss();
                    select(timeouts[which]);
                })
                .setNegativeButton(R.string.activity_close, null)
                .show();
    }

    /** Seltener zu fragen lockert die Sperre und braucht deshalb dieselbe Abfrage wie das Ausschalten. */
    private void select(
            @NonNull final LockTimeout chosen
    ) {
        wanted = null;
        if (chosen.compareTo(lock.timeout()) > 0) {
            wantedTimeout = chosen;
            prompt.show(R.string.lock_prompt_loosen);
        } else {
            lock.setTimeout(chosen);
            render();
        }
    }

    @StringRes
    private static int label(
            @NonNull final LockTimeout timeout
    ) {
        switch (timeout) {
            case IMMEDIATELY:
                return R.string.lock_timeout_immediately;
            case ONE_MINUTE:
                return R.string.lock_timeout_one_minute;
            case FIFTEEN_MINUTES:
                return R.string.lock_timeout_fifteen_minutes;
            case APP_START:
                return R.string.lock_timeout_app_start;
            case FIVE_MINUTES:
            default:
                return R.string.lock_timeout_five_minutes;
        }
    }
}
