package de.lembergmax.gitmax.ui.ci;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.core.widget.TextViewCompat;
import androidx.recyclerview.widget.RecyclerView;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.databinding.ItemCiRowBinding;
import de.lembergmax.gitmax.databinding.ItemCiRunHeaderBinding;
import de.lembergmax.gitmax.domain.model.CiJob;
import de.lembergmax.gitmax.domain.model.CiRun;

import java.util.Objects;

/** Kopf eines Laufs, darunter seine Jobs. Alle Texte stammen vom Server und erscheinen als reiner Text. */
final class CiRunAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

    interface Actions {

        void onOpenLog(
                @NonNull CiJob job
        );

        void onRestartFailed();

        void onRestartJob(
                @NonNull CiJob job
        );
    }

    private static final int TYPE_HEADER = 0;
    private static final int TYPE_JOB = 1;

    private final Actions actions;
    private CiRunViewModel.State state;

    CiRunAdapter(
            @NonNull final Actions actions
    ) {
        this.actions = Objects.requireNonNull(actions, "actions");
    }

    /** Ohne geladenen Lauf bleibt die Liste leer. */
    void show(
            @NonNull final CiRunViewModel.State next
    ) {
        final int before = getItemCount();
        state = next;
        final int after = getItemCount();
        // Ein Lauf hat höchstens hundert Jobs; ein Abgleich Zeile für Zeile lohnt nicht.
        notifyItemRangeChanged(0, Math.min(before, after));
        if (after > before) {
            notifyItemRangeInserted(before, after - before);
        } else if (before > after) {
            notifyItemRangeRemoved(after, before - after);
        }
    }

    @Override
    public int getItemCount() {
        return state == null || state.run() == null ? 0 : 1 + state.jobs().size();
    }

    @Override
    public int getItemViewType(
            final int position
    ) {
        return position == 0 ? TYPE_HEADER : TYPE_JOB;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(
            @NonNull final ViewGroup parent,
            final int viewType
    ) {
        final LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (viewType == TYPE_HEADER) {
            return new HeaderHolder(ItemCiRunHeaderBinding.inflate(inflater, parent, false));
        }
        return new JobHolder(ItemCiRowBinding.inflate(inflater, parent, false));
    }

    @Override
    public void onBindViewHolder(
            @NonNull final RecyclerView.ViewHolder holder,
            final int position
    ) {
        if (holder instanceof HeaderHolder header) {
            bindHeader(header.binding, state.run());
        } else {
            bindJob(((JobHolder) holder).binding, state.jobs().get(position - 1));
        }
    }

    private void bindHeader(
            final ItemCiRunHeaderBinding binding,
            final CiRun run
    ) {
        final Context context = binding.getRoot().getContext();
        binding.title.setText(run.headline());
        binding.meta.setText(CiTexts.runMeta(context, run, System.currentTimeMillis()));
        binding.status.setText(CiTexts.statusLabel(run.status()));
        binding.status.setCompoundDrawablesRelativeWithIntrinsicBounds(CiTexts.statusIcon(run.status()), 0, 0, 0);
        TextViewCompat.setCompoundDrawableTintList(binding.status,
                ColorStateList.valueOf(CiTexts.statusColor(binding.status, run.status())));
        binding.restart.setVisibility(run.status().canRestart() ? View.VISIBLE : View.GONE);
        binding.restart.setEnabled(!state.restarting());
        binding.restart.setOnClickListener(button -> actions.onRestartFailed());
        binding.writeError.setVisibility(state.writeError() == null ? View.GONE : View.VISIBLE);
        binding.writeError.setText(state.writeError());
        binding.jobsHeading.setText(state.jobs().isEmpty() && !state.loading() ? R.string.ci_jobs_empty : R.string.ci_jobs);
    }

    private void bindJob(
            final ItemCiRowBinding binding,
            final CiJob job
    ) {
        final Context context = binding.getRoot().getContext();
        binding.icon.setImageResource(CiTexts.statusIcon(job.status()));
        binding.icon.setImageTintList(ColorStateList.valueOf(CiTexts.statusColor(binding.icon, job.status())));
        // Der Zustand steht als Text in der Zeile darunter.
        binding.icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        binding.title.setText(job.name());
        binding.meta.setText(CiTexts.jobMeta(context, job));
        final boolean restartable = state.project() != null && state.project().gitlab() && job.status().canRestart();
        binding.restart.setVisibility(restartable ? View.VISIBLE : View.GONE);
        binding.restart.setEnabled(!state.restarting());
        binding.restart.setContentDescription(context.getString(R.string.ci_restart_job, job.name()));
        binding.restart.setOnClickListener(button -> actions.onRestartJob(job));
        binding.getRoot().setOnClickListener(row -> actions.onOpenLog(job));
    }

    private static final class HeaderHolder extends RecyclerView.ViewHolder {

        private final ItemCiRunHeaderBinding binding;

        private HeaderHolder(
                @NonNull final ItemCiRunHeaderBinding binding
        ) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }

    private static final class JobHolder extends RecyclerView.ViewHolder {

        private final ItemCiRowBinding binding;

        private JobHolder(
                @NonNull final ItemCiRowBinding binding
        ) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
