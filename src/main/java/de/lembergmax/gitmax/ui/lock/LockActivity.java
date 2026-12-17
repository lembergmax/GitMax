package de.lembergmax.gitmax.ui.lock;

import android.app.Activity;
import android.os.Bundle;

import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.ViewModelProvider;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.databinding.ActivityLockBinding;
import de.lembergmax.gitmax.ui.common.Appearance;
import de.lembergmax.gitmax.ui.common.InsetsPadding;

/**
 * Der Sperrbildschirm. Als eigene Activity liegt er über jedem Fenster der Activity darunter, auch über ihren Dialogen. Er
 * zeigt nichts aus der App; die Zurück-Taste verlässt die App, statt ihn zu schließen. Er endet nur, wenn entsperrt ist.
 */
public final class LockActivity extends AppCompatActivity implements UnlockPrompts.Listener {

    private AppLock lock;
    private LockViewModel visit;
    private UnlockPrompts.Prompt prompt;
    private ActivityLockBinding binding;

    @Override
    protected void onCreate(
            @Nullable final Bundle savedInstanceState
    ) {
        final ServiceLocator services = ServiceLocator.from(this);
        Appearance.applySystemColors(this, services.settings());
        super.onCreate(savedInstanceState);
        // Ohne Übergang: Während einer Animation wäre noch zu sehen, was darunter liegt.
        overrideActivityTransition(Activity.OVERRIDE_TRANSITION_OPEN, 0, 0);
        overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE, 0, 0);
        setRecentsScreenshotEnabled(false);
        EdgeToEdge.enable(this);
        binding = ActivityLockBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        InsetsPadding.apply(binding.getRoot(), true, true, true);
        getWindow().getDecorView().setTag(R.id.tag_lock_window, Boolean.TRUE);
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                moveTaskToBack(true);
            }
        });

        lock = services.appLock();
        visit = new ViewModelProvider(this).get(LockViewModel.class);
        prompt = lock.prompts().create(this, this);
        binding.unlock.setOnClickListener(button -> ask());
    }

    @Override
    protected void onPostResume() {
        super.onPostResume();
        if (!lock.isLocked()) {
            finish();
        } else if (visit.claimPrompt()) {
            ask();
        }
    }

    @Override
    protected void onStop() {
        if (!isChangingConfigurations()) {
            visit.endVisit();
        }
        super.onStop();
    }

    @Override
    public void onUnlocked() {
        lock.unlock();
        finish();
    }

    @Override
    public void onNotUnlocked(
            @NonNull final CharSequence message
    ) {
        // Fehlt inzwischen die Bildschirmsperre, ist die App-Sperre damit aus: Niemand bleibt ausgesperrt.
        if (!lock.isLocked()) {
            finish();
            return;
        }
        binding.message.setText(message);
    }

    private void ask() {
        binding.message.setText(null);
        prompt.show(R.string.lock_prompt_unlock);
    }
}
