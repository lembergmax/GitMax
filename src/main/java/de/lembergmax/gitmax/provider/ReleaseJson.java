package de.lembergmax.gitmax.provider;

import androidx.annotation.NonNull;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Gemeinsames beim Lesen der Releases von GitHub und GitLab. */
final class ReleaseJson {

    /** Eine Beschreibung von Hunderttausenden Zeichen legte die Anzeige lahm. */
    static final int MAX_NOTES = 20_000;

    private ReleaseJson() {
    }

    @NonNull
    static String notes(
            @NonNull final JSONObject release,
            @NonNull final String key
    ) {
        final String notes = Json.stringOr(release, key, "").replace("\r\n", "\n");
        return notes.length() <= MAX_NOTES ? notes : notes.substring(0, MAX_NOTES) + "…";
    }

    /** Die Objekte einer Liste; alles andere (auch eine fehlende Liste) wird übergangen. */
    @NonNull
    static List<JSONObject> objects(
            final JSONArray array
    ) {
        final List<JSONObject> objects = new ArrayList<>();
        for (int index = 0; array != null && index < array.length(); index += 1) {
            final JSONObject object = array.optJSONObject(index);
            if (object != null) {
                objects.add(object);
            }
        }
        return objects;
    }
}
