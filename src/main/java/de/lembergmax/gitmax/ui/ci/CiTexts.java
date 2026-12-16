package de.lembergmax.gitmax.ui.ci;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.text.format.DateUtils;
import android.view.View;

import androidx.annotation.AttrRes;
import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.StringRes;

import com.google.android.material.color.MaterialColors;
import com.google.android.material.snackbar.Snackbar;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.domain.model.CiJob;
import de.lembergmax.gitmax.domain.model.CiRun;
import de.lembergmax.gitmax.domain.model.CiStatus;
import de.lembergmax.gitmax.provider.ProviderException;
import de.lembergmax.gitmax.ui.common.ProviderErrorTexts;
import de.lembergmax.gitmax.ui.common.RelativeTime;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Zeichen, Zeilen und Meldungen, die die CI-Bildschirme gemeinsam haben. */
final class CiTexts {

    private CiTexts() {
    }

    @StringRes
    static int statusLabel(
            @NonNull final CiStatus status
    ) {
        switch (status) {
            case QUEUED:
                return R.string.ci_status_queued;
            case RUNNING:
                return R.string.ci_status_running;
            case PASSED:
                return R.string.ci_status_passed;
            case FAILED:
                return R.string.ci_status_failed;
            case CANCELLED:
                return R.string.ci_status_cancelled;
            case SKIPPED:
                return R.string.ci_status_skipped;
            case MANUAL:
                return R.string.ci_status_manual;
            case UNKNOWN:
            default:
                return R.string.ci_status_unknown;
        }
    }

    @DrawableRes
    static int statusIcon(
            @NonNull final CiStatus status
    ) {
        switch (status) {
            case QUEUED:
                return R.drawable.ic_history;
            case RUNNING:
                return R.drawable.ic_sync;
            case PASSED:
                return R.drawable.ic_check_circle;
            case FAILED:
                return R.drawable.ic_error;
            case CANCELLED:
                return R.drawable.ic_close;
            case SKIPPED:
                return R.drawable.ic_remove;
            case MANUAL:
            case UNKNOWN:
            default:
                return R.drawable.ic_warning;
        }
    }

    /** Die Farbe des Zeichens: Nur ein Scheitern fällt ins Auge. */
    static int statusColor(
            @NonNull final View view,
            @NonNull final CiStatus status
    ) {
        @AttrRes final int attribute;
        if (status == CiStatus.FAILED) {
            attribute = androidx.appcompat.R.attr.colorError;
        } else if (status == CiStatus.PASSED) {
            attribute = androidx.appcompat.R.attr.colorPrimary;
        } else {
            attribute = com.google.android.material.R.attr.colorOnSurfaceVariant;
        }
        return MaterialColors.getColor(view, attribute);
    }

    /** Workflow, Branch, Commit und Alter eines Laufs in einer Zeile. */
    @NonNull
    static String runMeta(
            @NonNull final Context context,
            @NonNull final CiRun run,
            final long now
    ) {
        final List<String> parts = new ArrayList<>();
        // Steht der Name schon in der Überschrift, wird er nicht wiederholt.
        if (!run.workflow().isEmpty() && !run.workflow().equals(run.headline())) {
            parts.add(run.workflow());
        }
        if (!run.branch().isEmpty()) {
            parts.add(run.branch());
        }
        if (!run.sha().isEmpty()) {
            parts.add(run.shortSha());
        }
        if (run.createdMillis() > 0L) {
            parts.add(RelativeTime.format(context, run.createdMillis(), now));
        }
        return String.join(" · ", parts);
    }

    /** Zustand, Stufe und Dauer eines Jobs in einer Zeile. */
    @NonNull
    static String jobMeta(
            @NonNull final Context context,
            @NonNull final CiJob job
    ) {
        final List<String> parts = new ArrayList<>();
        parts.add(context.getString(statusLabel(job.status())));
        if (!job.stage().isEmpty()) {
            parts.add(job.stage());
        }
        if (job.startedMillis() > 0L && job.finishedMillis() >= job.startedMillis()) {
            parts.add(DateUtils.formatElapsedTime((job.finishedMillis() - job.startedMillis()) / 1000L));
        }
        if (job.allowedToFail()) {
            parts.add(context.getString(R.string.ci_job_allowed_to_fail));
        }
        return String.join(" · ", parts);
    }

    /** Warum sich Läufe, Jobs oder Protokolle nicht lesen ließen. */
    @NonNull
    static String readError(
            @NonNull final Context context,
            @NonNull final ProviderException failure,
            final boolean gitlab
    ) {
        switch (failure.kind()) {
            case FORBIDDEN:
                return context.getString(gitlab ? R.string.ci_permission_read_gitlab : R.string.ci_permission_read_github);
            case NOT_FOUND:
                return context.getString(R.string.forge_repo_not_found);
            default:
                return ProviderErrorTexts.describe(context, failure);
        }
    }

    /** Öffnet eine Adresse vom Server im Browser, wenn sie eine Web-Adresse ist. */
    static void openWeb(
            @NonNull final View view,
            @NonNull final String url
    ) {
        if (!isWebAddress(url)) {
            return;
        }
        try {
            view.getContext().startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (final ActivityNotFoundException noBrowser) {
            Snackbar.make(view, R.string.repo_web_no_browser, Snackbar.LENGTH_LONG).show();
        }
    }

    static boolean isWebAddress(
            @NonNull final String url
    ) {
        final String lower = url.toLowerCase(Locale.ROOT);
        return lower.startsWith("https://") || lower.startsWith("http://");
    }
}
