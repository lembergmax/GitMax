package de.lembergmax.gitmax.provider;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * Liest aus der Antwort auf einen abgelehnten schreibenden Zugriff, warum er scheiterte. Die Anbieter nennen den Grund teils nur
 * in ihrem Meldungstext; danach richtet sich die Einordnung.
 */
final class ForgeRefusals {

    private static final int MAX_DETAIL = 300;
    /** So viel des Antworttextes wird höchstens durchsucht. */
    private static final int MAX_BODY = 20_000;

    private ForgeRefusals() {
    }

    /**
     * Wirft die {@link ProviderException}, wenn nicht der Zugriff selbst abgelehnt wurde (Token, Limit, Serverfehler,
     * Weiterleitung), sonst kommt die Ablehnung zurück.
     *
     * @param classify ordnet den Status und den kleingeschriebenen Meldungstext ein
     */
    @NonNull
    static ForgeRefusedException of(
            @NonNull final Http.Response response,
            @NonNull final String context,
            @NonNull final String token,
            @NonNull final Classifier classify
    ) throws ProviderException {
        final ProviderException general = ProviderErrors.fromResponse(response, context, token);
        final String detail = detail(response.body(), token);
        switch (general.kind()) {
            case FORBIDDEN:
                // Ein gesperrtes Gespräch ist keine Frage der Rechte des Tokens.
                return refused(detail.toLowerCase(Locale.ROOT).contains("locked")
                        ? ForgeRefusedException.Reason.REJECTED : ForgeRefusedException.Reason.NO_PERMISSION, context, detail);
            case NOT_FOUND:
                return refused(ForgeRefusedException.Reason.NO_PERMISSION, context, detail);
            case MALFORMED:
                if (response.status() < 400) {
                    throw general;
                }
                return refused(classify.reason(response.status(), detail.toLowerCase(Locale.ROOT)), context, detail);
            default:
                throw general;
        }
    }

    /** Ordnet einen abgelehnten Zugriff ein. */
    @FunctionalInterface
    interface Classifier {

        @NonNull
        ForgeRefusedException.Reason reason(
                int status,
                @NonNull String message
        );
    }

    private static ForgeRefusedException refused(
            final ForgeRefusedException.Reason reason,
            final String context,
            final String detail
    ) {
        return new ForgeRefusedException(reason, context, detail);
    }

    /**
     * Die Meldungstexte der Antwort in einer Zeile: GitHub nennt {@code message} und {@code errors}, GitLab {@code message} (Text,
     * Liste oder Objekt) oder {@code error}. Ohne Token und auf {@value #MAX_DETAIL} Zeichen gekürzt.
     */
    @NonNull
    static String detail(
            @NonNull final String body,
            @NonNull final String token
    ) {
        final List<String> found = new ArrayList<>();
        try {
            final Object parsed = new JSONTokener(body.length() > MAX_BODY ? body.substring(0, MAX_BODY) : body).nextValue();
            if (parsed instanceof JSONObject object) {
                for (final String key : new String[]{"message", "errors", "error", "error_description"}) {
                    collect(object.opt(key), found);
                }
            }
        } catch (final JSONException notJson) {
            return "";
        }
        final String joined = ProviderErrors.redact(String.join(" ", found), token).replaceAll("\\s+", " ").trim();
        return joined.length() > MAX_DETAIL ? joined.substring(0, MAX_DETAIL) + "…" : joined;
    }

    private static void collect(
            @Nullable final Object value,
            final List<String> into
    ) {
        if (value instanceof String text) {
            into.add(text);
        } else if (value instanceof JSONArray array) {
            for (int index = 0; index < array.length(); index += 1) {
                collect(array.opt(index), into);
            }
        } else if (value instanceof JSONObject object) {
            // GitHub: {"resource":…,"field":"head","code":"invalid"}; GitLab: {"validate_branches":["…"]}
            if (object.has("message")) {
                collect(object.opt("message"), into);
            } else if (object.has("field")) {
                into.add(object.optString("field") + " " + object.optString("code"));
            } else {
                for (final Iterator<String> keys = object.keys(); keys.hasNext(); ) {
                    collect(object.opt(keys.next()), into);
                }
            }
        }
    }
}
