package de.lembergmax.gitmax.domain.model;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/** Ob und womit ein Commit signiert ist. Es wird nur die Art erkannt, nichts geprüft. */
public enum SignatureKind {

    /** Keine Signatur. */
    NONE,
    /** Mit einem SSH-Schlüssel. */
    SSH,
    /** Mit GnuPG (OpenPGP). */
    PGP,
    /** Mit einem X.509-Zertifikat (S/MIME). */
    X509,
    /** Signiert, aber in keiner bekannten Art. */
    OTHER;

    /**
     * @param signature die Signatur, wie sie im Commit steht, oder {@code null} ohne Signatur
     */
    @NonNull
    public static SignatureKind of(
            @Nullable final String signature
    ) {
        if (signature == null) {
            return NONE;
        }
        if (signature.startsWith("-----BEGIN SSH SIGNATURE-----")) {
            return SSH;
        }
        if (signature.startsWith("-----BEGIN PGP ")) {
            return PGP;
        }
        if (signature.startsWith("-----BEGIN SIGNED MESSAGE-----")) {
            return X509;
        }
        return OTHER;
    }
}
