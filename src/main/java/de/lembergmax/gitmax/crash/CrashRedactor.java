package de.lembergmax.gitmax.crash;

import androidx.annotation.NonNull;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Schwärzt Zugangsdaten in einem Text, bevor er gespeichert wird: Anmeldedaten in Adressen, Token von GitHub und GitLab,
 * Kopfzeilen mit Zugangsdaten und private Schlüssel.
 *
 * <p>Erkannt wird nur, was eine erkennbare Form hat. Ein Kennwort, das frei in einer Meldung steht, bliebe stehen; deshalb
 * steht beim Protokoll der Hinweis, es vor dem Weitergeben zu lesen. Im Zweifel wird lieber zu viel geschwärzt.</p>
 */
final class CrashRedactor {

    private static final String MASK = "***";

    /** Ein privater Schlüssel bis zu seiner Schlusszeile; fehlt sie (gekürzte Meldung), bis zum Ende des Texts. */
    private static final Pattern PRIVATE_KEY = Pattern.compile(
            "-{4,5} ?BEGIN [A-Z0-9 ]{0,40}PRIVATE KEY(?: BLOCK)? ?-{4,5}.*?"
                    + "(?:-{4,5} ?END [A-Z0-9 ]{0,40}PRIVATE KEY(?: BLOCK)? ?-{4,5}|\\z)",
            Pattern.DOTALL);

    /** Kopfzeilen mit Zugangsdaten, auch als JSON-Feld: Der Rest der Zeile wird geschwärzt. */
    private static final Pattern CREDENTIAL_HEADER = Pattern.compile(
            "((?:authorization|private-token)[\"']?[ \\t]*[=:][ \\t]*)[^\\r\\n]+",
            Pattern.CASE_INSENSITIVE);

    /** {@code schema://name:kennwort@host} und {@code schema://token@host}: alles zwischen {@code ://} und dem {@code @}. */
    private static final Pattern URL_USER_INFO = Pattern.compile("(://)[^/\\s\"?#]+@");

    /** Dasselbe für ein Kennwort mit unkodiertem {@code / ? #}; {@code host:8080/pfad} ist ein Port und zählt nicht. */
    private static final Pattern URL_UNENCODED_PASSWORD = Pattern.compile(
            "(://)[^/\\s\":@?#]*:(?!\\d{1,5}[/?#])[^\\s\"@]+@");

    /** Token von GitHub (nach Präfix) und GitLab; GitLab-Token dürfen Punkte enthalten. */
    private static final Pattern PROVIDER_TOKEN = Pattern.compile(
            "(gh[pousr]_|github_pat_)[A-Za-z0-9_]+|(gl(?:pat|oas|dt|rt|cbt|ptt|soat)-)[A-Za-z0-9_.-]+");

    /** Zugangsdaten als Parameter einer Adresse, auch die Signatur signierter Download-Adressen (Git LFS). */
    private static final Pattern SECRET_PARAMETER = Pattern.compile(
            "([?&](?:access_token|private_token|token|password|client_secret|sig|signature"
                    + "|x-amz-signature|x-amz-credential|x-amz-security-token)=)[^&\\s\"']+",
            Pattern.CASE_INSENSITIVE);

    private CrashRedactor() {
    }

    /** Der Text mit geschwärzten Zugangsdaten. Zweimal angewendet ändert sich nichts mehr. */
    @NonNull
    static String redact(
            @NonNull final String text
    ) {
        Objects.requireNonNull(text, "text");
        String result = PRIVATE_KEY.matcher(text).replaceAll(MASK + " private key " + MASK);
        result = CREDENTIAL_HEADER.matcher(result).replaceAll("$1" + MASK);
        result = URL_USER_INFO.matcher(result).replaceAll("$1" + MASK + "@");
        result = URL_UNENCODED_PASSWORD.matcher(result).replaceAll("$1" + MASK + "@");
        result = PROVIDER_TOKEN.matcher(result).replaceAll("$1$2" + MASK);
        return SECRET_PARAMETER.matcher(result).replaceAll("$1" + MASK);
    }
}
