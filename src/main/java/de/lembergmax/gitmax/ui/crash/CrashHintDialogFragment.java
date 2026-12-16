package de.lembergmax.gitmax.ui.crash;

import android.app.Dialog;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import androidx.navigation.NavOptions;
import androidx.navigation.Navigation;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.ui.common.Tabs;

/** Der einmalige Hinweis beim Start, dass GitMax zuletzt abgestürzt ist, mit dem Weg zum Protokoll. */
public final class CrashHintDialogFragment extends DialogFragment {

    private static final String TAG = "crash_hint";

    /** Zeigt den Hinweis. Der Fragment-Manager baut ihn nach einer Drehung selbst wieder auf. */
    public static void show(
            @NonNull final FragmentManager manager
    ) {
        new CrashHintDialogFragment().show(manager, TAG);
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(
            @Nullable final Bundle savedInstanceState
    ) {
        return new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.crash_hint_title)
                .setMessage(R.string.crash_hint_body)
                .setPositiveButton(R.string.crash_view, (dialog, which) -> openReport(requireActivity()))
                .setNegativeButton(R.string.activity_close, null)
                .create();
    }

    /** Öffnet das Protokoll unter den Einstellungen, wo es auch später zu finden ist. */
    private static void openReport(
            @NonNull final FragmentActivity activity
    ) {
        Tabs.open(activity, R.id.settingsFragment);
        Navigation.findNavController(activity, R.id.nav_host)
                .navigate(R.id.crashReportFragment, null, new NavOptions.Builder().setLaunchSingleTop(true).build());
    }
}
