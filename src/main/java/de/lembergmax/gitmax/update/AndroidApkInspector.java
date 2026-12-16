package de.lembergmax.gitmax.update;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;

import androidx.annotation.NonNull;

import java.io.File;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** {@link ApkInspector} über den {@link PackageManager}. */
public final class AndroidApkInspector implements ApkInspector {

    private final Context context;

    public AndroidApkInspector(
            @NonNull final Context context
    ) {
        this.context = Objects.requireNonNull(context, "context").getApplicationContext();
    }

    @NonNull
    @Override
    public Optional<Apk> installed() {
        try {
            return describe(context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES));
        } catch (final PackageManager.NameNotFoundException impossible) {
            return Optional.empty();
        }
    }

    @NonNull
    @Override
    public Optional<Apk> read(
            @NonNull final File file
    ) {
        return describe(context.getPackageManager()
                .getPackageArchiveInfo(file.getAbsolutePath(), PackageManager.GET_SIGNING_CERTIFICATES));
    }

    private static Optional<Apk> describe(
            final PackageInfo info
    ) {
        if (info == null || info.packageName == null) {
            return Optional.empty();
        }
        final SigningInfo signing = info.signingInfo;
        final Signature[] certificates = signing == null ? null : signing.getApkContentsSigners();
        final Set<String> signers = new HashSet<>();
        if (certificates != null) {
            for (final Signature certificate : certificates) {
                signers.add(sha256(certificate.toByteArray()));
            }
        }
        return Optional.of(new Apk(info.packageName, info.getLongVersionCode(), signers));
    }

    private static String sha256(
            final byte[] data
    ) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (final NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is missing", impossible);
        }
    }
}
