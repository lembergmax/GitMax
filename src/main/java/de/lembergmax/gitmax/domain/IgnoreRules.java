package de.lembergmax.gitmax.domain;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Muster für {@code .gitignore}: Welche Muster sich für eine Datei anbieten und wie ein Muster in die Datei kommt.
 */
public final class IgnoreRules {

    /** Wofür ein Muster gilt. */
    public enum Scope {
        /** Genau diese Datei. */
        FILE,
        /** Der ganze Ordner, in dem die Datei liegt. */
        FOLDER,
        /** Alle Dateien mit dieser Endung, überall im Repo. */
        EXTENSION
    }

    /**
     * Ein Vorschlag.
     *
     * @param scope   wofür das Muster gilt
     * @param pattern das Muster, wie es in die Datei kommt
     * @param label   der Name, der dem Nutzer gezeigt wird: die Datei, der Ordner oder die Endung (ohne Maskierung)
     */
    public record Choice(
            @NonNull Scope scope,
            @NonNull String pattern,
            @NonNull String label
    ) {
    }

    private IgnoreRules() {
    }

    /**
     * Die Vorschläge für eine Datei, vom Engsten zum Weitesten: die Datei selbst, ihr Ordner (nur wenn sie in einem liegt) und
     * ihre Endung (nur wenn sie eine hat; {@code .gitignore}-artige Namen mit führendem Punkt und ohne weiteren Punkt zählen nicht).
     *
     * @param path Pfad relativ zum Repo mit Schrägstrichen
     */
    @NonNull
    public static List<Choice> choices(
            @NonNull final String path
    ) {
        Objects.requireNonNull(path, "path");
        final List<Choice> choices = new ArrayList<>();
        final int slash = path.lastIndexOf('/');
        final String name = path.substring(slash + 1);
        // Das führende „/“ bindet das Muster an die Wurzel des Repos: sonst träfe „datei.txt“ auch gleichnamige Dateien in Unterordnern.
        choices.add(new Choice(Scope.FILE, "/" + escape(path), path));
        if (slash > 0) {
            final String folder = path.substring(0, slash);
            choices.add(new Choice(Scope.FOLDER, "/" + escape(folder) + "/", folder + "/"));
        }
        final int dot = name.lastIndexOf('.');
        if (dot > 0 && dot < name.length() - 1) {
            final String extension = name.substring(dot);
            choices.add(new Choice(Scope.EXTENSION, "*" + escape(extension), "*" + extension));
        }
        return choices;
    }

    /**
     * Hängt das Muster an den Text einer {@code .gitignore} an, auf eigener Zeile und mit dem Zeilenende, das die Datei schon
     * benutzt. Steht das Muster schon drin, bleibt der Text, wie er ist.
     */
    @NonNull
    public static String append(
            @NonNull final String existing,
            @NonNull final String pattern
    ) {
        Objects.requireNonNull(existing, "existing");
        Objects.requireNonNull(pattern, "pattern");
        final String newline = existing.contains("\r\n") ? "\r\n" : "\n";
        for (final String line : existing.split("\r?\n", -1)) {
            if (line.equals(pattern)) {
                return existing;
            }
        }
        if (existing.isEmpty()) {
            return pattern + newline;
        }
        final boolean endsWithNewline = existing.endsWith("\n");
        return existing + (endsWithNewline ? "" : newline) + pattern + newline;
    }

    /** Maskiert, was in einem Muster etwas Besonderes bedeutet, damit der Name wörtlich gemeint ist. */
    @NonNull
    static String escape(
            @NonNull final String name
    ) {
        final StringBuilder escaped = new StringBuilder();
        for (int index = 0; index < name.length(); index += 1) {
            final char c = name.charAt(index);
            final boolean special = c == '*' || c == '?' || c == '[' || c == '\\'
                    || (index == 0 && (c == '#' || c == '!'))
                    || (c == ' ' && index == name.length() - 1);
            if (special) {
                escaped.append('\\');
            }
            escaped.append(c);
        }
        return escaped.toString();
    }
}
