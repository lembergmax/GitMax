package de.lembergmax.gitmax.ui.forge;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.StringRes;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.domain.model.MergeBlocker;
import de.lembergmax.gitmax.provider.ForgeRefusedException;
import de.lembergmax.gitmax.provider.ProviderException;
import de.lembergmax.gitmax.ui.common.ProviderErrorTexts;

/** Sätze für gescheiterte schreibende Zugriffe: anlegen, kommentieren, mergen. */
final class ForgeWriteTexts {

    /** Was gerade versucht wurde; davon hängt ab, welches Recht fehlt. */
    enum Action {
        CREATE,
        COMMENT,
        MERGE
    }

    private ForgeWriteTexts() {
    }

    /** Ob der Server die Anfrage vielleicht doch ausgeführt hat: Dann darf sie nicht blind wiederholt werden. */
    @NonNull
    static String describe(
            @NonNull final Context context,
            @NonNull final ProviderException failure
    ) {
        switch (failure.kind()) {
            case NETWORK:
            case SERVER:
            case MALFORMED:
                return context.getString(R.string.forge_uncertain);
            default:
                return ProviderErrorTexts.describe(context, failure);
        }
    }

    /**
     * @param gitlab  Texte und Rechte von GitLab
     * @param blocker was laut Server dem Mergen im Weg steht
     * @param target  Ziel-Branch, für die Hinweise, die ihn nennen
     */
    @NonNull
    static String describe(
            @NonNull final Context context,
            @NonNull final ForgeRefusedException refused,
            @NonNull final Action action,
            final boolean gitlab,
            @NonNull final MergeBlocker blocker,
            @NonNull final String target
    ) {
        switch (refused.reason()) {
            case NO_PERMISSION:
                // Der Server nennt manchmal einen anderen Grund als das Token, etwa einen geschützten Branch.
                return withDetail(context, context.getString(permission(action, gitlab)), refused.detail());
            case ALREADY_OPEN:
                return context.getString(R.string.forge_refused_already_open);
            case NO_COMMITS:
                return context.getString(R.string.forge_refused_no_commits);
            case DRAFT_UNSUPPORTED:
                return context.getString(R.string.forge_refused_draft);
            case BRANCH_UNKNOWN:
                return context.getString(R.string.forge_refused_branch);
            case HEAD_CHANGED:
                return context.getString(R.string.forge_changed);
            case METHOD_NOT_ALLOWED:
                return context.getString(R.string.forge_method_not_allowed);
            case NOT_MERGEABLE:
                return blocker == MergeBlocker.NONE
                        ? withDetail(context, context.getString(R.string.forge_not_mergeable), refused.detail())
                        : blocker(context, blocker, target);
            case REJECTED:
            default:
                return refused.detail().isEmpty() ? context.getString(R.string.forge_refused_silent)
                        : withDetail(context, context.getString(R.string.forge_refused_other), refused.detail());
        }
    }

    /** Leer, wenn nichts im Weg steht. */
    @NonNull
    static String blocker(
            @NonNull final Context context,
            @NonNull final MergeBlocker blocker,
            @NonNull final String target
    ) {
        switch (blocker) {
            case CONFLICT:
                return context.getString(R.string.forge_blocker_conflict, target);
            case CHECKS:
                return context.getString(R.string.forge_blocker_checks);
            case REVIEW:
                return context.getString(R.string.forge_blocker_review);
            case BEHIND:
                return context.getString(R.string.forge_blocker_behind, target);
            case DRAFT:
                return context.getString(R.string.forge_blocker_draft);
            case PENDING:
                return context.getString(R.string.forge_blocker_pending);
            case BLOCKED:
                return context.getString(R.string.forge_blocker_blocked);
            case NONE:
            default:
                return "";
        }
    }

    @StringRes
    private static int permission(
            final Action action,
            final boolean gitlab
    ) {
        if (gitlab) {
            return R.string.forge_permission_gitlab;
        }
        switch (action) {
            case CREATE:
                return R.string.forge_permission_create_github;
            case COMMENT:
                return R.string.forge_permission_comment_github;
            case MERGE:
            default:
                return R.string.forge_permission_merge_github;
        }
    }

    /** Der Text des Servers ist fremd und wird nur als reiner Text angehängt. */
    private static String withDetail(
            final Context context,
            final String message,
            final String detail
    ) {
        return detail.isEmpty() ? message : context.getString(R.string.forge_server_says, message, detail);
    }
}
