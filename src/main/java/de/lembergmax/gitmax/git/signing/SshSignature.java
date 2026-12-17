package de.lembergmax.gitmax.git.signing;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.SigningFailedException;

import org.apache.sshd.common.config.keys.KeyUtils;
import org.apache.sshd.common.signature.BuiltinSignatures;
import org.apache.sshd.common.signature.Signature;
import org.apache.sshd.common.util.buffer.Buffer;
import org.apache.sshd.common.util.buffer.ByteArrayBuffer;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.PublicKey;
import java.util.Base64;

/**
 * Signaturen im Format von {@code ssh-keygen -Y sign} (SSHSIG, Namensraum {@code git}, Prüfsumme SHA-512), wie Git sie bei
 * {@code gpg.format=ssh} erzeugt. Der private Schlüssel wird nur als Objekt benutzt, nie als Datei. RSA signiert mit
 * {@code rsa-sha2-512}; das veraltete {@code ssh-rsa} (SHA-1) lehnt OpenSSH ab.
 */
final class SshSignature {

    private static final byte[] MAGIC = "SSHSIG".getBytes(StandardCharsets.US_ASCII);
    private static final String NAMESPACE = "git";
    private static final String HASH_NAME = "sha512";
    private static final String HASH_ALGORITHM = "SHA-512";
    private static final String RSA_KEY_TYPE = "ssh-rsa";
    private static final String RSA_SIGNATURE_TYPE = "rsa-sha2-512";
    private static final long VERSION = 1L;
    private static final int LINE_LENGTH = 70;
    private static final String ARMOR_BEGIN = "-----BEGIN SSH SIGNATURE-----";
    private static final String ARMOR_END = "-----END SSH SIGNATURE-----";

    private SshSignature() {
    }

    @NonNull
    static byte[] sign(
            @NonNull final KeyPair pair,
            @NonNull final byte[] payload
    ) throws SigningFailedException {
        final String keyType = KeyUtils.getKeyType(pair.getPublic());
        final String algorithm = RSA_KEY_TYPE.equals(keyType) ? RSA_SIGNATURE_TYPE : keyType;
        final Buffer signed = new ByteArrayBuffer();
        signed.putRawBytes(MAGIC);
        putContext(signed);
        signed.putBytes(digest(payload));
        final Buffer signature = new ByteArrayBuffer();
        signature.putString(algorithm);
        signature.putBytes(rawSignature(algorithm, pair, signed.getCompactData()));
        return armor(envelope(pair.getPublic(), signature.getCompactData()));
    }

    /** Namensraum, reserviertes Feld und Prüfsumme: stehen in den signierten Daten und in der Signatur. */
    private static void putContext(
            final Buffer buffer
    ) {
        buffer.putString(NAMESPACE);
        buffer.putString("");
        buffer.putString(HASH_NAME);
    }

    private static byte[] envelope(
            final PublicKey publicKey,
            final byte[] signature
    ) {
        final Buffer envelope = new ByteArrayBuffer();
        envelope.putRawBytes(MAGIC);
        envelope.putUInt(VERSION);
        envelope.putPublicKey(publicKey);
        putContext(envelope);
        envelope.putBytes(signature);
        return envelope.getCompactData();
    }

    private static byte[] digest(
            final byte[] payload
    ) throws SigningFailedException {
        try {
            return MessageDigest.getInstance(HASH_ALGORITHM).digest(payload);
        } catch (final NoSuchAlgorithmException missing) {
            throw new SigningFailedException("SHA-512 is not available", missing);
        }
    }

    private static byte[] rawSignature(
            final String algorithm,
            final KeyPair pair,
            final byte[] data
    ) throws SigningFailedException {
        final BuiltinSignatures factory = algorithm == null ? null : BuiltinSignatures.fromFactoryName(algorithm);
        if (factory == null || !factory.isSupported()) {
            throw new SigningFailedException("This key type cannot sign commits: " + algorithm, null);
        }
        try {
            final Signature signer = factory.create();
            signer.initSigner(null, pair.getPrivate());
            signer.update(null, data);
            return signer.sign(null);
        } catch (final Exception failure) {
            throw new SigningFailedException("The signature could not be created", failure);
        }
    }

    private static byte[] armor(
            final byte[] envelope
    ) {
        final String encoded = Base64.getMimeEncoder(LINE_LENGTH, new byte[] {'\n'}).encodeToString(envelope);
        return (ARMOR_BEGIN + '\n' + encoded + '\n' + ARMOR_END + '\n').getBytes(StandardCharsets.US_ASCII);
    }
}
