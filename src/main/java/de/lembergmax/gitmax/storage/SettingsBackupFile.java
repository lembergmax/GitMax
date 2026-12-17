package de.lembergmax.gitmax.storage;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.model.SettingsBackup;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Objects;

/**
 * Die automatische Sicherung in einem Ordner des öffentlichen Speichers, der das Deinstallieren der App übersteht.
 * Geschrieben wird atomar; eine verdrängte Sicherung bleibt unter {@link #PREVIOUS_NAME} liegen.
 */
public final class SettingsBackupFile {

    public static final String NAME = "gitmax-settings.json";
    /** So nennt die Oberfläche die automatische Sicherung; sie liegt im Ordner „Documents“ des Telefonspeichers. */
    public static final String LOCATION = "Documents/" + NAME;
    static final String PREVIOUS_NAME = "gitmax-settings.previous.json";
    /** Weit mehr, als Einstellungen je brauchen; größere Dateien werden nicht gelesen. */
    static final int MAX_BYTES = 1024 * 1024;

    private final File directory;
    private final JsonFileStore store;

    public SettingsBackupFile(
            @NonNull final File directory
    ) {
        this.directory = Objects.requireNonNull(directory, "directory");
        this.store = new JsonFileStore(directory);
    }

    public boolean exists() {
        return file().isFile();
    }

    /** Liest die Sicherung; eine zu große oder fremde Datei ist keine. */
    @NonNull
    public SettingsBackup read() throws IOException, BackupFormatException {
        try (InputStream input = Files.newInputStream(file().toPath())) {
            return SettingsBackupCodec.decode(readText(input));
        }
    }

    public void write(
            @NonNull final SettingsBackup backup
    ) throws IOException {
        store.write(NAME, SettingsBackupCodec.encode(backup));
    }

    /** Legt die vorhandene Datei beiseite, statt sie zu überschreiben. */
    public void setAside() throws IOException {
        Files.move(file().toPath(), new File(directory, PREVIOUS_NAME).toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    /** Liegt der Ordner in einem Git-Repo, landete die Datei sonst womöglich in einem Commit. */
    public boolean isInsideRepository() {
        for (File current = directory; current != null; current = current.getParentFile()) {
            if (new File(current, ".git").exists()) {
                return true;
            }
        }
        return false;
    }

    /** Liest eine Sicherung aus beliebiger Quelle als Text, höchstens {@link #MAX_BYTES} groß. */
    @NonNull
    public static String readText(
            @NonNull final InputStream input
    ) throws IOException {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        final byte[] buffer = new byte[8192];
        for (int count = input.read(buffer); count >= 0; count = input.read(buffer)) {
            bytes.write(buffer, 0, count);
            if (bytes.size() > MAX_BYTES) {
                throw new IOException("The settings file is larger than " + MAX_BYTES + " bytes");
            }
        }
        return new String(bytes.toByteArray(), StandardCharsets.UTF_8);
    }

    private File file() {
        return new File(directory, NAME);
    }
}
