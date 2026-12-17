package de.lembergmax.gitmax.ui.viewer;

import android.text.Spanned;
import android.text.style.ClickableSpan;
import android.view.View;
import android.widget.TextView;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.databinding.FragmentFileViewerBinding;

import org.robolectric.shadows.ShadowLooper;

/** Die gezeichneten Zeilen der Markdown-Vorschau und ihre Links. */
final class MarkdownViews {

    private MarkdownViews() {
    }

    /** Der Link mit dieser Beschriftung samt seiner Zeile, oder {@code null}. */
    static Link link(
            final FragmentFileViewerBinding binding,
            final String label
    ) {
        for (int index = 0; index < binding.preview.getChildCount(); index += 1) {
            final TextView view = binding.preview.getChildAt(index).findViewById(R.id.text);
            if (view != null && view.getText() instanceof final Spanned text) {
                for (final ClickableSpan span : text.getSpans(0, text.length(), ClickableSpan.class)) {
                    if (text.subSequence(text.getSpanStart(span), text.getSpanEnd(span)).toString().equals(label)) {
                        return new Link(view, span);
                    }
                }
            }
        }
        return null;
    }

    static void tap(
            final FragmentFileViewerBinding binding,
            final String label
    ) {
        final Link link = link(binding, label);
        if (link == null) {
            throw new AssertionError("Kein Link „" + label + "“");
        }
        link.span().onClick(link.view());
        ShadowLooper.idleMainLooper();
    }

    /** Ein Link in einer Zeile der Vorschau. */
    record Link(
            View view,
            ClickableSpan span
    ) {
    }
}
