package de.lembergmax.gitmax.git.lfs;

import de.lembergmax.gitmax.domain.GitFailureException;

/** Stand einer laufenden Übertragung; wirft, wenn der Nutzer abgebrochen hat. */
@FunctionalInterface
interface LfsTransfer {

    /** @param position wie viele Bytes des aktuellen Inhalts übertragen sind */
    void at(
            long position
    ) throws GitFailureException;
}
