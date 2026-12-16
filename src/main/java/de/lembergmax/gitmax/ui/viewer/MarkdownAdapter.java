package de.lembergmax.gitmax.ui.viewer;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.method.LinkMovementMethod;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.TextView;

import androidx.annotation.LayoutRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StyleRes;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.color.MaterialColors;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.domain.markdown.MarkdownBlock;
import de.lembergmax.gitmax.domain.markdown.MarkdownLink;

import java.util.List;
import java.util.function.Consumer;

/** Die Abschnitte der Markdown-Vorschau als Liste: Nur was zu sehen ist, bekommt Ansichten und Spans. */
final class MarkdownAdapter extends RecyclerView.Adapter<MarkdownAdapter.Holder> {

    private static final int TYPE_PARAGRAPH = 0;
    private static final int TYPE_HEADING_1 = 1;
    private static final int TYPE_HEADING_2 = 2;
    private static final int TYPE_HEADING_3 = 3;
    private static final int TYPE_HEADING_SMALL = 4;
    private static final int TYPE_PREFORMATTED = 5;
    private static final int TYPE_RULE = 6;

    /** Tiefer wird nicht mehr eingerückt, sonst bliebe für den Text kein Platz. */
    private static final int MAX_INDENT = 6;
    private static final String BULLET = "\u2022";
    private static final String NESTED_BULLET = "\u25E6";
    /** Kästchen; der Variantenwähler dahinter hält sie als Zeichen statt als Emoji. */
    private static final String OPEN_BOX = "\u2610\uFE0E";
    private static final String CHECKED_BOX = "\u2611\uFE0E";

    private final MarkdownStyler styler;
    private final int gutter;
    private final int quoteIndent;
    private final int listIndent;
    private final int spaceSmall;
    private final int space;
    private final int spaceHeading;
    private final QuoteBars quoteBars;
    private List<MarkdownBlock> blocks = List.of();

    MarkdownAdapter(
            @NonNull final Context context,
            @NonNull final Consumer<MarkdownLink> onLink
    ) {
        this.styler = new MarkdownStyler(context, onLink);
        final Resources resources = context.getResources();
        this.gutter = resources.getDimensionPixelSize(R.dimen.screen_gutter);
        this.quoteIndent = resources.getDimensionPixelSize(R.dimen.space_3);
        this.listIndent = resources.getDimensionPixelSize(R.dimen.space_6);
        this.spaceSmall = resources.getDimensionPixelSize(R.dimen.space_1);
        this.space = resources.getDimensionPixelSize(R.dimen.space_2);
        this.spaceHeading = resources.getDimensionPixelSize(R.dimen.space_4);
        this.quoteBars = new QuoteBars(MaterialColors.getColor(context, com.google.android.material.R.attr.colorOutlineVariant, 0));
    }

    /** Die Striche vor Zitaten; gehören zur selben Liste. */
    @NonNull
    RecyclerView.ItemDecoration quoteBars() {
        return quoteBars;
    }

    /** Ersetzt den Inhalt. Die Zeilen ändern sich an ihrer Stelle, damit die Liste nicht an den Anfang springt. */
    void submit(
            @NonNull final List<MarkdownBlock> next
    ) {
        if (next == blocks) {
            return;
        }
        final int previous = blocks.size();
        final int shared = Math.min(previous, next.size());
        blocks = next;
        if (shared > 0) {
            notifyItemRangeChanged(0, shared);
        }
        if (next.size() > shared) {
            notifyItemRangeInserted(shared, next.size() - shared);
        } else if (previous > shared) {
            notifyItemRangeRemoved(shared, previous - shared);
        }
    }

    @Override
    public int getItemCount() {
        return blocks.size();
    }

