package de.lembergmax.gitmax.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Optional;

public final class AppVersionTest {

    @Test
    public void tagsAndPlainNumbersAreRead() {
        assertEquals(Optional.of(new AppVersion(1, 2, 3)), AppVersion.parse("v1.2.3"));
        assertEquals(Optional.of(new AppVersion(1, 2, 3)), AppVersion.parse(" 1.2.3 "));
        assertEquals(Optional.of(new AppVersion(2, 0, 0)), AppVersion.parse("2"));
        assertEquals("0.2.0", AppVersion.parse("v0.2").orElseThrow().toString());
    }

    @Test
    public void anythingElseIsNoVersion() {
        assertFalse(AppVersion.parse(null).isPresent());
        assertFalse(AppVersion.parse("").isPresent());
        assertFalse(AppVersion.parse("nightly").isPresent());
        assertFalse(AppVersion.parse("v1.2.3-rc1").isPresent());
        assertFalse(AppVersion.parse("1.2.3.4").isPresent());
        assertFalse(AppVersion.parse("1234567.0.0").isPresent());
    }

    @Test
    public void versionsCompareNumberByNumber() {
        assertTrue(new AppVersion(0, 10, 0).compareTo(new AppVersion(0, 9, 9)) > 0);
        assertTrue(new AppVersion(1, 0, 0).compareTo(new AppVersion(0, 99, 99)) > 0);
        assertTrue(new AppVersion(1, 0, 1).compareTo(new AppVersion(1, 0, 2)) < 0);
        assertEquals(0, new AppVersion(1, 0, 0).compareTo(new AppVersion(1, 0, 0)));
    }
}
