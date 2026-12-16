package de.lembergmax.gitmax.crash;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import org.junit.Test;

/** Prüft das Schwärzen: Alles, was wie ein Zugang aussieht, verschwindet; alles andere bleibt lesbar. */
public final class CrashRedactorTest {

    private static final String KEY_BEGIN = "-----BEGIN " + "OPENSSH PRIVATE KEY-----";
    private static final String KEY_END = "-----END " + "OPENSSH PRIVATE KEY-----";

    @Test
    public void credentialsInAddressesAreBlackedOut() {
        assertEquals("clone https://***@example.com/max/repo.git failed",
                CrashRedactor.redact("clone https://max:geheim@example.com/max/repo.git failed"));
        assertEquals("https://***@example.com/repo", CrashRedactor.redact("https://nur-ein-token@example.com/repo"));
        assertEquals("http://***@10.0.2.2:8080/repo", CrashRedactor.redact("http://max:1234@10.0.2.2:8080/repo"));
        assertEquals("ssh://***@example.com:22/repo", CrashRedactor.redact("ssh://git@example.com:22/repo"));
        assertEquals("https://***@example.com/repo", CrashRedactor.redact("https://max@web.de:geheim@example.com/repo"));
    }

    @Test
    public void passwordsWithCharactersThatShouldBeEncodedAreBlackedOutToo() {
        for (final String password : new String[] {"ge/heim", "ge?heim", "ge#heim", "ge'heim", "12ab/cd"}) {
            assertEquals(password, "https://***@example.com/repo",
                    CrashRedactor.redact("https://max:" + password + "@example.com/repo"));
        }
    }

    @Test
    public void addressesWithoutCredentialsStayAsTheyAre() {
        for (final String harmless : new String[] {
                "https://example.com/max/repo.git",
                "https://example.com:8443/api/v4/users/max@example.com",
                "http://10.0.2.2:8080/repo?ref=main@1",
                "git@github.com:max/repo.git",
                "mail an max@example.com",
        }) {
            assertEquals(harmless, CrashRedactor.redact(harmless));
        }
    }

    @Test
    public void tokensAreBlackedOutButTheirKindStaysVisible() {
        assertEquals("ghp_*** gho_*** ghs_*** ghu_*** ghr_***",
                CrashRedactor.redact("ghp_Fake1 gho_Fake2 ghs_Fake3 ghu_Fake4 ghr_Fake5"));
        assertEquals("token github_pat_*** rejected", CrashRedactor.redact("token github_pat_11FAKE_abc123 rejected"));
        assertEquals("glpat-***, gldt-***", CrashRedactor.redact("glpat-Fake-_x.01.abc, gldt-Fake2"));
        assertEquals("\"ghp_***\"", CrashRedactor.redact("\"ghp_Fake1\""));
    }

    @Test
    public void credentialHeadersAreBlackedOutToTheEndOfTheLine() {
        assertEquals("Authorization: ***\nnext line", CrashRedactor.redact("Authorization: Basic bWF4OmdlaGVpbQ==\nnext line"));
        assertEquals("authorization=***", CrashRedactor.redact("authorization=Bearer abc.def"));
        assertEquals("Proxy-Authorization: ***", CrashRedactor.redact("Proxy-Authorization: Basic abc"));
        assertEquals("PRIVATE-TOKEN: ***", CrashRedactor.redact("PRIVATE-TOKEN: abcdef"));
        assertFalse(CrashRedactor.redact("{\"header\":{\"Authorization\":\"RemoteAuth zz99\"}}").contains("zz99"));
    }

    @Test
    public void namesThatOnlyContainTheWordAreNotHeaders() {
        final String frame = "    at org.example.AuthorizationFilter.check(AuthorizationFilter.java:12)";

        assertEquals(frame, CrashRedactor.redact(frame));
    }

    @Test
    public void privateKeyBlocksDisappearEvenWhenCutOff() {
        assertEquals("key: *** private key *** done",
                CrashRedactor.redact("key: " + KEY_BEGIN + "\nAAAAfake\nBBBBfake\n" + KEY_END + " done"));
        assertEquals("*** private key ***", CrashRedactor.redact(KEY_BEGIN + "\nAAAAfake"));
        final String rsa = "-----BEGIN " + "RSA PRIVATE KEY-----\\nMIIfake\\n-----END " + "RSA PRIVATE KEY-----";
        assertEquals("*** private key ***", CrashRedactor.redact(rsa));
        final String pgp = "-----BEGIN " + "PGP PRIVATE KEY BLOCK-----\nfake\n-----END " + "PGP PRIVATE KEY BLOCK-----";
        assertEquals("*** private key ***", CrashRedactor.redact(pgp));
    }

    @Test
    public void secretParametersOfAddressesAreBlackedOut() {
        assertEquals("https://example.com/a?private_token=***&page=2",
                CrashRedactor.redact("https://example.com/a?private_token=abc123&page=2"));
        assertEquals("https://lfs.example.com/o?X-Amz-Expires=60&X-Amz-Signature=***",
                CrashRedactor.redact("https://lfs.example.com/o?X-Amz-Expires=60&X-Amz-Signature=fedcba"));
        assertEquals("/o?access_token=***", CrashRedactor.redact("/o?access_token=abc"));
    }

    @Test
    public void redactingTwiceChangesNothingMore() {
        final String once = CrashRedactor.redact("https://a:b@host ghp_Fake Authorization: token x\n"
                + KEY_BEGIN + "\nfake\n" + KEY_END);

        assertEquals(once, CrashRedactor.redact(once));
    }
}
