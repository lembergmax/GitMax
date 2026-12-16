package de.lembergmax.gitmax.ui.forge;

import android.os.Bundle;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.model.CiState;
import de.lembergmax.gitmax.domain.model.ForgeDetails;
import de.lembergmax.gitmax.domain.model.ForgeItem;
import de.lembergmax.gitmax.domain.model.ForgeSettings;
import de.lembergmax.gitmax.domain.model.MergeBlocker;
import de.lembergmax.gitmax.domain.model.MergeMethod;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Was die Bestätigung vor dem Mergen zeigt, frisch vom Server.
 *
 * @param sha          der Stand, der gemergt würde
 * @param methods      zulässige Arten, die vorgewählte zuerst
 * @param offersDelete der Quell-Branch lässt sich mitlöschen
 */
record MergePrompt(
        long number,
        @NonNull String title,
        @NonNull String source,
        @NonNull String target,
        @NonNull String sha,
        @NonNull CiState ci,
        @NonNull MergeBlocker blocker,
        @NonNull List<MergeMethod> methods,
        boolean offersDelete,
        @NonNull Note note,
        boolean gitlab
) {

    /** Ob der Server den Quell-Branch von sich aus löscht. */
    enum Note {
        NONE,
        SERVER_DELETES,
        REQUEST_DELETES
    }

    MergePrompt {
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(sha, "sha");
        Objects.requireNonNull(ci, "ci");
        Objects.requireNonNull(blocker, "blocker");
        methods = List.copyOf(Objects.requireNonNull(methods, "methods"));
        Objects.requireNonNull(note, "note");
    }

    /** Ein Branch aus einem fremden Repo, der Ziel- und der Standard-Branch werden nie zum Löschen angeboten. */
    @NonNull
    static MergePrompt of(
            @NonNull final ForgeDetails details,
            @NonNull final ForgeSettings settings,
            final boolean gitlab
    ) {
        final ForgeItem item = details.item();
        final boolean ownBranch = !item.fromFork() && !item.sourceBranch().isEmpty()
                && !item.sourceBranch().equals(item.targetBranch()) && !item.sourceBranch().equals(settings.defaultBranch());
        final Note note = ownBranch && settings.deletesMergedBranches() ? Note.SERVER_DELETES
                : ownBranch && details.removesSourceBranch() ? Note.REQUEST_DELETES : Note.NONE;
        return new MergePrompt(item.number(), item.title(), item.sourceBranch(), item.targetBranch(), item.headSha(), details.ci(),
                details.blocker(), settings.mergeMethods(), ownBranch && !settings.deletesMergedBranches(), note, gitlab);
    }

    @NonNull
    Bundle toBundle() {
        final Bundle bundle = new Bundle();
        bundle.putLong("number", number);
        bundle.putString("title", title);
        bundle.putString("source", source);
        bundle.putString("target", target);
        bundle.putString("sha", sha);
        bundle.putString("ci", ci.name());
        bundle.putString("blocker", blocker.name());
        bundle.putStringArrayList("methods", new ArrayList<>(methods.stream().map(MergeMethod::name).toList()));
        bundle.putBoolean("delete", offersDelete);
        bundle.putString("note", note.name());
        bundle.putBoolean("gitlab", gitlab);
        return bundle;
    }

    @NonNull
    static MergePrompt from(
            @NonNull final Bundle bundle
    ) {
        final List<String> names = bundle.getStringArrayList("methods");
        return new MergePrompt(bundle.getLong("number"), bundle.getString("title", ""), bundle.getString("source", ""),
                bundle.getString("target", ""), bundle.getString("sha", ""), CiState.valueOf(bundle.getString("ci", "NONE")),
                MergeBlocker.valueOf(bundle.getString("blocker", "NONE")),
                names == null ? List.of() : names.stream().map(MergeMethod::valueOf).toList(), bundle.getBoolean("delete"),
                Note.valueOf(bundle.getString("note", "NONE")), bundle.getBoolean("gitlab"));
    }
}
