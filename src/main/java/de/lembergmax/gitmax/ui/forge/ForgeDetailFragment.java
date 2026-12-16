package de.lembergmax.gitmax.ui.forge;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.transition.MaterialSharedAxis;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.databinding.FragmentForgeDetailBinding;
import de.lembergmax.gitmax.domain.model.RequestCheckout;
import de.lembergmax.gitmax.repository.ForgeRepository;
import de.lembergmax.gitmax.ui.common.Motion;
import de.lembergmax.gitmax.ui.common.Tabs;
import de.lembergmax.gitmax.ui.common.Toolbars;

import java.util.Locale;

/** Ein Request oder Issue: Beschreibung, Prüfergebnis, Gespräch und der Weg in den Browser. */
public final class ForgeDetailFragment extends Fragment {

    private FragmentForgeDetailBinding binding;
    private ForgeDetailViewModel viewModel;
    private ForgeRepository.Entry entry;

    public ForgeDetailFragment() {
        super(R.layout.fragment_forge_detail);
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
        binding = FragmentForgeDetailBinding.bind(view);
        entry = ForgeArguments.read(requireArguments());
        viewModel = new ViewModelProvider(this).get(ForgeDetailViewModel.class);
        viewModel.start(entry);

        Toolbars.setupBack(this, binding.toolbar);
        binding.toolbar.setTitle("#" + entry.item().number());
        binding.toolbar.setOnMenuItemClickListener(this::onMenuItem);
        final ForgeDetailAdapter adapter = new ForgeDetailAdapter(this::confirmCheckout);
        binding.list.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.list.setAdapter(adapter);
        viewModel.state().observe(getViewLifecycleOwner(), state -> {
            binding.progress.setVisibility(state.loading() ? View.VISIBLE : View.INVISIBLE);
            adapter.show(state);
        });
    }

    @Override
    public void onDestroyView() {
        binding = null;
        super.onDestroyView();
    }

    /** Fragt nach, weil sich die Arbeitskopie ändert; bei einem fremden Repo mit dem Hinweis, den Code erst zu lesen. */
    private void confirmCheckout(
            @NonNull final RequestCheckout checkout
    ) {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.forge_checkout)
                .setMessage(checkout.fromFork()
                        ? getString(R.string.forge_checkout_fork_body, checkout.repo().getName())
                        : getString(R.string.forge_checkout_body, checkout.repo().getName(), checkout.sourceBranch()))
                .setPositiveButton(R.string.forge_checkout_confirm, (dialog, which) -> checkOut(checkout))
                .setNegativeButton(R.string.activity_cancel, null)
                .show();
    }

    private void checkOut(
            @NonNull final RequestCheckout checkout
    ) {
        if (!viewModel.checkOut(checkout)) {
            Snackbar.make(binding.getRoot(), R.string.repo_delete_busy, Snackbar.LENGTH_LONG).show();
            return;
        }
        Snackbar.make(binding.getRoot(), R.string.forge_checkout_started, Snackbar.LENGTH_LONG)
                .setAction(R.string.clone_open_activity, view -> Tabs.open(requireActivity(), R.id.activityFragment))
                .show();
    }

    private boolean onMenuItem(
            @NonNull final MenuItem item
    ) {
        if (item.getItemId() == R.id.action_reload) {
            viewModel.load();
        } else if (item.getItemId() == R.id.action_open_web) {
            openWeb();
        } else {
            return false;
        }
        return true;
    }

    /** Die Adresse stammt vom Server: Nur Web-Adressen werden geöffnet. */
    private void openWeb() {
        final String url = entry.item().webUrl();
        final String lower = url.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("https://") && !lower.startsWith("http://")) {
            return;
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (final ActivityNotFoundException noBrowser) {
            Snackbar.make(binding.getRoot(), R.string.repo_web_no_browser, Snackbar.LENGTH_LONG).show();
        }
    }
}
