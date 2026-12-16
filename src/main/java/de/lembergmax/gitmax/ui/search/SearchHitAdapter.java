package de.lembergmax.gitmax.ui.search;

import android.graphics.Typeface;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.color.MaterialColors;

import de.lembergmax.gitmax.databinding.ItemSearchHitBinding;
import de.lembergmax.gitmax.domain.model.SearchHit;

import java.util.function.Consumer;

/** Die Treffer: Datei mit Zeilennummer und darunter der Ausschnitt, der Treffer darin hervorgehoben. */
final class SearchHitAdapter extends ListAdapter<SearchHit, SearchHitAdapter.Holder> {

    private final Consumer<SearchHit> onOpen;

    SearchHitAdapter(
            @NonNull final Consumer<SearchHit> onOpen
    ) {
        super(new DiffUtil.ItemCallback<SearchHit>() {
            @Override
            public boolean areItemsTheSame(
                    @NonNull final SearchHit older,
                    @NonNull final SearchHit newer
            ) {
                return older.path().equals(newer.path()) && older.line() == newer.line();
            }

            @Override
            public boolean areContentsTheSame(
                    @NonNull final SearchHit older,
                    @NonNull final SearchHit newer
            ) {
                return older.equals(newer);
            }
        });
        this.onOpen = onOpen;
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(
            @NonNull final ViewGroup parent,
            final int viewType
    ) {
        return new Holder(ItemSearchHitBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(
            @NonNull final Holder holder,
            final int position
    ) {
        final SearchHit hit = getItem(position);
        holder.binding.location.setText(String.join(":", hit.path(), String.valueOf(hit.line())));
        holder.binding.excerpt.setText(highlighted(holder.binding, hit));
        holder.binding.getRoot().setOnClickListener(view -> onOpen.accept(hit));
    }

    private static CharSequence highlighted(
            final ItemSearchHitBinding binding,
            final SearchHit hit
    ) {
        final SpannableString text = new SpannableString(hit.excerpt());
        final int background = MaterialColors.getColor(binding.excerpt, com.google.android.material.R.attr.colorSecondaryContainer);
        final int foreground = MaterialColors.getColor(binding.excerpt, com.google.android.material.R.attr.colorOnSecondaryContainer);
        for (final Object span : new Object[]{new BackgroundColorSpan(background), new ForegroundColorSpan(foreground),
                new StyleSpan(Typeface.BOLD)}) {
            text.setSpan(span, hit.matchStart(), hit.matchEnd(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return text;
    }

    static final class Holder extends RecyclerView.ViewHolder {

        private final ItemSearchHitBinding binding;

        private Holder(
                @NonNull final ItemSearchHitBinding binding
        ) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
