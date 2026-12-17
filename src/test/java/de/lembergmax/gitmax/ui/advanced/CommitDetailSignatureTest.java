package de.lembergmax.gitmax.ui.advanced;

import static org.junit.Assert.assertEquals;

import android.content.Context;
import android.view.ContextThemeWrapper;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.domain.model.CommitDetail;
import de.lembergmax.gitmax.domain.model.CommitInfo;
import de.lembergmax.gitmax.domain.model.SignatureKind;

import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.util.List;
import java.util.Map;

/** Der Kopf eines Commits nennt, ob und womit er signiert ist, ohne eine Prüfung zu behaupten. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class CommitDetailSignatureTest {

    private final Context context = new ContextThemeWrapper(ApplicationProvider.getApplicationContext(), R.style.Theme_GitMax);

    @Test
    public void everyKindOfSignatureHasItsLine() {
        final Map<SignatureKind, Integer> texts = Map.of(
                SignatureKind.NONE, R.string.commit_signature_none,
                SignatureKind.SSH, R.string.commit_signature_ssh,
                SignatureKind.PGP, R.string.commit_signature_pgp,
                SignatureKind.X509, R.string.commit_signature_x509,
                SignatureKind.OTHER, R.string.commit_signature_other);
        final CommitDetailAdapter adapter = new CommitDetailAdapter(file -> {
        });
        final RecyclerView.ViewHolder header = adapter.onCreateViewHolder(new FrameLayout(context), adapter.getItemViewType(0));
        final CommitInfo info = new CommitInfo("0123456789012345678901234567890123456789", "Nachricht", "Nachricht",
                "Max", "max@example.invalid", 0L, List.of(), List.of());

        for (final SignatureKind kind : SignatureKind.values()) {
            adapter.submit(new CommitDetail(info, List.of(), kind));
            adapter.onBindViewHolder(header, 0);

            final TextView line = header.itemView.findViewById(R.id.signature);
            assertEquals(context.getString(texts.get(kind)), line.getText().toString());
        }
    }
}
