package de.lembergmax.gitmax.update;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.AppVersion;
import de.lembergmax.gitmax.domain.model.AppRelease;
import de.lembergmax.gitmax.provider.GithubReleases;
import de.lembergmax.gitmax.storage.AppSettings;

import java.io.File;
import java.io.IOException;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.LongSupplier;

/**
 * Sucht neue Versionen der App auf GitHub, lädt sie und prüft sie, bevor Android sie installieren darf.
 *
 * <p>Nur eine App, die selbst mit dem Release-Schlüssel signiert ist, sucht und lädt: Über eine Debug-Version ließe Android die
 * veröffentlichte APK ohnehin nicht installieren, und Entwicklungs- und Test-Builds fragen so nie bei GitHub an.
 */
public final class UpdateService {

    /** SHA-256 des Zertifikats, mit dem jede veröffentlichte Version signiert ist. */
    public static final String RELEASE_CERTIFICATE = "ce7c801db4d6a04dfbb1ef9bc32520e27e13c9476ff9063cc97cba616cb667cb";

    /** Die Seite mit allen veröffentlichten Versionen, für den ersten Wechsel von Hand. */
    public static final String RELEASES_PAGE = "https://github.com/lembergmax/GitMax/releases";

    private static final long START_CHECK_INTERVAL_MS = 24L * 60L * 60L * 1000L;

    private final GithubReleases releases;
    private final ApkDownload download;
    private final ApkInspector inspector;
    private final AppSettings settings;
    private final String currentVersion;
    private final String releaseCertificate;
    private final File directory;
    private final LongSupplier clock;
    private volatile AppRelease found;

    public UpdateService(
            @NonNull final GithubReleases releases,
            @NonNull final ApkDownload download,
            @NonNull final ApkInspector inspector,
            @NonNull final AppSettings settings,
            @NonNull final String currentVersion,
            @NonNull final String releaseCertificate,
            @NonNull final File directory,
            @NonNull final LongSupplier clock
    ) {
        this.releases = Objects.requireNonNull(releases, "releases");
        this.download = Objects.requireNonNull(download, "download");
        this.inspector = Objects.requireNonNull(inspector, "inspector");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.currentVersion = Objects.requireNonNull(currentVersion, "currentVersion");
        this.releaseCertificate = Objects.requireNonNull(releaseCertificate, "releaseCertificate");
        this.directory = Objects.requireNonNull(directory, "directory");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** Ob diese App sich selbst aktualisieren kann. */
    public boolean canSelfUpdate() {
        return inspector.installed().map(app -> app.signers().contains(releaseCertificate)).orElse(false);
    }

    @NonNull
    public String currentVersion() {
        return currentVersion;
    }

    /** Die neuere Version, die die letzte Suche gefunden hat. */
    @NonNull
    public Optional<AppRelease> found() {
        return Optional.ofNullable(found);
    }

    /** Fragt GitHub; leer, wenn die installierte Version die neueste ist. Blockiert. */
    @NonNull
    public Optional<AppRelease> search() throws UpdateException {
        settings.setLastUpdateCheckMillis(clock.getAsLong());
        final Optional<AppRelease> latest;
        try {
            latest = releases.latest();
        } catch (final GithubReleases.RateLimitedException limited) {
            throw new UpdateException(UpdateException.Kind.RATE_LIMITED, limited.getMessage(), limited);
        } catch (final IOException failure) {
            throw new UpdateException(UpdateException.Kind.NETWORK, "GitHub could not be asked", failure);
        }
        final Optional<AppVersion> current = AppVersion.parse(currentVersion);
        final Optional<AppRelease> newer = latest
                .filter(release -> current.map(version -> release.version().compareTo(version) > 0).orElse(false));
        found = newer.orElse(null);
        return newer;
    }

    /**
     * Die Suche beim Start der App: höchstens einmal am Tag, nur wenn eingeschaltet, und ohne Meldung, wenn sie scheitert.
     * Blockiert.
     */
    @NonNull
    public Optional<AppRelease> searchOnStart() {
        if (!settings.checkForUpdates() || !canSelfUpdate()
                || clock.getAsLong() - settings.lastUpdateCheckMillis() < START_CHECK_INTERVAL_MS) {
            return Optional.empty();
        }
        try {
            return search();
        } catch (final UpdateException quiet) {
            return Optional.empty();
        }
    }

    /**
     * Lädt die APK und prüft sie: Größe, Prüfsumme, Paketname, höhere Version und Signatur. Was nicht passt, wird gelöscht.
     * Blockiert.
     *
     * @return die geprüfte Datei
     */
    @NonNull
    public File download(
            @NonNull final AppRelease release,
            @NonNull final IntConsumer percent,
            @NonNull final BooleanSupplier cancelled
    ) throws UpdateException {
        final File target = new File(directory, "GitMax-" + release.version() + ".apk");
        clearDirectory();
        download.fetch(release.apkUrl(), target, release.sizeBytes(), release.sha256(), percent, cancelled);
        if (!fits(target)) {
            target.delete();
            throw new UpdateException(UpdateException.Kind.UNSUITABLE, "The file is not a newer GitMax signed with the release key",
                    null);
        }
        return target;
    }

    /** Es liegt höchstens eine APK im Zwischenspeicher. */
    private void clearDirectory() throws UpdateException {
        if (!directory.isDirectory() && !directory.mkdirs()) {
            throw new UpdateException(UpdateException.Kind.DAMAGED, "No folder for the download", null);
        }
        final File[] old = directory.listFiles();
        if (old != null) {
            for (final File file : old) {
                file.delete();
            }
        }
    }

    private boolean fits(
            final File file
    ) {
        final Optional<ApkInspector.Apk> app = inspector.installed();
        final Optional<ApkInspector.Apk> candidate = inspector.read(file);
        return app.isPresent() && candidate.isPresent()
                && candidate.get().name().equals(app.get().name())
                && candidate.get().versionCode() > app.get().versionCode()
                && candidate.get().signers().contains(releaseCertificate);
    }
}
