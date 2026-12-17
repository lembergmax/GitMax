package de.lembergmax.gitmax.ui.ci;

import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import de.lembergmax.gitmax.databinding.ItemCiRowBinding;
import de.lembergmax.gitmax.domain.model.CiRun;

import java.util.List;
import java.util.Objects;

/** Die Läufe eines Projekts. Alle Texte stammen vom Server und erscheinen als reiner Text. */
final class CiRunsAdapter extends RecyclerView.Adapter<CiRunsAdapter.Holder> {

    interface Listener {

        void onClick(
                @NonNull CiRun run
        );
    }

    private final Listener listener;
    private List<CiRun> runs = List.of();

    CiRunsAdapter(
            @NonNull final Listener listener
    ) {
        this.listener = Objects.requireNonNull(listener, "listener");
    }

    /** Die Liste kommt als Ganzes; unverändert bleibt sie stehen, damit sie beim Neuladen nicht springt. */
    void show(
            @NonNull final List<CiRun> next
    ) {
        if (runs.equals(next)) {
            return;
        }
        final int before = runs.size();
        runs = List.of();
        notifyItemRangeRemoved(0, before);
        runs = next;
        notifyItemRangeInserted(0, runs.size());
    }

    @Override
    public int getItemCount() {
        return runs.size();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(
            @NonNull final ViewGroup parent,
            final int viewType
    ) {
        return new Holder(ItemCiRowBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(
            @NonNull final Holder holder,
            final int position
    ) {
        final CiRun run = runs.get(position);
        final ItemCiRowBinding binding = holder.binding;
        binding.icon.setImageResource(CiTexts.statusIcon(run.status()));
        binding.icon.setImageTintList(ColorStateList.valueOf(CiTexts.statusColor(binding.icon, run.status())));
        binding.icon.setContentDescription(binding.icon.getContext().getString(CiTexts.statusLabel(run.status())));
        binding.title.setText(run.headline());
        binding.meta.setText(CiTexts.runMeta(binding.meta.getContext(), run, System.currentTimeMillis()));
        binding.getRoot().setOnClickListener(row -> listener.onClick(run));
    }

    static final class Holder extends RecyclerView.ViewHolder {

        private final ItemCiRowBinding binding;

        private Holder(
                @NonNull final ItemCiRowBinding binding
        ) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
