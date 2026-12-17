package de.lembergmax.gitmax.domain.model;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** Die Art einer Signatur wird an ihrer ersten Zeile erkannt. */
public final class SignatureKindTest {

    @Test
    public void theArmorTellsTheKind() {
        assertEquals(SignatureKind.NONE, SignatureKind.of(null));
        assertEquals(SignatureKind.SSH, SignatureKind.of("-----BEGIN SSH SIGNATURE-----\nAAAA\n"));
        assertEquals(SignatureKind.PGP, SignatureKind.of("-----BEGIN PGP SIGNATURE-----\nAAAA\n"));
        assertEquals(SignatureKind.PGP, SignatureKind.of("-----BEGIN PGP MESSAGE-----\nAAAA\n"));
        assertEquals(SignatureKind.X509, SignatureKind.of("-----BEGIN SIGNED MESSAGE-----\nAAAA\n"));
        assertEquals(SignatureKind.OTHER, SignatureKind.of("etwas anderes"));
    }
}
