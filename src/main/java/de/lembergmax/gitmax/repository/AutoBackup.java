package de.lembergmax.gitmax.repository;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.model.SettingsBackup;
import de.lembergmax.gitmax.domain.model.SettingsSnapshot;
import de.lembergmax.gitmax.storage.AppSettings;
import de.lembergmax.gitmax.storage.BackupFormatException;
import de.lembergmax.gitmax.storage.KeyValueStore;
import de.lembergmax.gitmax.storage.SettingsBackupCodec;
import de.lembergmax.gitmax.storage.SettingsBackupFile;

import java.io.IOException;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Hält die Sicherung im öffentlichen Speicher aktuell. Die Datei einer früheren Installation wird nie einfach überschrieben:
 * Solange der Nutzer sich nicht entschieden hat, bleibt sie stehen ({@link #pendingRestore}); danach rückt sie beiseite.
 * Alle Aufrufe blockieren.
 */
public final class AutoBackup {

    private static final String KEY_INSTALL_ID = "backup.install_id";

    private final SettingsBackupFile file;
    private final SettingsTransfer transfer;
    private final AppSettings settings;
    private final KeyValueStore store;
    private final BooleanSupplier storageAccess;
    private final Supplier<String> idGenerator;
    private final LongSupplier clock;
    private boolean postponed;

    /**
     * @param storageAccess ob die App gerade auf den öffentlichen Speicher zugreifen darf
     */
    public AutoBackup(
            @NonNull final SettingsBackupFile file,
            @NonNull final SettingsTransfer transfer,
            @NonNull final AppSettings settings,
            @NonNull final KeyValueStore store,
            @NonNull final BooleanSupplier storageAccess,
            @NonNull final Supplier<String> idGenerator,
            @NonNull final LongSupplier clock
    ) {
        this.file = Objects.requireNonNull(file, "file");
        this.transfer = Objects.requireNonNull(transfer, "transfer");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.store = Objects.requireNonNull(store, "store");
        this.storageAccess = Objects.requireNonNull(storageAccess, "storageAccess");
        this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Schreibt den jetzigen Stand, wenn er sich geändert hat. Ein Stand ohne Arbeitsordner und Konto wird nie geschrieben:
     * Er ersetzte sonst eine brauchbare Sicherung durch nichts.
     *
     * @param language gewählte Sprache der App
     * @throws IOException wenn sich die Datei nicht schreiben lässt
     */
    public synchronized void save(
            @NonNull final String language
    ) throws IOException {
        if (!settings.autoBackup() || !storageAccess.getAsBoolean() || file.isInsideRepository()) {
            return;
        }
        final Optional<SettingsBackup> existing = readable();
        if (existing.isPresent() && !isOwn(existing.get())) {
            return;
        }
        final SettingsSnapshot current = transfer.collect(language);
        if (current.isBlank() || existing.map(backup -> matches(backup, current)).orElse(false)) {
            return;
        }
        if (existing.isEmpty() && file.exists()) {
            file.setAside();
        }
        file.write(new SettingsBackup(installId(), clock.getAsLong(), current));
    }

    /** Die Sicherung einer früheren Installation, über die noch nicht entschieden ist. */
    @NonNull
    public synchronized Optional<SettingsBackup> pendingRestore() {
        if (!storageAccess.getAsBoolean()) {
            return Optional.empty();
        }
        return readable().filter(backup -> !isOwn(backup));
    }

    /** Wie {@link #pendingRestore}, aber leer, solange die Frage auf den nächsten Start verschoben ist. */
    @NonNull
    public synchronized Optional<SettingsBackup> offer() {
        return postponed ? Optional.empty() : pendingRestore();
    }

    /** Der Nutzer hat die Frage weggewischt: In diesem Lauf der App wird nicht noch einmal gefragt. */
    public synchronized void postpone() {
        postponed = true;
    }

    /**
     * Die Entscheidung ist gefallen (eingespielt oder abgelehnt): Eine fremde Sicherung rückt beiseite, und ab jetzt wird
     * der eigene Stand gesichert.
     */
    public synchronized void takeOver(
            @NonNull final String language
    ) throws IOException {
        if (pendingRestore().isPresent()) {
            file.setAside();
        }
        save(language);
    }

    /** Wann diese Installation zuletzt gesichert hat; leer, wenn die Datei fehlt oder nicht von ihr ist. */
    @NonNull
    public synchronized OptionalLong lastSavedMillis() {
        if (!storageAccess.getAsBoolean()) {
            return OptionalLong.empty();
        }
        return readable()
                .filter(this::isOwn)
                .map(backup -> OptionalLong.of(backup.savedAtMillis()))
                .orElseGet(OptionalLong::empty);
    }

    private Optional<SettingsBackup> readable() {
        if (!file.exists()) {
            return Optional.empty();
        }
        try {
            return Optional.of(file.read());
        } catch (final IOException | BackupFormatException unreadable) {
            return Optional.empty();
        }
    }

    private boolean isOwn(
            final SettingsBackup backup
    ) {
        return backup.installId().equals(store.get(KEY_INSTALL_ID).orElse(null));
    }

    private static boolean matches(
            final SettingsBackup backup,
            final SettingsSnapshot current
    ) {
        return SettingsBackupCodec.fingerprint(backup.content()).equals(SettingsBackupCodec.fingerprint(current));
    }

    private String installId() {
        final Optional<String> known = store.get(KEY_INSTALL_ID);
        if (known.isPresent()) {
            return known.get();
        }
        final String created = idGenerator.get();
        store.put(KEY_INSTALL_ID, created);
        return created;
    }
}
