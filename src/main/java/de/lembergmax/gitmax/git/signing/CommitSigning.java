package de.lembergmax.gitmax.git.signing;

import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.VisibleForTesting;

import de.lembergmax.gitmax.domain.GitFailureException;
import de.lembergmax.gitmax.domain.SigningFailedException;
import de.lembergmax.gitmax.domain.model.GitFailureKind;

import org.eclipse.jgit.lib.GpgConfig;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.lib.Signers;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.Optional;

/**
 * Das Signieren von Commits, für den ganzen Prozess (wie JGits Verzeichnis der Signierer selbst).
 *
 * <p>Jeder Vorgang, der Commits anlegen kann, läuft in {@link #begin}: Der Schlüssel wird vorher geladen und probeweise
 * benutzt. Fehlt er oder taugt er nicht, scheitert der Vorgang, bevor sich im Repo etwas ändert, statt einen Merge oder Rebase
 * mitten drin stehen zu lassen. Bis zum Ende gilt genau dieser Schlüssel, auch wenn er währenddessen gelöscht wird. Ein
 * Vorgang ohne {@code begin} signiert trotzdem (oder scheitert), er prüft nur nicht vorab.</p>
 *
 * <p>Stashes (auch der automatische beim Aktualisieren) und die Sicherung beim Verwerfen bleiben unsigniert: Sie liegen nur auf
 * dem Gerät und werden nie gepusht, JGit legt sie ohne Signierer an, und ein fehlender Schlüssel darf das Wegstellen und
 * Zurückholen lokaler Änderungen nicht blockieren.</p>
 */
public final class CommitSigning {

    private static final String LOG_TAG = "GitMax";
    private static final byte[] PROBE = "gitmax signing probe".getBytes(StandardCharsets.US_ASCII);
    private static final SigningKeys OFF = new SigningKeys() {
        @Override
        public boolean enabled() {
            return false;
        }

        @NonNull
        @Override
        public SigningKey load() throws SigningFailedException {
            throw new SigningFailedException("Commit signing is turned off", null);
        }
    };
    private static final AppCommitSigner SIGNER = new AppCommitSigner();

    /** Der Schlüssel des laufenden Vorgangs dieses Threads; leer heißt „nicht signieren“, {@code null} „kein Vorgang“. */
    private static final ThreadLocal<Optional<SigningKey>> BOUND = new ThreadLocal<>();
    private static volatile SigningKeys installed = OFF;

    private CommitSigning() {
    }

    /** Ein laufender Vorgang; {@code close} stellt die Repo-Konfiguration wieder her. */
    public static final class Session implements AutoCloseable {

        private final SigningConfig config;

        private Session(
                final SigningConfig config
        ) {
            this.config = config;
        }

        @Override
        public void close() {
            BOUND.remove();
            try {
                config.restore();
            } catch (final IOException failure) {
                // Der Vorgang ist schon geschehen; ein ersetzter Wert, der stehen bleibt, ändert in der App nichts.
                Log.w(LOG_TAG, "Signing settings of the repo could not be restored", failure);
            }
        }
    }

    /** Macht den Signierer der App zum einzigen von JGit, für jedes Format. Beliebig oft aufrufbar. */
    public static void register() {
        for (final GpgConfig.GpgFormat format : GpgConfig.GpgFormat.values()) {
            Signers.set(format, SIGNER);
        }
    }

    /** Von hier an gilt, was {@code keys} sagt. */
    public static void install(
            @NonNull final SigningKeys keys
    ) {
        installed = Objects.requireNonNull(keys, "keys");
        register();
    }

    /** Schaltet das Signieren wieder ab; der Zustand gilt für den ganzen Prozess, Tests räumen damit auf. */
    @VisibleForTesting
    public static void uninstall() {
        installed = OFF;
    }

    static boolean enabled() {
        return installed.enabled();
    }

    /** Der Schlüssel für den Commit, den JGit gerade anlegt; leer, wenn nicht signiert wird. */
    @NonNull
    static Optional<SigningKey> currentKey() throws SigningFailedException {
        final Optional<SigningKey> bound = BOUND.get();
        if (bound != null) {
            return bound;
        }
        return installed.enabled() ? Optional.of(installed.load()) : Optional.empty();
    }

    /** Prüft ohne Repo, ob sich signieren lässt; ohne eingeschaltetes Signieren immer in Ordnung. */
    public static void requireUsableKey() throws GitFailureException {
        usableKey();
    }

    /**
     * Beginnt einen Vorgang, der Commits anlegen kann. Gehört in ein {@code try}-mit-Ressourcen um alle JGit-Aufrufe;
     * Vorgänge werden nicht ineinander begonnen.
     *
     * @throws GitFailureException {@code SIGNING_FAILED}, wenn signiert werden soll und nicht kann; im Repo ist dann nichts geschehen
     */
    @NonNull
    public static Session begin(
            @NonNull final Repository repository
    ) throws GitFailureException, IOException {
        final Optional<SigningKey> key = usableKey();
        final SigningConfig config = SigningConfig.neutralize(repository.getConfig(), key.isPresent());
        BOUND.set(key);
        return new Session(config);
    }

    /**
     * Für Vorgänge, die keine Commits anlegen, bei denen JGit die Signier-Einstellungen aber liest (Tags): entschärft nur
     * unlesbare Werte und verlangt keinen Schlüssel.
     */
    @NonNull
    public static Session tolerate(
            @NonNull final Repository repository
    ) throws IOException {
        return new Session(SigningConfig.neutralize(repository.getConfig(), false));
    }

    /** {@code true}, wenn {@code failure} darauf beruht, dass nicht signiert werden konnte. */
    public static boolean causedBySigning(
            @NonNull final Throwable failure
    ) {
        Throwable current = failure;
        while (current != null) {
            if (current instanceof SigningFailedException) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private static Optional<SigningKey> usableKey() throws GitFailureException {
        final SigningKeys keys = installed;
        if (!keys.enabled()) {
            return Optional.empty();
        }
        try {
            final SigningKey key = keys.load();
            key.sign(PROBE);
            return Optional.of(key);
        } catch (final SigningFailedException failure) {
            throw new GitFailureException(GitFailureKind.SIGNING_FAILED, failure.getMessage(), failure);
        }
    }
}
