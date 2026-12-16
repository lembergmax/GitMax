package de.lembergmax.gitmax.provider;

import androidx.annotation.NonNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/** Gemeinsames für {@link GithubCi} und {@link GitlabCi}: Protokolle laden und Neustarts abschicken. */
final class CiRequests {

    private static final int TIMEOUT_MS = 60_000;

    /** Woran ein 403 zu erkennen ist, das nicht am Recht liegt, sondern daran, dass sich der Lauf nicht neu starten lässt. */
    private static final List<String> NOT_RESTARTABLE = List.of("already running", "retry", "retried", "month ago");

    private CiRequests() {
    }

    @NonNull
    static Optional<LogTail> log(
            @NonNull final String url,
            @NonNull final Map<String, String> headers,
            @NonNull final String token,
            @NonNull final String context,
            @NonNull final BooleanSupplier cancelled
    ) throws ProviderException {
        final Http.Tail tail;
        try {
            tail = Http.getTail(url, headers, CiClient.LOG_BYTES, CiClient.LOG_LIMIT, cancelled, TIMEOUT_MS);
        } catch (final IOException failure) {
            throw ProviderErrors.network(context, failure, token);
        }
        if (tail.tooLarge()) {
            return Optional.empty();
        }
        if (tail.isSuccess()) {
            return Optional.of(new LogTail(tail.bytes(), tail.cut()));
        }
        // Abgelaufene Protokolle meldet GitHub mit 410.
        if (tail.status() == 410) {
            throw new ProviderException(ProviderException.Kind.NOT_FOUND, context + ": the log has expired", null);
        }
        // Lehnt der Dateispeicher ab, sagt das nichts über den Token; er hat ihn nie gesehen.
        if (tail.foreign()) {
            throw new ProviderException(ProviderException.Kind.SERVER,
                    context + ": the log storage answered HTTP " + tail.status(), null);
        }
        throw ProviderErrors.fromResponse(new Http.Response(tail.status(),
                new String(tail.bytes(), StandardCharsets.UTF_8), tail.headers()), context, token);
    }

    /**
     * Schickt einen Neustart ab.
     *
     * @param readable ein lesender Zugriff, der mit einem gültigen Token gelingt
     */
    static void restart(
            @NonNull final String url,
            @NonNull final Map<String, String> headers,
            @NonNull final String token,
            @NonNull final String context,
            @NonNull final Probe readable
    ) throws ProviderException, ForgeRefusedException {
        final Http.Response response = ForgeRequests.write("POST", url, headers, "{}", token, context);
        if (response.isSuccess()) {
            return;
        }
        if (response.status() == 401) {
            // GitLab antwortet so auch, wenn nur das Recht fehlt. Gelingt das Lesen, ist der Token gültig; sonst wirft es.
            readable.read();
            throw new ForgeRefusedException(ForgeRefusedException.Reason.NO_PERMISSION, context,
                    ForgeRefusals.detail(response.body(), token));
        }
        final String detail = ForgeRefusals.detail(response.body(), token);
        final boolean limited = ProviderErrors.fromResponse(response, context, token).kind() == ProviderException.Kind.RATE_LIMITED;
        final String lower = detail.toLowerCase(Locale.ROOT);
        if (response.status() == 403 && !limited && NOT_RESTARTABLE.stream().anyMatch(lower::contains)) {
            throw new ForgeRefusedException(ForgeRefusedException.Reason.REJECTED, context, detail);
        }
        throw ForgeRefusals.of(response, context, token, (status, message) -> ForgeRefusedException.Reason.REJECTED);
    }

    /** Prüft mit einer lesenden Anfrage, ob der Token noch gilt. */
    @FunctionalInterface
    interface Probe {

        void read() throws ProviderException;
    }
}
