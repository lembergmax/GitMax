package de.lembergmax.gitmax.domain.markdown;

import androidx.annotation.NonNull;

/**
 * Wohin ein Link eines fremden Dokuments führen darf: auf eine Webseite ({@code http}/{@code https}) oder auf eine Datei im
 * selben Repo. Alles andere (andere Schemata, Sprungmarken, Pfade aus dem Repo hinaus oder nach {@code .git}) ist kein Link.
 */
public sealed interface MarkdownLink {

    /**
     * Eine Webseite. Die Adresse ist zugleich die, die gezeigt, und die, die geöffnet wird.
     *
     * @param address Adresse, nur ASCII ohne Leer- und Steuerzeichen
     */
    record Web(
            @NonNull String address
    ) implements MarkdownLink {
    }

    /**
     * Eine Datei im Repo.
     *
     * @param path Pfad relativ zum Repo mit {@code /}, ohne {@code .} und {@code ..}
     */
    record RepoFile(
            @NonNull String path
    ) implements MarkdownLink {
    }
}
