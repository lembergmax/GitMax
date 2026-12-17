package de.lembergmax.gitmax.ui.releases;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.download.DownloadException;

/** Der Satz zu jedem Grund, aus dem ein Download scheitern kann. */
final class ReleaseTexts {

    private ReleaseTexts() {
    }

    @StringRes
    static int failure(
            @Nullable final DownloadException.Kind kind
    ) {
        if (kind == null) {
            return R.string.release_error_unexpected;
        }
        switch (kind) {
            case METERED:
                return R.string.release_error_metered;
            case NETWORK:
                return R.string.release_error_network;
            case ACCESS:
                return R.string.release_error_access;
            case NOT_FOUND:
                return R.string.release_error_not_found;
            case RATE_LIMITED:
                return R.string.release_error_rate_limited;
            case SERVER:
                return R.string.release_error_server;
            case INSECURE:
                return R.string.release_error_insecure;
            case NOT_A_FILE:
                return R.string.release_error_not_a_file;
            case DAMAGED:
                return R.string.release_error_damaged;
            case CHECKSUM:
                return R.string.release_error_checksum;
            case STORAGE:
                return R.string.release_error_storage;
            case CANCELLED:
                return R.string.release_cancelled;
            case UNEXPECTED:
            default:
                return R.string.release_error_unexpected;
        }
    }
}
