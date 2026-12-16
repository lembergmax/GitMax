package de.lembergmax.gitmax.ui.advanced;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.domain.GitFailureException;
import de.lembergmax.gitmax.domain.model.GitFailureKind;
import de.lembergmax.gitmax.domain.model.Reflog;
import de.lembergmax.gitmax.domain.model.ReflogAction;
import de.lembergmax.gitmax.domain.model.ReflogPosition;
import de.lembergmax.gitmax.ui.common.RelativeTime;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Die früheren Stände des Branches: nach Reset, Rebase oder Amend wieder dorthin zurück. */
final class ReflogSource implements ListSource {

    private static final String RESTORE = "restore";
    private static final int SHORT_ID = 7;

    private final Context context;
    private final ServiceLocator services;
    private final File repo;
    private String branch = "";

    ReflogSource(
            @NonNull final Context context,
            @NonNull final ServiceLocator services,
            @NonNull final File repo
    ) {
        this.context = context;
        this.services = services;
        this.repo = repo;
    }

    @Override
    public int title() {
        return R.string.reflog_title;
    }

    @Override
    public int emptyTitle() {
        return R.string.reflog_empty_title;
    }

    @Override
    public int emptyBody() {
        return R.string.reflog_empty_body;
    }

    @NonNull
    @Override
    public List<SimpleRow> load() throws GitFailureException {
        final Reflog reflog = services.advanced().reflog(repo);
        branch = reflog.branch();
        final List<SimpleRow> rows = new ArrayList<>();
        final long now = System.currentTimeMillis();
        for (final ReflogPosition position : reflog.positions()) {
            final List<String> parts = new ArrayList<>();
            if (position.current()) {
                parts.add(context.getString(R.string.branches_current));
            }
            parts.add(describe(position));
            parts.add(shortId(position));
            parts.add(RelativeTime.format(context, position.millis(), now));
            rows.add(new SimpleRow("reflog:" + rows.size() + ":" + position.commitId(), position.subject(), String.join(" · ", parts),
                    position.current() ? R.drawable.ic_check_circle : R.drawable.ic_history, null, position.current(), position));
        }
        return rows;
    }

    @NonNull
    @Override
    public List<RowAction> actions(
            @NonNull final SimpleRow row
    ) {
        final ReflogPosition position = (ReflogPosition) row.payload();
        if (position == null || position.current()) {
            return List.of();
        }
        return List.of(new RowAction(RESTORE, R.string.reflog_restore, null, new Confirm(R.string.reflog_restore,
                context.getString(R.string.reflog_restore_body, branch, shortId(position), position.subject()),
                R.string.reflog_restore_confirm)));
    }

    @Nullable
    @Override
    public Prompt createPrompt() {
        return null;
    }

    @Override
    public void create(
            @NonNull final Values values
    ) {
        throw new UnsupportedOperationException("The reflog cannot be added to");
    }

    @Override
    public int perform(
            @NonNull final SimpleRow row,
            @NonNull final String actionId,
            @NonNull final Values values
    ) throws GitFailureException {
        final ReflogPosition position = (ReflogPosition) row.payload();
        if (position == null || !RESTORE.equals(actionId)) {
            return 0;
        }
        if (services.operations().hasActive(repo)) {
            throw new GitFailureException(GitFailureKind.LOCKED, "An operation is running for this repo", null);
        }
        services.advanced().restore(repo, position.commitId());
        return R.string.reflog_restored;
    }

    private static String shortId(
            final ReflogPosition position
    ) {
        return position.commitId().substring(0, SHORT_ID);
    }

    private String describe(
            final ReflogPosition position
    ) {
        return position.action() == ReflogAction.OTHER ? position.comment() : context.getString(label(position.action()));
    }

    @StringRes
    private static int label(
            final ReflogAction action
    ) {
        switch (action) {
            case FIRST_COMMIT:
                return R.string.reflog_action_first_commit;
            case AMEND:
                return R.string.reflog_action_amend;
            case MERGE:
                return R.string.reflog_action_merge;
            case PULL:
                return R.string.reflog_action_pull;
            case RESET:
                return R.string.reflog_action_reset;
            case REBASE:
                return R.string.reflog_action_rebase;
            case REVERT:
                return R.string.reflog_action_revert;
            case CHERRY_PICK:
                return R.string.reflog_action_cherry_pick;
            case CLONE:
                return R.string.reflog_action_clone;
            case CHECKOUT:
                return R.string.reflog_action_checkout;
            case BRANCH_CREATED:
                return R.string.reflog_action_branch_created;
            case BEFORE:
                return R.string.reflog_action_before;
            case COMMIT:
            default:
                return R.string.reflog_action_commit;
        }
    }
}
