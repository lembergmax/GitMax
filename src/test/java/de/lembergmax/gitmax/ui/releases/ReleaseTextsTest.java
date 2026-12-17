package de.lembergmax.gitmax.ui.releases;

import static org.junit.Assert.assertEquals;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.download.DownloadException;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

/** Jeder Grund für einen gescheiterten Download hat seinen eigenen Satz. */
public final class ReleaseTextsTest {

    @Test
    public void everyReasonHasItsOwnText() {
        final Set<Integer> texts = new HashSet<>();
        for (final DownloadException.Kind kind : DownloadException.Kind.values()) {
            texts.add(ReleaseTexts.failure(kind));
        }

        assertEquals(DownloadException.Kind.values().length, texts.size());
        assertEquals(R.string.release_error_unexpected, ReleaseTexts.failure(null));
    }
}
