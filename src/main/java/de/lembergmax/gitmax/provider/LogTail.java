package de.lembergmax.gitmax.provider;

import androidx.annotation.NonNull;

import java.util.Objects;

/**
 * Das Ende eines Job-Protokolls, wie der Server es liefert (UTF-8, noch mit Steuerzeichen).
 *
 * @param bytes höchstens die letzten {@link CiClient#LOG_BYTES} Bytes
 * @param cut   davor fehlt etwas
 */
public record LogTail(
        @NonNull byte[] bytes,
        boolean cut
) {

    public LogTail {
        Objects.requireNonNull(bytes, "bytes");
    }
}
