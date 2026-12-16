package de.lembergmax.gitmax.crash;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Android wertet reguläre Ausdrücke mit ICU aus, die JVM-Tests mit der Engine des JDK. Scheiterte ein Muster nur auf dem Gerät,
 * würde beim Absturz still nichts gespeichert; deshalb läuft das Schwärzen auch hier.
 */
@RunWith(AndroidJUnit4.class)
public final class CrashRedactorDeviceTest {

    private static final String SECRET = "s3cr3tVALUE";

    @Test
    public void everyKindOfCredentialIsMaskedOnAndroidToo() {
        final String text = String.join("\n",
                "-----BEGIN OPENSSH PRIVATE KEY-----",
                SECRET,
                "-----END OPENSSH PRIVATE KEY-----",
                "Authorization: Bearer " + SECRET,
                "https://max:" + SECRET + "@example.invalid/repo.git",
                "https://max:pa/ss" + SECRET + "@example.invalid/repo.git",
                "ghp_" + SECRET + " glpat-" + SECRET,
                "https://example.invalid/file?access_token=" + SECRET);

        final String redacted = CrashRedactor.redact(text);

        assertFalse(redacted, redacted.contains(SECRET));
        assertEquals(redacted, CrashRedactor.redact(redacted));
    }
}
