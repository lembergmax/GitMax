package de.lembergmax.gitmax.ui.viewer;

import android.content.Context;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.BackgroundColorSpan;
import android.text.style.ClickableSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.core.content.res.ResourcesCompat;

import com.google.android.material.color.MaterialColors;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.domain.markdown.MarkdownLink;
import de.lembergmax.gitmax.domain.markdown.MarkdownRun;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Macht aus den Textstücken eines Abschnitts Text mit Auszeichnungen. Links sind eigene Spans, die nur melden, wohin getippt
 * wurde; nichts öffnet sich von selbst.
 */
final class MarkdownStyler {

    private final Typeface monospace;
    private final int codeBackground;
    private final int linkColor;
    private final int mutedColor;
    private final Consumer<MarkdownLink> onLink;

    MarkdownStyler(
            @NonNull final Context context,
            @NonNull final Consumer<MarkdownLink> onLink
    ) {
        this.monospace = Optional.ofNullable(ResourcesCompat.getFont(context, R.font.commit_mono)).orElse(Typeface.MONOSPACE);
        this.codeBackground = MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurfaceContainerHigh, 0);
        this.linkColor = MaterialColors.getColor(context, androidx.appcompat.R.attr.colorPrimary, 0);
        this.mutedColor = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnSurfaceVariant, 0);
        this.onLink = Objects.requireNonNull(onLink, "onLink");
    }

    @NonNull
    CharSequence style(
            @NonNull final List<MarkdownRun> runs
    ) {
        final SpannableStringBuilder text = new SpannableStringBuilder();
        for (final MarkdownRun run : runs) {
            final int start = text.length();
            text.append(run.text());
            apply(text, run, start, text.length());
        }
        return text;
    }

    private void apply(
            final SpannableStringBuilder text,
            final MarkdownRun run,
            final int start,
            final int end
    ) {
        // Die Schriftart vor dem Schnitt: StyleSpan leitet Fett und Kursiv von der dann gültigen Schrift ab.
        if (run.styles().contains(MarkdownRun.Style.CODE)) {
            span(text, new TypefaceSpan(monospace), start, end);
            span(text, new BackgroundColorSpan(codeBackground), start, end);
        }
        if (run.styles().contains(MarkdownRun.Style.BOLD)) {
            span(text, new StyleSpan(Typeface.BOLD), start, end);
        }
        if (run.styles().contains(MarkdownRun.Style.ITALIC)) {
            span(text, new StyleSpan(Typeface.ITALIC), start, end);
        }
        if (run.styles().contains(MarkdownRun.Style.STRIKETHROUGH)) {
            span(text, new StrikethroughSpan(), start, end);
        }
        if (run.styles().contains(MarkdownRun.Style.IMAGE)) {
            span(text, new ForegroundColorSpan(mutedColor), start, end);
        }
        run.link().ifPresent(link -> span(text, new LinkSpan(link), start, end));
    }

    private static void span(
            final SpannableStringBuilder text,
            final Object span,
            final int start,
            final int end
    ) {
        text.setSpan(span, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private final class LinkSpan extends ClickableSpan {

        private final MarkdownLink link;

        private LinkSpan(
                final MarkdownLink link
        ) {
            this.link = link;
        }

        @Override
        public void onClick(
                @NonNull final View widget
        ) {
            onLink.accept(link);
        }

        @Override
        public void updateDrawState(
                @NonNull final TextPaint paint
        ) {
            paint.setColor(linkColor);
            paint.setUnderlineText(true);
        }
    }
}
