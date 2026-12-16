package de.lembergmax.gitmax.update;

import androidx.annotation.NonNull;

import java.io.File;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Was Android über die installierte App und über eine APK-Datei sagt. */
public interface ApkInspector {

    /**
     * @param name        Paketname
     * @param versionCode Zahl, die mit jeder Version steigt
     * @param signers     SHA-256 der Signatur-Zertifikate in Hexziffern
     */
    record Apk(
            @NonNull String name,
            long versionCode,
            @NonNull Set<String> signers
    ) {

        public Apk {
            Objects.requireNonNull(name, "name");
            signers = Set.copyOf(Objects.requireNonNull(signers, "signers"));
        }
    }

    /** Die laufende App. */
    @NonNull
    Optional<Apk> installed();

    /** Leer, wenn die Datei keine lesbare APK ist. */
    @NonNull
    Optional<Apk> read(
            @NonNull File file
    );
}
