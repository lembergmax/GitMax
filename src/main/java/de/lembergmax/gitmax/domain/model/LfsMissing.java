package de.lembergmax.gitmax.domain.model;

/**
 * LFS-Dateien eines Repos, an deren Stelle noch der Zeiger steht.
 *
 * @param files Anzahl der Dateien
 * @param bytes ihre Größe zusammen
 */
public record LfsMissing(
        int files,
        long bytes
) {

    public static final LfsMissing NONE = new LfsMissing(0, 0);
}
