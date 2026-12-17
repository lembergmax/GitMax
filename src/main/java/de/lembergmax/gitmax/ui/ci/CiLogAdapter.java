package de.lembergmax.gitmax.ui.ci;

import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import de.lembergmax.gitmax.databinding.ItemCiLogLineBinding;
import de.lembergmax.gitmax.domain.model.CiLog;

import java.util.List;

/**
 * Das Protokoll, je Zeile eine Ansicht: Ein einziges Textfeld mit Hunderten Kilobyte hielte die Oberfläche an. Fremder Text,
 * deshalb ohne anklickbare Adressen.
 */
final class CiLogAdapter extends RecyclerView.Adapter<CiLogAdapter.Holder> {

    private List<CiLog.Row> rows = List.of();

    /** Unverändert bleibt das Protokoll stehen, damit es beim Neuladen nicht springt. */
    void show(
            @NonNull final List<CiLog.Row> next
    ) {
        if (rows.equals(next)) {
            return;
        }
        final int before = rows.size();
        rows = List.of();
        notifyItemRangeRemoved(0, before);
        rows = next;
        notifyItemRangeInserted(0, rows.size());
    }

    @Override
    public int getItemCount() {
        return rows.size();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(
            @NonNull final ViewGroup parent,
            final int viewType
    ) {
        return new Holder(ItemCiLogLineBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(
            @NonNull final Holder holder,
            final int position
    ) {
        holder.binding.line.setText(rows.get(position).text());
    }

    static final class Holder extends RecyclerView.ViewHolder {

        private final ItemCiLogLineBinding binding;

        private Holder(
                @NonNull final ItemCiLogLineBinding binding
        ) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
