package de.lembergmax.gitmax.ui.forge;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.NavOptions;
import androidx.navigation.fragment.NavHostFragment;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textfield.TextInputLayout;
import com.google.android.material.transition.MaterialSharedAxis;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.databinding.FragmentForgeCreateBinding;
import de.lembergmax.gitmax.repository.ForgeRepository;
import de.lembergmax.gitmax.ui.common.Event;
import de.lembergmax.gitmax.ui.common.InsetsPadding;
import de.lembergmax.gitmax.ui.common.Motion;
import de.lembergmax.gitmax.ui.common.NotificationGate;
import de.lembergmax.gitmax.ui.common.Toolbars;

import java.io.File;
import java.util.List;

/** Legt einen Pull-/Merge-Request für den aktuellen Branch an und zeigt danach seine Detailansicht. */
public final class ForgeCreateFragment extends Fragment {

    public static final String ARG_DIRECTORY = "directory";

    private FragmentForgeCreateBinding binding;
    private ForgeCreateViewModel viewModel;
    private NotificationGate notificationGate;
    private boolean filled;
    private List<String> offered;

    public ForgeCreateFragment() {
        super(R.layout.fragment_forge_create);
    }

    @Override
    public void onCreate(
            @Nullable final Bundle savedInstanceState
    ) {
        super.onCreate(savedInstanceState);
        notificationGate = new NotificationGate(this);
        setEnterTransition(Motion.sharedAxis(requireContext(), MaterialSharedAxis.X, true));
        setReturnTransition(Motion.sharedAxis(requireContext(), MaterialSharedAxis.X, false));
    }

    @Override
    public void onViewCreated(
            @NonNull final View view,
            @Nullable final Bundle savedInstanceState
    ) {
        super.onViewCreated(view, savedInstanceState);
        binding = FragmentForgeCreateBinding.bind(view);
        final String directory = requireArguments().getString(ARG_DIRECTORY);
        if (directory == null) {
            throw new IllegalStateException("No repo path passed");
        }
        filled = false;
        offered = null;
        viewModel = new ViewModelProvider(this).get(ForgeCreateViewModel.class);
        viewModel.start(new File(directory));

        Toolbars.setupBack(this, binding.toolbar);
        binding.toolbar.setTitle(R.string.forge_new_request_github);
        InsetsPadding.apply(binding.scroll, false, true, false);
        watch(binding.titleInput, binding.titleLayout);
        watch(binding.baseInput, binding.baseLayout);
        watch(binding.bodyInput, binding.bodyLayout);
        binding.draft.setOnCheckedChangeListener((button, checked) -> remember());
        binding.submit.setOnClickListener(button -> submit());
        binding.push.setOnClickListener(button -> notificationGate.run(viewModel::push));
        binding.retry.setOnClickListener(button -> viewModel.load());

        viewModel.state().observe(getViewLifecycleOwner(), this::render);
        viewModel.messages().observe(getViewLifecycleOwner(), event -> {
            final String message = event == null ? null : event.consume();
            if (message != null) {
                Snackbar.make(binding.getRoot(), message, Snackbar.LENGTH_LONG).show();
            }
        });
        viewModel.created().observe(getViewLifecycleOwner(), this::openCreated);
    }

    @Override
    public void onDestroyView() {
        binding = null;
        super.onDestroyView();
    }

