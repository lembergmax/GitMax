package de.lembergmax.gitmax.ui.forge;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.databinding.ItemForgeCommentBinding;
import de.lembergmax.gitmax.databinding.ItemForgeHeaderBinding;
import de.lembergmax.gitmax.domain.model.CiState;
import de.lembergmax.gitmax.domain.model.ForgeComment;
import de.lembergmax.gitmax.domain.model.RequestCheckout;
import de.lembergmax.gitmax.domain.model.RequestState;
import de.lembergmax.gitmax.ui.common.RelativeTime;

import java.util.Objects;

/**
 * Kopf mit Beschreibung, darunter das Gespräch. Alle Texte stammen von anderen Menschen und erscheinen als reiner Text, ohne
 * anklickbare Adressen und ohne nachgeladene Bilder.
 */
final class ForgeDetailAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

    /** Die Knöpfe im Kopf. */
    interface Actions {

        void onCheckout(
                @NonNull RequestCheckout checkout
        );

        void onMerge();

        void onCiRuns();
    }

    /** Längere Texte werden gekürzt; das Layout eines riesigen Textes hielte die Oberfläche an. */
    private static final int MAX_TEXT = 20_000;
    private static final int FULL_PAGE = 100;
    private static final int TYPE_HEADER = 0;
    private static final int TYPE_COMMENT = 1;

    private final Actions actions;
    private ForgeDetailViewModel.State state;

    ForgeDetailAdapter(
            @NonNull final Actions actions
    ) {
        this.actions = Objects.requireNonNull(actions, "actions");
    }

    void show(
            @NonNull final ForgeDetailViewModel.State next
    ) {
        final int before = getItemCount();
        final boolean sameConversation = state != null && state.comments().equals(next.comments());
        state = next;
        if (before == 0) {
            notifyItemRangeInserted(0, getItemCount());
            return;
        }
        notifyItemChanged(0);
        // Das Gespräch kommt als Ganzes; ein Abgleich Zeile für Zeile lohnt nicht. Unverändert bleibt es stehen, damit die
        // Liste beim Senden oder Mergen nicht springt.
        if (!sameConversation) {
            notifyItemRangeRemoved(1, before - 1);
            notifyItemRangeInserted(1, getItemCount() - 1);
        }
    }

    @Override
    public int getItemCount() {
        return state == null ? 0 : 1 + state.comments().size();
    }

    @Override
    public int getItemViewType(
            final int position
    ) {
        return position == 0 ? TYPE_HEADER : TYPE_COMMENT;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(
            @NonNull final ViewGroup parent,
            final int viewType
    ) {
        final LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (viewType == TYPE_HEADER) {
            return new HeaderHolder(ItemForgeHeaderBinding.inflate(inflater, parent, false));
        }
        return new CommentHolder(ItemForgeCommentBinding.inflate(inflater, parent, false));
    }

    @Override
    public void onBindViewHolder(
            @NonNull final RecyclerView.ViewHolder holder,
            final int position
    ) {
        if (holder instanceof HeaderHolder header) {
            bindHeader(header.binding);
        } else {
            bindComment(((CommentHolder) holder).binding, state.comments().get(position - 1));
        }
    }

    private void bindHeader(
            final ItemForgeHeaderBinding binding
    ) {
        final Context context = binding.getRoot().getContext();
        binding.project.setText(state.item().project());
        binding.title.setText(state.item().title());
        binding.meta.setText(ForgeTexts.meta(context, state.item(), System.currentTimeMillis()));
        final boolean showCi = state.item().changeRequest() && !state.loading() && state.error() == null;
        binding.ci.setVisibility(showCi ? View.VISIBLE : View.GONE);
        if (showCi) {
            binding.ci.setText(ForgeTexts.ciLabel(state.ci()));
            binding.ci.setCompoundDrawablesRelativeWithIntrinsicBounds(ForgeTexts.ciIcon(state.ci()), 0, 0, 0);
        }
        binding.body.setText(state.item().body().isEmpty() ? context.getString(R.string.forge_no_description)
                : shortened(context, state.item().body()));
        binding.error.setVisibility(state.error() == null ? View.GONE : View.VISIBLE);
        binding.error.setText(state.error());
        binding.ciRuns.setVisibility(state.item().changeRequest() && state.loaded() && state.ci() != CiState.NONE
                ? View.VISIBLE : View.GONE);
        binding.ciRuns.setOnClickListener(button -> actions.onCiRuns());
        final RequestCheckout checkout = state.checkout();
        binding.checkout.setVisibility(checkout == null ? View.GONE : View.VISIBLE);
        binding.checkout.setOnClickListener(checkout == null ? null : button -> actions.onCheckout(checkout));
        bindMerge(binding, context);
        binding.checkoutNote.setVisibility(state.item().changeRequest() && !state.loading() && state.error() == null
                && checkout == null ? View.VISIBLE : View.GONE);
        final int conversation;
        if (state.loading() || state.error() != null) {
            conversation = R.string.forge_conversation;
        } else if (state.comments().isEmpty()) {
            conversation = R.string.forge_no_comments;
        } else {
            conversation = state.comments().size() >= FULL_PAGE ? R.string.forge_conversation_cut : R.string.forge_conversation;
        }
        binding.conversation.setText(conversation);
    }

    private void bindMerge(
            final ItemForgeHeaderBinding binding,
            final Context context
    ) {
        binding.merge.setVisibility(state.canMerge() ? View.VISIBLE : View.GONE);
        binding.merge.setEnabled(!state.merging());
        binding.merge.setOnClickListener(button -> actions.onMerge());
        final int note;
        if (state.state() == RequestState.MERGED) {
            note = R.string.forge_state_merged;
        } else if (state.state() == RequestState.CLOSED) {
            note = R.string.forge_state_closed;
        } else if (state.loaded() && state.item().changeRequest() && state.item().draft()) {
            note = R.string.forge_blocker_draft;
        } else {
            note = 0;
        }
        binding.stateNote.setVisibility(note == 0 ? View.GONE : View.VISIBLE);
        binding.stateNote.setText(note == 0 ? "" : context.getString(note));
        binding.writeError.setVisibility(state.writeError() == null ? View.GONE : View.VISIBLE);
        binding.writeError.setText(state.writeError());
    }

    private static void bindComment(
            final ItemForgeCommentBinding binding,
            final ForgeComment comment
    ) {
        final Context context = binding.getRoot().getContext();
        final String who;
        switch (comment.kind()) {
            case APPROVED:
                who = context.getString(R.string.forge_approved, comment.author());
                break;
            case CHANGES_REQUESTED:
                who = context.getString(R.string.forge_changes_requested, comment.author());
                break;
            case COMMENT:
            default:
                who = comment.author();
                break;
        }
        binding.author.setText(comment.createdMillis() > 0L
                ? who + " · " + RelativeTime.format(context, comment.createdMillis(), System.currentTimeMillis()) : who);
        binding.path.setVisibility(comment.path().isEmpty() ? View.GONE : View.VISIBLE);
        binding.path.setText(comment.path());
        binding.body.setVisibility(comment.body().isEmpty() ? View.GONE : View.VISIBLE);
        binding.body.setText(shortened(context, comment.body()));
    }

    private static String shortened(
            final Context context,
            final String text
    ) {
        return text.length() <= MAX_TEXT ? text : text.substring(0, MAX_TEXT) + "\n" + context.getString(R.string.forge_cut);
    }

    private static final class HeaderHolder extends RecyclerView.ViewHolder {

        private final ItemForgeHeaderBinding binding;

        private HeaderHolder(
                @NonNull final ItemForgeHeaderBinding binding
        ) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }

    private static final class CommentHolder extends RecyclerView.ViewHolder {

        private final ItemForgeCommentBinding binding;

        private CommentHolder(
                @NonNull final ItemForgeCommentBinding binding
        ) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
