package de.lembergmax.gitmax.domain;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Comparator;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Eine Versionsnummer wie {@code 1.2.3}, auch mit führendem „v“ (Tag eines Releases).
 *
 * @param major erste Stelle
 * @param minor zweite Stelle
 * @param patch dritte Stelle
 */
public record AppVersion(
        int major,
        int minor,
        int patch
) implements Comparable<AppVersion> {

    // Höchstens sechs Ziffern je Stelle, damit jede in ein int passt. Zusätze wie „-rc1“ passen bewusst nicht.
    private static final Pattern NUMBERS = Pattern.compile("v?(\\d{1,6})(?:\\.(\\d{1,6}))?(?:\\.(\\d{1,6}))?");
    private static final Comparator<AppVersion> ORDER = Comparator.comparingInt(AppVersion::major)
            .thenComparingInt(AppVersion::minor)
            .thenComparingInt(AppVersion::patch);

    /** Leer, wenn der Text keine Versionsnummer ist. */
    @NonNull
    public static Optional<AppVersion> parse(
            @Nullable final String text
    ) {
        if (text == null) {
            return Optional.empty();
        }
        final Matcher matcher = NUMBERS.matcher(text.strip());
        if (!matcher.matches()) {
            return Optional.empty();
        }
        return Optional.of(new AppVersion(number(matcher.group(1)), number(matcher.group(2)), number(matcher.group(3))));
    }

    private static int number(
            @Nullable final String digits
    ) {
        return digits == null ? 0 : Integer.parseInt(digits);
    }

    @Override
    public int compareTo(
            @NonNull final AppVersion other
    ) {
        return ORDER.compare(this, other);
    }

    @NonNull
    @Override
    public String toString() {
        return major + "." + minor + "." + patch;
    }
}
