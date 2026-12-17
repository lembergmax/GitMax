package de.lembergmax.gitmax.ui.forge;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.MenuItem;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.transition.MaterialSharedAxis;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.databinding.FragmentForgeDetailBinding;
import de.lembergmax.gitmax.domain.model.RequestCheckout;
import de.lembergmax.gitmax.repository.ForgeRepository;
import de.lembergmax.gitmax.ui.ci.CiArguments;
import de.lembergmax.gitmax.ui.common.Event;
import de.lembergmax.gitmax.ui.common.InsetsPadding;
import de.lembergmax.gitmax.ui.common.Motion;
import de.lembergmax.gitmax.ui.common.Tabs;
import de.lembergmax.gitmax.ui.common.Toolbars;

import java.util.Locale;

/** Ein Request oder Issue: Beschreibung, Prüfergebnis, Gespräch, Kommentieren, Mergen und der Weg in den Browser. */
public final class ForgeDetailFragment extends Fragment {

    private FragmentForgeDetailBinding binding;
    private ForgeDetailViewModel viewModel;
    private ForgeRepository.Entry entry;
    private boolean scrollToNewComment;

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
        final ForgeDetailAdapter adapter = new ForgeDetailAdapter(new ForgeDetailAdapter.Actions() {
            @Override
            public void onCheckout(
                    @NonNull final RequestCheckout checkout
            ) {
                confirmCheckout(checkout);
            }

            @Override
            public void onMerge() {
                viewModel.prepareMerge();
            }

            @Override
            public void onCiRuns() {
                openCiRuns();
            }
        });
        binding.list.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.list.setAdapter(adapter);
        setupCommentBar();

        viewModel.state().observe(getViewLifecycleOwner(), state -> {
            binding.progress.setVisibility(state.loading() || state.merging() || state.sending() ? View.VISIBLE : View.INVISIBLE);
            adapter.show(state);
            renderCommentBar(state);
            if (scrollToNewComment && !state.loading()) {
                scrollToNewComment = false;
                binding.list.scrollToPosition(adapter.getItemCount() - 1);
            }
        });
        MergeDialogFragment.listen(getChildFragmentManager(), getViewLifecycleOwner(), viewModel::merge);
        viewModel.mergePrompts().observe(getViewLifecycleOwner(), event -> {
            final MergePrompt prompt = consume(event);
            if (prompt != null) {
                MergeDialogFragment.show(getChildFragmentManager(), prompt);
            }
        });
        viewModel.commentsSent().observe(getViewLifecycleOwner(), event -> {
            if (consume(event) != null) {
                binding.comment.setText("");
                scrollToNewComment = true;
                showMessage(getString(R.string.forge_comment_sent));
            }
        });
        viewModel.messages().observe(getViewLifecycleOwner(), event -> {
            final String message = consume(event);
            if (message != null) {
                showMessage(message);
            }
        });
        viewModel.merges().observe(getViewLifecycleOwner(), event -> {
            if (consume(event) != null) {
                getParentFragmentManager().setFragmentResult(ForgeListFragment.RESULT_CHANGED, new Bundle());
            }
        });
    }

    @Override
    public void onDestroyView() {
        binding = null;
        super.onDestroyView();
    }

    @Nullable
    private static <T> T consume(
            @Nullable final Event<T> event
    ) {
        return event == null ? null : event.consume();
    }

    private void setupCommentBar() {
        InsetsPadding.apply(binding.commentBar, false, true, false);
        binding.comment.setText(viewModel.commentDraft());
        binding.comment.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(
                    final CharSequence text,
                    final int start,
                    final int count,
                    final int after
            ) {
                // nichts zu tun
            }

            @Override
            public void onTextChanged(
                    final CharSequence text,
                    final int start,
                    final int before,
                    final int count
            ) {
                // nichts zu tun
            }

            @Override
            public void afterTextChanged(
                    final Editable text
            ) {
                viewModel.setCommentDraft(text.toString());
                final ForgeDetailViewModel.State state = viewModel.state().getValue();
                if (state != null) {
                    renderSend(state);
                }
            }
        });
        binding.send.setOnClickListener(button -> viewModel.sendComment());
    }

    /** Die Leiste erscheint, sobald das Gespräch gelesen ist, und bleibt beim Neuladen stehen. */
    private void renderCommentBar(
            @NonNull final ForgeDetailViewModel.State state
    ) {
        final boolean shown = state.error() == null && (state.loaded() || binding.commentBar.getVisibility() == View.VISIBLE);
        binding.commentBar.setVisibility(shown ? View.VISIBLE : View.GONE);
        binding.comment.setEnabled(!state.sending());
        binding.commentLayout.setError(state.sendError());
        renderSend(state);
    }

    private void renderSend(
            @NonNull final ForgeDetailViewModel.State state
    ) {
        binding.send.setEnabled(state.loaded() && !state.sending() && !viewModel.commentDraft().isBlank());
    }

    private void showMessage(
            @NonNull final String message
    ) {
        final Snackbar snackbar = Snackbar.make(binding.getRoot(), message, Snackbar.LENGTH_LONG);
        if (binding.commentBar.getVisibility() == View.VISIBLE) {
            snackbar.setAnchorView(binding.commentBar);
        }
        snackbar.setTextMaxLines(4).show();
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

    private void openCiRuns() {
        NavHostFragment.findNavController(this).navigate(R.id.ciRunsFragment,
                CiArguments.request(entry.accountId(), viewModel.state().getValue().item()));
    }

    private boolean onMenuItem(
            @NonNull final MenuItem item
    ) {
        if (item.getItemId() == R.id.action_reload) {
            viewModel.reload();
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
