package de.lembergmax.gitmax.ui.forge;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.databinding.ItemForgeBinding;
import de.lembergmax.gitmax.domain.model.CiState;
import de.lembergmax.gitmax.domain.model.ForgeItem;

import java.util.Objects;

/** Die Zeilen der Liste. */
final class ForgeAdapter extends ListAdapter<ForgeListViewModel.Row, ForgeAdapter.Holder> {

    /** Reaktionen auf eine Zeile. */
    interface Listener {

        void onClick(
                @NonNull ForgeListViewModel.Row row
        );

        void onShown(
                @NonNull ForgeListViewModel.Row row
        );
    }

    private static final DiffUtil.ItemCallback<ForgeListViewModel.Row> DIFF = new DiffUtil.ItemCallback<>() {
        @Override
        public boolean areItemsTheSame(
                @NonNull final ForgeListViewModel.Row oldItem,
                @NonNull final ForgeListViewModel.Row newItem
        ) {
            return oldItem.entry().item().webUrl().equals(newItem.entry().item().webUrl())
                    && oldItem.entry().item().number() == newItem.entry().item().number();
        }

        @Override
        public boolean areContentsTheSame(
                @NonNull final ForgeListViewModel.Row oldItem,
                @NonNull final ForgeListViewModel.Row newItem
        ) {
            return oldItem.equals(newItem);
        }
    };

    private final Listener listener;
    private final boolean withProject;

    ForgeAdapter(
            @NonNull final Listener listener,
            final boolean withProject
    ) {
        super(DIFF);
        this.listener = Objects.requireNonNull(listener, "listener");
        this.withProject = withProject;
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(
            @NonNull final ViewGroup parent,
            final int viewType
    ) {
        return new Holder(ItemForgeBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(
            @NonNull final Holder holder,
            final int position
    ) {
        final ForgeListViewModel.Row row = getItem(position);
        final ForgeItem item = row.details() == null ? row.entry().item() : row.details().item();
        final ItemForgeBinding binding = holder.binding;
        binding.project.setVisibility(withProject ? View.VISIBLE : View.GONE);
        binding.project.setText(item.project());
        binding.title.setText(item.title());
        binding.meta.setText(ForgeTexts.meta(binding.getRoot().getContext(), item, System.currentTimeMillis()));
        final CiState ci = row.details() == null ? CiState.NONE : row.details().ci();
        final int icon = ForgeTexts.ciIcon(ci);
        binding.ci.setVisibility(icon == 0 ? View.INVISIBLE : View.VISIBLE);
        if (icon != 0) {
            binding.ci.setImageResource(icon);
            binding.ci.setContentDescription(binding.getRoot().getContext().getString(ForgeTexts.ciLabel(ci)));
        }
        binding.ci.setImageTintList(com.google.android.material.color.MaterialColors.getColorStateListOrNull(binding.getRoot().getContext(),
                ci == CiState.FAILED ? androidx.appcompat.R.attr.colorError : com.google.android.material.R.attr.colorOnSurfaceVariant));
        binding.getRoot().setOnClickListener(view -> listener.onClick(row));
        listener.onShown(row);
    }

    static final class Holder extends RecyclerView.ViewHolder {

        private final ItemForgeBinding binding;

        private Holder(
                @NonNull final ItemForgeBinding binding
        ) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
