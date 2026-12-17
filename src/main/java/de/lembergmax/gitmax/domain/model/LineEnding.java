package de.lembergmax.gitmax.domain.model;

/** Womit eine Zeile endet. */
public enum LineEnding {
    LF,
    CRLF,
    /** Die letzte Zeile einer Datei ohne Zeilenende. */
    NONE
}
