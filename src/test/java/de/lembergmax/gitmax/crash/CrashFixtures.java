package de.lembergmax.gitmax.crash;

import android.app.Application;

import de.lembergmax.gitmax.ServiceLocator;

import java.io.IOException;
import java.io.UncheckedIOException;

/** Legt für Oberflächen-Tests ein Protokoll im Speicher der laufenden App an. */
public final class CrashFixtures {

    private CrashFixtures() {
    }

    public static void save(
            final Application app,
            final boolean fatal,
            final String text
    ) {
        try {
            ServiceLocator.from(app).crashReports().record(new CrashReport(System.currentTimeMillis(), fatal, false, text));
        } catch (final IOException unwritable) {
            throw new UncheckedIOException(unwritable);
        }
    }
}
