package de.lembergmax.gitmax.ui.crash;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.os.Bundle;
import android.os.PersistableBundle;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.navigation.fragment.NavHostFragment;

import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.transition.MaterialSharedAxis;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.crash.CrashReport;
import de.lembergmax.gitmax.crash.CrashReportStore;
import de.lembergmax.gitmax.databinding.FragmentCrashReportBinding;
import de.lembergmax.gitmax.ui.common.AdaptiveRow;
import de.lembergmax.gitmax.ui.common.InsetsPadding;
import de.lembergmax.gitmax.ui.common.Motion;
import de.lembergmax.gitmax.ui.common.Toolbars;

import java.util.Optional;

/** Zeigt das letzte Absturzprotokoll; es lässt sich kopieren und löschen. */
public final class CrashReportFragment extends Fragment {

    private FragmentCrashReportBinding binding;

    public CrashReportFragment() {
        super(R.layout.fragment_crash_report);
    }

    @Override
    public void onCreate(
            @Nullable final Bundle savedInstanceState
    ) {
        super.onCreate(savedInstanceState);
        setEnterTransition(Motion.sharedAxis(requireContext(), MaterialSharedAxis.X, true));
        setReturnTransition(Motion.sharedAxis(requireContext(), MaterialSharedAxis.X, false));
    }

    @Override
    public void onViewCreated(
            @NonNull final View view,
            @Nullable final Bundle savedInstanceState
    ) {
        super.onViewCreated(view, savedInstanceState);
        binding = FragmentCrashReportBinding.bind(view);
        Toolbars.setupBack(this, binding.toolbar);
        InsetsPadding.apply(binding.scroll, false, true, false);
        AdaptiveRow.apply(binding.actions);

        final CrashReportStore reports = ServiceLocator.from(requireContext()).crashReports();
        final Optional<CrashReport> report = reports.read();
        report.ifPresentOrElse(this::show, this::showNothing);
        binding.delete.setOnClickListener(clicked -> {
            reports.delete();
            NavHostFragment.findNavController(this).navigateUp();
        });
    }

    @Override
    public void onDestroyView() {
        binding = null;
        super.onDestroyView();
    }

    private void show(
            @NonNull final CrashReport report
    ) {
        binding.kind.setText(report.fatal() ? R.string.crash_kind_fatal : R.string.crash_kind_background);
        binding.report.setText(report.text());
        binding.copy.setOnClickListener(clicked -> copy(report.text()));
    }

    private void showNothing() {
        binding.kind.setText(R.string.crash_none);
        binding.privacy.setVisibility(View.GONE);
        binding.actions.setVisibility(View.GONE);
    }

    /** Markiert die Zwischenablage als sensibel: Android zeigt den Inhalt dann nicht in seiner Vorschau. */
    private void copy(
            @NonNull final String text
    ) {
        final ClipData clip = ClipData.newPlainText(getString(R.string.crash_title), text);
        final PersistableBundle extras = new PersistableBundle();
        extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
        clip.getDescription().setExtras(extras);
        requireContext().getSystemService(ClipboardManager.class).setPrimaryClip(clip);
        Snackbar.make(binding.getRoot(), R.string.crash_copied, Snackbar.LENGTH_SHORT).show();
    }
}
