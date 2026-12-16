package de.lembergmax.gitmax.ui.advanced;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.color.MaterialColors;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.databinding.ItemDiffHunkBinding;
import de.lembergmax.gitmax.databinding.ItemDiffLineBinding;
import de.lembergmax.gitmax.databinding.ItemDiffSideBinding;
import de.lembergmax.gitmax.domain.model.DiffLine;
import de.lembergmax.gitmax.domain.model.LineEnding;
import de.lembergmax.gitmax.domain.model.PatchHunk;
import de.lembergmax.gitmax.domain.model.PatchLine;
import de.lembergmax.gitmax.ui.common.AdaptiveRow;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Zeigt einen Datei-Diff untereinander (Unified) oder auf breiten Fenstern nebeneinander. Lassen sich Zeilen vormerken, hat jeder
 * Abschnitt einen Knopf, und jede geänderte Zeile lässt sich antippen.
 */
final class DiffAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

    /** Was ein Tipp auslöst. */
    interface Listener {

        void onLineTapped(
                int change
        );

        void onHunk(
                @NonNull PatchHunk hunk
        );
    }

    private static final int TYPE_HUNK = 0;
    private static final int TYPE_LINE = 1;
    private static final int TYPE_SIDE = 2;

    /** Eine Zeile der Anzeige. */
    private record Row(
            @Nullable PatchHunk hunk,
            @Nullable PatchLine line,
            @Nullable PatchLine left,
            @Nullable PatchLine right
    ) {
    }

    private final Listener listener;
    private List<Row> rows = List.of();
    private Set<Integer> selected = Set.of();
    /** Beschriftung des Abschnitts-Knopfs oder 0, wenn sich nichts auswählen lässt. */
    private int hunkAction;
    /** Ob sich die geänderten Zeilen im Zeilenende oder in der Byte-Order-Mark unterscheiden; dann wird beides benannt. */
    private boolean showEndings;
    private boolean enabled = true;

    DiffAdapter(
            @NonNull final Listener listener
    ) {
        this.listener = Objects.requireNonNull(listener, "listener");
    }

    void submit(
            @NonNull final List<PatchHunk> hunks,
            final boolean sideBySide,
            @StringRes final int action
    ) {
        final List<Row> built = new ArrayList<>();
        final Set<String> endings = new HashSet<>();
        for (final PatchHunk hunk : hunks) {
            built.add(new Row(hunk, null, null, null));
            for (final PatchLine line : hunk.lines()) {
                if (line.isSelectable()) {
                    endings.add(line.ending().name() + line.byteOrderMark());
                }
            }
            if (sideBySide) {
                pair(hunk.lines(), built);
            } else {
                for (final PatchLine line : hunk.lines()) {
                    built.add(new Row(null, line, null, null));
                }
            }
        }
        rows = built;
        hunkAction = action;
        showEndings = endings.size() > 1;
        notifyDataSetChanged();
    }

    void setSelected(
            @NonNull final Set<Integer> changes
    ) {
        selected = Set.copyOf(changes);
        rebind();
    }

    /** Sperrt die Knöpfe der Abschnitte, während geschrieben wird. */
    void setEnabled(
            final boolean value
    ) {
        if (enabled != value) {
            enabled = value;
            rebind();
        }
    }

    /** Zeichnet die vorhandenen Zeilen neu, ohne die Liste zu ersetzen: Die Leseposition bleibt. */
    private void rebind() {
        notifyItemRangeChanged(0, getItemCount());
    }

    /** Stellt zusammenhängende entfernte und hinzugefügte Zeilen paarweise gegenüber. */
    private static void pair(
            final List<PatchLine> lines,
            final List<Row> out
    ) {
        int index = 0;
        while (index < lines.size()) {
            final PatchLine line = lines.get(index);
            if (line.line().type() == DiffLine.Type.CONTEXT) {
                out.add(new Row(null, null, line, line));
                index += 1;
                continue;
            }
            final List<PatchLine> removed = new ArrayList<>();
            final List<PatchLine> added = new ArrayList<>();
            while (index < lines.size() && lines.get(index).line().type() == DiffLine.Type.REMOVED) {
                removed.add(lines.get(index));
                index += 1;
            }
            while (index < lines.size() && lines.get(index).line().type() == DiffLine.Type.ADDED) {
                added.add(lines.get(index));
                index += 1;
            }
            final int count = Math.max(removed.size(), added.size());
            for (int pair = 0; pair < count; pair += 1) {
                out.add(new Row(null, null, pair < removed.size() ? removed.get(pair) : null,
                        pair < added.size() ? added.get(pair) : null));
            }
        }
    }

    @Override
    public int getItemCount() {
        return rows.size();
    }

    @Override
    public int getItemViewType(
            final int position
    ) {
        final Row row = rows.get(position);
        if (row.hunk() != null) {
            return TYPE_HUNK;
        }
        return row.line() != null ? TYPE_LINE : TYPE_SIDE;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(
            @NonNull final ViewGroup parent,
            final int viewType
    ) {
        final LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        switch (viewType) {
            case TYPE_HUNK:
                return new HunkHolder(ItemDiffHunkBinding.inflate(inflater, parent, false));
            case TYPE_LINE:
                return new LineHolder(ItemDiffLineBinding.inflate(inflater, parent, false));
            case TYPE_SIDE:
            default:
                return new SideHolder(ItemDiffSideBinding.inflate(inflater, parent, false));
        }
    }

    @Override
    public void onBindViewHolder(
            @NonNull final RecyclerView.ViewHolder holder,
            final int position
    ) {
        final Row row = rows.get(position);
        if (holder instanceof HunkHolder hunk) {
            bindHunk(hunk.binding, row.hunk());
        } else if (holder instanceof LineHolder line) {
            bindLine(line.binding, row.line());
        } else if (holder instanceof SideHolder side) {
            bindSide(side.binding, row.left(), row.right());
        }
    }

    private void bindHunk(
            final ItemDiffHunkBinding binding,
            final PatchHunk hunk
    ) {
        binding.header.setText(hunk.header());
        final boolean selectable = hunkAction != 0;
        binding.action.setVisibility(selectable ? View.VISIBLE : View.GONE);
        if (selectable) {
            binding.action.setText(hunkAction);
            binding.action.setEnabled(enabled);
            binding.action.setOnClickListener(view -> listener.onHunk(hunk));
        }
    }

    private void bindLine(
            final ItemDiffLineBinding binding,
            final PatchLine line
    ) {
        final View root = binding.getRoot();
        binding.oldNumber.setText(number(line.line().oldNumber()));
        binding.newNumber.setText(number(line.line().newNumber()));
        binding.sign.setText(sign(line.line()));
        binding.text.setText(textOf(root, line));
        root.setContentDescription(describe(root, line.line()));
        bindSelection(root, binding.mark, line);
    }

    private void bindSide(
            final ItemDiffSideBinding binding,
            @Nullable final PatchLine left,
            @Nullable final PatchLine right
    ) {
        binding.leftNumber.setText(left == null ? "" : number(left.line().oldNumber()));
        binding.leftText.setText(left == null ? "" : textOf(binding.getRoot(), left));
        binding.rightNumber.setText(right == null ? "" : number(right.line().newNumber()));
        binding.rightText.setText(right == null ? "" : textOf(binding.getRoot(), right));
        binding.left.setContentDescription(left == null ? null : describe(binding.getRoot(), left.line()));
        binding.right.setContentDescription(right == null ? null : describe(binding.getRoot(), right.line()));
        bindSelection(binding.left, binding.leftMark, left);
        bindSelection(binding.right, binding.rightMark, right);
    }

    /** Häkchenfeld, Hintergrund und Tipp einer Zeile (untereinander) bzw. einer Hälfte (nebeneinander). */
    private void bindSelection(
            final View target,
            final ImageView mark,
            @Nullable final PatchLine line
    ) {
        final boolean selectable = hunkAction != 0 && line != null && line.isSelectable();
        final boolean chosen = selectable && selected.contains(line.change());
        // Ohne Auswahl keine Spalte; mit Auswahl halten unveränderte Zeilen sie frei, damit die Texte bündig stehen.
        mark.setVisibility(hunkAction == 0 ? View.GONE : selectable ? View.VISIBLE : View.INVISIBLE);
        if (selectable) {
            mark.setImageResource(chosen ? R.drawable.ic_check_box : R.drawable.ic_check_box_blank);
            mark.setImageTintList(ColorStateList.valueOf(MaterialColors.getColor(target,
                    chosen ? androidx.appcompat.R.attr.colorPrimary
                            : com.google.android.material.R.attr.colorOutline)));
        }
        target.setBackgroundColor(background(target, line, chosen));
        target.setMinimumHeight(selectable ? target.getResources().getDimensionPixelSize(R.dimen.touch_target) : 0);
        target.setStateDescription(selectable
                ? target.getContext().getString(chosen ? R.string.diff_line_selected : R.string.diff_line_not_selected)
                : null);
        if (selectable) {
            target.setOnClickListener(view -> listener.onLineTapped(line.change()));
        } else {
            target.setOnClickListener(null);
        }
        target.setClickable(selectable);
    }

    /** Der Text der Zeile, wo nötig mit ihrem Zeilenende und der Byte-Order-Mark dahinter. */
    private CharSequence textOf(
            final View view,
            final PatchLine line
    ) {
        if (!showEndings || !line.isSelectable()) {
            return line.line().text();
        }
        final SpannableStringBuilder text = new SpannableStringBuilder(line.line().text());
        final int start = text.length();
        text.append("  ");
        if (line.byteOrderMark()) {
            text.append(view.getContext().getString(R.string.diff_ending_bom)).append(' ');
        }
        text.append(view.getContext().getString(endingLabel(line.ending())));
        text.setSpan(new ForegroundColorSpan(
                        MaterialColors.getColor(view, com.google.android.material.R.attr.colorOnSurfaceVariant)),
                start, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return text;
    }

    @StringRes
    private static int endingLabel(
            final LineEnding ending
    ) {
        switch (ending) {
            case CRLF:
                return R.string.diff_ending_crlf;
            case LF:
                return R.string.diff_ending_lf;
            case NONE:
            default:
                return R.string.diff_no_newline;
        }
    }

    /** Grün bzw. Rot je nach Art; eine ausgewählte Zeile bekommt den kräftigeren Ton. */
    private static int background(
            final View view,
            @Nullable final PatchLine line,
            final boolean chosen
    ) {
        if (line == null) {
            return Color.TRANSPARENT;
        }
        switch (line.line().type()) {
            case ADDED:
                return MaterialColors.getColor(view,
                        chosen ? R.attr.colorDiffAddedWordBackground : R.attr.colorDiffAddedBackground);
            case REMOVED:
                return MaterialColors.getColor(view,
                        chosen ? R.attr.colorDiffRemovedWordBackground : R.attr.colorDiffRemovedBackground);
            case CONTEXT:
            default:
                return Color.TRANSPARENT;
        }
    }

    private static String describe(
            final View view,
            final DiffLine line
    ) {
        final int prefix = line.type() == DiffLine.Type.ADDED ? R.string.diff_added
                : line.type() == DiffLine.Type.REMOVED ? R.string.diff_removed : R.string.diff_unchanged;
        return view.getContext().getString(prefix) + ": " + line.text();
    }

    private static String sign(
            final DiffLine line
    ) {
        switch (line.type()) {
            case ADDED:
                return "+";
            case REMOVED:
                return "−";
            case CONTEXT:
            default:
                return "";
        }
    }

    private static String number(
            final int value
    ) {
        return value > 0 ? String.valueOf(value) : "";
    }

    private static final class HunkHolder extends RecyclerView.ViewHolder {

        private final ItemDiffHunkBinding binding;

        private HunkHolder(
                @NonNull final ItemDiffHunkBinding binding
        ) {
            super(binding.getRoot());
            this.binding = binding;
            if (AdaptiveRow.isStacked(binding.getRoot().getContext())) {
                stack(binding);
            }
        }

        /** Bei großer Schrift steht der Knopf unter der Kopfzeile, sonst bräche diese um. */
        private static void stack(
                final ItemDiffHunkBinding binding
        ) {
            binding.getRoot().setOrientation(LinearLayout.VERTICAL);
            final LinearLayout.LayoutParams header = (LinearLayout.LayoutParams) binding.header.getLayoutParams();
            header.width = ViewGroup.LayoutParams.MATCH_PARENT;
            header.weight = 0f;
            binding.header.setLayoutParams(header);
            final LinearLayout.LayoutParams action = (LinearLayout.LayoutParams) binding.action.getLayoutParams();
            action.gravity = Gravity.END;
            binding.action.setLayoutParams(action);
        }
    }

    private static final class LineHolder extends RecyclerView.ViewHolder {

        private final ItemDiffLineBinding binding;

        private LineHolder(
                @NonNull final ItemDiffLineBinding binding
        ) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }

    private static final class SideHolder extends RecyclerView.ViewHolder {

        private final ItemDiffSideBinding binding;

        private SideHolder(
                @NonNull final ItemDiffSideBinding binding
        ) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
