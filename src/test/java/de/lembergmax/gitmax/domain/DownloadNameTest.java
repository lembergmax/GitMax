package de.lembergmax.gitmax.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.StandardCharsets;

/** Prüft, dass ein Dateiname aus dem Netz weder aus dem Ordner herausführt noch etwas vortäuscht. */
public final class DownloadNameTest {

    @Test
    public void ordinaryNamesStayAsTheyAre() {
        assertEquals("GitMax-0.6.0.apk", DownloadName.clean("GitMax-0.6.0.apk"));
        assertEquals("Übersicht 2 (neu).tar.gz", DownloadName.clean("Übersicht 2 (neu).tar.gz"));
        assertEquals("app 🚀.zip", DownloadName.clean("app 🚀.zip"));
    }

    @Test
    public void onlyTheLastPartOfAPathIsKept() {
        assertEquals("passwd", DownloadName.clean("../../etc/passwd"));
        assertEquals("app.apk", DownloadName.clean("C:\\temp\\app.apk"));
        assertEquals("download", DownloadName.clean("releases/"));
        assertEquals("download", DownloadName.clean("a/.."));
    }

    @Test
    public void forbiddenCharactersAreReplaced() {
        assertEquals("a_b_c_d_e_f_g_h.apk", DownloadName.clean("a:b?c*d\"e<f>g|h.apk"));
    }

    @Test
    public void invisibleCharactersDisappear() {
        // Mit dem Rechts-nach-links-Umschalter sähe die APK wie ein Bild aus.
        assertEquals("bildgpj.apk", DownloadName.clean("bild\u202Egpj.apk"));
        assertEquals("ab.apk", DownloadName.clean("a\u0000\n\u2028\u2029b.apk\t"));
        assertEquals("ab", DownloadName.visible("a\u200Fb"));
    }

    @Test
    public void namesAreNeverHiddenAndNeverEmpty() {
        assertEquals("bashrc", DownloadName.clean(".bashrc"));
        assertEquals("app.apk", DownloadName.clean(" ..app.apk.. "));
        assertEquals("download", DownloadName.clean(""));
        assertEquals("download", DownloadName.clean("..."));
        assertEquals("download", DownloadName.clean("\u202E"));
    }

    @Test
    public void longNamesAreShortenedBeforeTheExtension() {
        final String shortened = DownloadName.clean("ä".repeat(300) + ".apk");

        assertTrue(shortened.getBytes(StandardCharsets.UTF_8).length <= 200);
        assertTrue(shortened.endsWith("ä.apk"));
        assertEquals("a".repeat(200), DownloadName.clean("a".repeat(400)));
        // Eine „Endung“ von der Länge eines Satzes ist keine.
        assertEquals(200, DownloadName.clean("a." + "b".repeat(400)).length());
        // Zeichen aus zwei Code-Einheiten werden nicht zerschnitten.
        assertEquals("🚀".repeat(49) + ".apk", DownloadName.clean("🚀".repeat(100) + ".apk"));
    }
}
