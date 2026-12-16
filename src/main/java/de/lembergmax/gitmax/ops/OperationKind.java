package de.lembergmax.gitmax.ops;

/** Art eines Vorgangs in der Warteschlange: die langlaufenden Netzwerk-Operationen. */
public enum OperationKind {

    CLONE,
    UPDATE,
    FETCH,
    PUSH,
    /** Den Stand eines Pull-/Merge-Requests holen und auschecken. */
    CHECKOUT,
    /** Fehlende LFS-Inhalte laden. */
    LFS,
    /** Ein neues Repo beim Anbieter anlegen, lokal einrichten und zum ersten Mal pushen. */
    CREATE,
    /** Alles committen, aktualisieren und pushen. */
    SYNC
}
