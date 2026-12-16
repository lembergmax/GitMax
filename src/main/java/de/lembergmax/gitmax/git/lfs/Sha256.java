package de.lembergmax.gitmax.git.lfs;

import androidx.annotation.NonNull;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** SHA-256, die Kennung eines LFS-Inhalts. */
final class Sha256 {

    private Sha256() {
    }

    @NonNull
    static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (final NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("Every Java platform provides SHA-256", impossible);
        }
    }

    /** Schließt die Prüfsumme ab und liefert sie in Kleinbuchstaben. */
    @NonNull
    static String hex(
            @NonNull final MessageDigest digest
    ) {
        final StringBuilder hex = new StringBuilder();
        for (final byte value : digest.digest()) {
            hex.append(Character.forDigit((value >> 4) & 0xf, 16)).append(Character.forDigit(value & 0xf, 16));
        }
        return hex.toString();
    }
}