    @Override
    public int getItemViewType(
            final int position
    ) {
        final MarkdownBlock block = blocks.get(position);
        if (block.type() == MarkdownBlock.Type.HEADING) {
            return Math.min(block.level(), TYPE_HEADING_SMALL);
        }
        if (block.type() == MarkdownBlock.Type.RULE) {
            return TYPE_RULE;
        }
        return block.isPreformatted() ? TYPE_PREFORMATTED : TYPE_PARAGRAPH;
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(
            @NonNull final ViewGroup parent,
            final int viewType
    ) {
        final View view = LayoutInflater.from(parent.getContext()).inflate(layoutOf(viewType), parent, false);
        final Holder holder = new Holder(view);
        if (viewType >= TYPE_HEADING_1 && viewType <= TYPE_HEADING_SMALL && holder.text != null) {
            holder.text.setTextAppearance(headingAppearance(viewType));
            holder.text.setTextColor(MaterialColors.getColor(view, com.google.android.material.R.attr.colorOnSurface));
            holder.text.setAccessibilityHeading(true);
        }
        return holder;
    }

    @Override
    public void onBindViewHolder(
            @NonNull final Holder holder,
            final int position
    ) {
        final MarkdownBlock block = blocks.get(position);
        final MarkdownBlock.Placement placement = block.placement();
        final boolean marked = placement.marker().isPresent();
        final int start = gutter + Math.min(placement.quotes(), MAX_INDENT) * quoteIndent
                + Math.min(placement.lists(), MAX_INDENT) * listIndent - (marked ? listIndent : 0);
        final boolean rule = block.type() == MarkdownBlock.Type.RULE;
        holder.itemView.setPaddingRelative(start, spaceAbove(block), holder.itemView.getPaddingEnd(), rule ? space : 0);
        bindMarker(holder, placement);
        if (holder.text == null) {
            return;
        }
        holder.text.setText(styler.style(block.runs()));
        bindLinks(holder.text, block);
        if (holder.scroll != null) {
            holder.scroll.scrollTo(0, 0);
            // Die Teile eines zerteilten Blocks schließen lückenlos aneinander an.
            final boolean followed = position + 1 < blocks.size() && blocks.get(position + 1).placement().continued();
            holder.text.setPadding(holder.text.getPaddingLeft(), placement.continued() ? 0 : space,
                    holder.text.getPaddingRight(), followed ? 0 : space);
        }
    }

    private int spaceAbove(
            final MarkdownBlock block
    ) {
        if (block.placement().continued()) {
            return 0;
        }
        if (block.type() == MarkdownBlock.Type.HEADING) {
            return spaceHeading;
        }
        return block.placement().lists() > 0 ? spaceSmall : space;
    }

    private static void bindMarker(
            final Holder holder,
            final MarkdownBlock.Placement placement
    ) {
        if (holder.marker == null) {
            return;
        }
        final MarkdownBlock.Marker marker = placement.marker().orElse(null);
        holder.marker.setVisibility(marker == null ? View.GONE : View.VISIBLE);
        holder.marker.setContentDescription(null);
        if (marker == null) {
            return;
        }
        final Context context = holder.marker.getContext();
        switch (marker.kind()) {
            case NUMBER:
                holder.marker.setText(context.getString(R.string.markdown_number, marker.number()));
                break;
            case TASK_OPEN:
                holder.marker.setText(OPEN_BOX);
                holder.marker.setContentDescription(context.getString(R.string.markdown_task_open));
                break;
            case TASK_DONE:
                holder.marker.setText(CHECKED_BOX);
                holder.marker.setContentDescription(context.getString(R.string.markdown_task_done));
                break;
            case BULLET:
            default:
                holder.marker.setText(placement.lists() > 1 ? NESTED_BULLET : BULLET);
                break;
        }
    }

    private static void bindLinks(
            final TextView text,
            final MarkdownBlock block
    ) {
        if (block.runs().stream().anyMatch(run -> run.link().isPresent())) {
            text.setMovementMethod(LinkMovementMethod.getInstance());
        } else {
            text.setMovementMethod(null);
            text.setClickable(false);
            text.setLongClickable(false);
        }
    }

    @LayoutRes
    private static int layoutOf(
            final int viewType
    ) {
        if (viewType == TYPE_RULE) {
            return R.layout.item_markdown_rule;
        }
        return viewType == TYPE_PREFORMATTED ? R.layout.item_markdown_preformatted : R.layout.item_markdown_text;
    }

    @StyleRes
    private static int headingAppearance(
            final int viewType
    ) {
        switch (viewType) {
            case TYPE_HEADING_1:
                return R.style.TextAppearance_GitMax_HeadlineSmall;
            case TYPE_HEADING_2:
                return R.style.TextAppearance_GitMax_TitleLarge;
            case TYPE_HEADING_3:
                return R.style.TextAppearance_GitMax_TitleMedium;
            default:
                return R.style.TextAppearance_GitMax_TitleSmall;
        }
    }

    /** Eine Zeile; die Trennlinie hat weder Zeichen noch Text. */
    static final class Holder extends RecyclerView.ViewHolder {

        @Nullable
        private final TextView marker;
        @Nullable
        private final TextView text;
        @Nullable
        private final HorizontalScrollView scroll;

        private Holder(
                @NonNull final View view
        ) {
            super(view);
            marker = view.findViewById(R.id.marker);
            text = view.findViewById(R.id.text);
            scroll = view.findViewById(R.id.scroll);
        }
    }

    /** Ein Strich je Ebene eines Zitats, über die ganze Höhe der Zeile, damit er bei Nachbarn durchläuft. */
    private final class QuoteBars extends RecyclerView.ItemDecoration {

        private final Paint paint = new Paint();

        private QuoteBars(
                final int color
        ) {
            paint.setColor(color);
        }

        @Override
        public void onDraw(
                @NonNull final Canvas canvas,
                @NonNull final RecyclerView parent,
                @NonNull final RecyclerView.State state
        ) {
            for (int index = 0; index < parent.getChildCount(); index += 1) {
                final View child = parent.getChildAt(index);
                final int position = parent.getChildAdapterPosition(child);
                if (position == RecyclerView.NO_POSITION || position >= blocks.size()) {
                    continue;
                }
                final int quotes = Math.min(blocks.get(position).placement().quotes(), MAX_INDENT);
                for (int quote = 0; quote < quotes; quote += 1) {
                    final float left = child.getLeft() + gutter + quote * quoteIndent;
                    canvas.drawRect(left, child.getTop(), left + spaceSmall, child.getBottom(), paint);
                }
            }
        }
    }
}
