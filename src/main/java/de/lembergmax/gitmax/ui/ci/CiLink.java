package de.lembergmax.gitmax.ui.ci;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import androidx.annotation.IdRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.ui.MainActivity;

import java.io.File;
import java.util.Objects;
import java.util.Optional;

/**
 * Der Weg von der Meldung über einen roten CI-Lauf in die App. {@link MainActivity} ist von außen erreichbar, der Intent also
 * nachstellbar: Er öffnet nur Bildschirme, nennt nur den Ordner des Repos und die Nummer des Laufs, und beides wird geprüft.
 * Konto, Server und Projekt kommen nie aus dem Intent, sondern aus dem Remote des Repos; welche Ordner gelten, prüft
 * {@link CiViewModel}.
 */
public final class CiLink {

    /** Öffnet den Lauf, ohne Nummer die Liste der Läufe. */
    public static final String ACTION_SHOW = "de.lembergmax.gitmax.action.SHOW_CI_RUN";

    private static final String EXTRA_DIRECTORY = "de.lembergmax.gitmax.extra.CI_DIRECTORY";
    private static final String EXTRA_RUN = "de.lembergmax.gitmax.extra.CI_RUN";
    private static final int MAX_PATH = 4096;

    /**
     * Ein geprüftes Ziel.
     *
     * @param destination Ziel im Navigationsgraphen
     * @param arguments   dessen Argumente
     */
    public record Destination(
            @IdRes int destination,
            @NonNull Bundle arguments
    ) {
    }

    private CiLink() {
    }

    /**
     * @param run Kennung des Laufs, 0 für die Liste
     */
    @NonNull
    public static Intent intent(
            @NonNull final Context context,
            @NonNull final File repo,
            final long run
    ) {
        return new Intent(Objects.requireNonNull(context, "context"), MainActivity.class)
                .setAction(ACTION_SHOW)
                .putExtra(EXTRA_DIRECTORY, repo.getAbsolutePath())
                .putExtra(EXTRA_RUN, run);
    }

    /** Das Ziel eines solchen Intents; leer, wenn er keiner ist oder seine Angaben unbrauchbar sind. */
    @NonNull
    public static Optional<Destination> read(
            @Nullable final Intent intent
    ) {
        if (intent == null || !ACTION_SHOW.equals(intent.getAction())) {
            return Optional.empty();
        }
        final String directory = intent.getStringExtra(EXTRA_DIRECTORY);
        final long run = intent.getLongExtra(EXTRA_RUN, -1L);
        if (directory == null || directory.length() > MAX_PATH || !new File(directory).isAbsolute() || run < 0L) {
            return Optional.empty();
        }
        return Optional.of(run == 0L
                ? new Destination(R.id.ciRunsFragment, CiArguments.repo(new File(directory)))
                : new Destination(R.id.ciRunFragment, CiArguments.run(new File(directory), run)));
    }

    /** Übernimmt die Angaben in den verkleinerten Intent, den die Activity sich merkt. */
    public static void copy(
            @NonNull final Intent from,
            @NonNull final Intent to
    ) {
        if (!ACTION_SHOW.equals(from.getAction())) {
            return;
        }
        final String directory = from.getStringExtra(EXTRA_DIRECTORY);
        if (directory != null && directory.length() <= MAX_PATH) {
            to.putExtra(EXTRA_DIRECTORY, directory).putExtra(EXTRA_RUN, from.getLongExtra(EXTRA_RUN, -1L));
        }
    }
}