    private void render(
            @NonNull final ForgeCreateViewModel.State state
    ) {
        binding.toolbar.setTitle(state.gitlab() ? R.string.forge_new_request_gitlab : R.string.forge_new_request_github);
        binding.progress.setVisibility(state.loading() || state.pushing() || state.submitting() ? View.VISIBLE : View.INVISIBLE);
        final boolean blocked = state.blocked() != null;
        binding.blocked.setVisibility(blocked ? View.VISIBLE : View.GONE);
        binding.blocked.setText(state.blocked());
        binding.retry.setVisibility(blocked ? View.VISIBLE : View.GONE);
        final boolean form = !blocked && !state.source().isEmpty();
        binding.form.setVisibility(form ? View.VISIBLE : View.GONE);
        if (!form) {
            return;
        }
        fill();
        binding.project.setText(state.project());
        binding.source.setText(getString(R.string.forge_create_from, state.source()));
        offer(state.branches());

        final ForgeCreateViewModel.Publication publication = state.publication();
        binding.publishBanner.setVisibility(publication == ForgeCreateViewModel.Publication.PUBLISHED ? View.GONE : View.VISIBLE);
        binding.publishText.setText(getString(publication == ForgeCreateViewModel.Publication.UNPUBLISHED
                ? R.string.forge_create_unpublished : R.string.forge_create_outdated, state.source()));
        binding.push.setText(state.pushing() ? R.string.forge_create_pushing : R.string.forge_create_push);
        binding.push.setEnabled(!state.pushing() && !state.submitting() && !state.loading());

        binding.error.setVisibility(state.error() == null ? View.GONE : View.VISIBLE);
        binding.error.setText(state.error());
        binding.submit.setText(state.gitlab() ? R.string.forge_create_submit_gitlab : R.string.forge_create_submit_github);
        binding.submit.setEnabled(!state.submitting() && !state.pushing() && !state.loading()
                && publication != ForgeCreateViewModel.Publication.UNPUBLISHED);
    }

    /** Setzt den Entwurf einmal je Ansicht in die Felder; danach führen die Felder. */
    private void fill() {
        if (filled) {
            return;
        }
        final ForgeCreateViewModel.Draft draft = viewModel.draft();
        binding.titleInput.setText(draft.title());
        binding.baseInput.setText(draft.base(), false);
        binding.bodyInput.setText(draft.body());
        binding.draft.setChecked(draft.draft());
        filled = true;
    }

    private void offer(
            @NonNull final List<String> branches
    ) {
        if (branches != offered) {
            offered = branches;
            binding.baseInput.setAdapter(new ArrayAdapter<>(requireContext(),
                    android.R.layout.simple_list_item_1, branches));
        }
    }

    private void watch(
            @NonNull final TextView input,
            @NonNull final TextInputLayout layout
    ) {
        input.addTextChangedListener(new TextWatcher() {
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
                layout.setError(null);
                remember();
            }
        });
    }

    /** Vor dem Füllen sind die Felder leer und dürfen den Entwurf nicht überschreiben. */
    private void remember() {
        if (filled) {
            viewModel.edit(new ForgeCreateViewModel.Draft(String.valueOf(binding.titleInput.getText()),
                    String.valueOf(binding.baseInput.getText()), String.valueOf(binding.bodyInput.getText()),
                    binding.draft.isChecked()));
        }
    }

    private void submit() {
        final ForgeCreateViewModel.State state = viewModel.state().getValue();
        if (state == null) {
            return;
        }
        final ForgeCreateViewModel.Draft draft = viewModel.draft();
        if (draft.title().isBlank()) {
            binding.titleLayout.setError(getString(R.string.forge_create_title_missing));
            return;
        }
        if (draft.base().isBlank() || draft.base().strip().equals(state.source())) {
            binding.baseLayout.setError(getString(R.string.forge_create_base_missing, state.source()));
            return;
        }
        if (state.publication() == ForgeCreateViewModel.Publication.OUTDATED) {
            new MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.forge_create_push_title)
                    .setMessage(R.string.forge_create_push_body)
                    .setPositiveButton(R.string.forge_create_push_first,
                            (dialog, which) -> notificationGate.run(viewModel::push))
                    .setNeutralButton(R.string.forge_create_anyway, (dialog, which) -> viewModel.create())
                    .setNegativeButton(R.string.activity_cancel, null)
                    .show();
            return;
        }
        viewModel.create();
    }

    /** Ersetzt diesen Bildschirm durch die Detailansicht, damit „Zurück“ nicht in das Formular führt. */
    private void openCreated(
            @Nullable final Event<ForgeRepository.Entry> event
    ) {
        final ForgeRepository.Entry entry = event == null ? null : event.consume();
        if (entry == null) {
            return;
        }
        getParentFragmentManager().setFragmentResult(ForgeListFragment.RESULT_CHANGED, new Bundle());
        NavHostFragment.findNavController(this).navigate(R.id.forgeDetailFragment, ForgeArguments.of(entry),
                new NavOptions.Builder().setPopUpTo(R.id.forgeCreateFragment, true).build());
    }
}
