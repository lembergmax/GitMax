package de.lembergmax.gitmax.ui.forge;

import android.content.Context;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.StringRes;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.domain.model.CiState;
import de.lembergmax.gitmax.domain.model.ForgeItem;
import de.lembergmax.gitmax.ui.common.RelativeTime;

import java.util.ArrayList;
import java.util.List;

/** Zeilen und Zeichen, die Liste und Detailansicht gemeinsam haben. */
final class ForgeTexts {

    private ForgeTexts() {
    }

    /** Nummer, Autor, Alter, Entwurf und Branches in einer Zeile. */
    @NonNull
    static String meta(
            @NonNull final Context context,
            @NonNull final ForgeItem item,
            final long now
    ) {
        final List<String> parts = new ArrayList<>();
        parts.add("#" + item.number());
        if (!item.author().isEmpty()) {
            parts.add(item.author());
        }
        if (item.createdMillis() > 0L) {
            parts.add(RelativeTime.format(context, item.createdMillis(), now));
        }
        if (item.draft()) {
            parts.add(context.getString(R.string.forge_draft));
        }
        if (!item.sourceBranch().isEmpty() && !item.targetBranch().isEmpty()) {
            parts.add(context.getString(R.string.forge_branches, item.sourceBranch(), item.targetBranch()));
        }
        return String.join(" · ", parts);
    }

    /** 0, wenn es nichts anzuzeigen gibt. */
    @DrawableRes
    static int ciIcon(
            @NonNull final CiState state
    ) {
        switch (state) {
            case PASSED:
                return R.drawable.ic_check_circle;
            case FAILED:
                return R.drawable.ic_error;
            case RUNNING:
                return R.drawable.ic_sync;
            case UNKNOWN:
                return R.drawable.ic_warning;
            case NONE:
            default:
                return 0;
        }
    }

    @StringRes
    static int ciLabel(
            @NonNull final CiState state
    ) {
        switch (state) {
            case PASSED:
                return R.string.forge_ci_passed;
            case FAILED:
                return R.string.forge_ci_failed;
            case RUNNING:
                return R.string.forge_ci_running;
            case UNKNOWN:
                return R.string.forge_ci_unknown;
            case NONE:
            default:
                return R.string.forge_ci_none;
        }
    }
}
