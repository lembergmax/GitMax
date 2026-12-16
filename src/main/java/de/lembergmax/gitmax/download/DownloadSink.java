package de.lembergmax.gitmax.download;

import androidx.annotation.NonNull;

import java.io.IOException;
import java.io.OutputStream;

/** Wohin geladene Dateien geschrieben werden. */
public interface DownloadSink {

    /** Eine neue, noch unsichtbare Datei. Eine vorhandene wird nie überschrieben. */
    @NonNull
    Pending create(
            @NonNull String fileName
    ) throws IOException;

    /** Räumt weg, was ein beendeter Prozess unfertig hinterlassen hat. */
    void discardInterrupted();

    /** Eine Datei, die erst mit {@link #publish()} fertig ist. */
    interface Pending {

        @NonNull
        OutputStream open() throws IOException;

        /** Macht die Datei sichtbar und liefert den Namen, unter dem sie steht (bei Namensgleichheit mit Zähler). */
        @NonNull
        String publish() throws IOException;

        /** Löscht die unfertige Datei. */
        void discard();
    }
}
