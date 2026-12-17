package de.lembergmax.gitmax.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import de.lembergmax.gitmax.domain.model.ProviderType;

import org.junit.Test;

import java.util.List;

/** Prüft, welche Adressen „Releases per Adresse“ annimmt: nur öffentliche Repos auf github.com und gitlab.com über HTTPS. */
public final class ReleaseAddressTest {

    @Test
    public void githubPagesMeanTheirRepo() {
        for (final String input : List.of(
                "https://github.com/max/app",
                "  https://github.com/max/app/  ",
                "https://github.com/max/app.git",
                "https://github.com/max/app/releases",
                "https://github.com/max/app/releases/tag/v1.0?x=1#top",
                "HTTPS://GitHub.com/max/app")) {
            assertEquals(input, new ReleaseAddress(ProviderType.GITHUB, "max/app"),
                    ReleaseAddress.parse(input).orElse(null));
        }
    }

    @Test
    public void gitlabKeepsSubgroupsAndCutsThePages() {
        assertEquals(new ReleaseAddress(ProviderType.GITLAB, "gruppe/unter/app"),
                ReleaseAddress.parse("https://gitlab.com/gruppe/unter/app/-/releases").orElse(null));
        assertEquals(new ReleaseAddress(ProviderType.GITLAB, "gruppe/app"),
                ReleaseAddress.parse("https://gitlab.com/gruppe/app.git").orElse(null));
    }

    @Test
    public void everythingElseIsRefused() {
        for (final String input : List.of(
                "",
                "max/app",
                "github.com/max/app",
                "http://github.com/max/app",
                "ssh://git@github.com/max/app",
                "git@github.com:max/app.git",
                "file:///etc/passwd",
                "https://github.com",
                "https://github.com/max",
                "https://github.com//app",
                "https://github.com/max//app",
                "https://github.com/../app",
                "https://github.com/max/..",
                "https://github.com/max/.git",
                "https://github.com/max/a%2Fb",
                "https://github.com/max/a b",
                "https://github.com:443/max/app",
                "https://user@github.com/max/app",
                "https://user:geheim@github.com/max/app",
                "https://github.com.evil.example/max/app",
                "https://evil.example/github.com/max/app",
                "https://www.github.com/max/app",
                "https://github.com./max/app",
                "https://gitlab.com/-/releases",
                "https://gitlab.com/gruppe/-/app",
                "Schau mal: https://github.com/max/app",
                "https:github.com/max/app")) {
            assertFalse(input, ReleaseAddress.parse(input).isPresent());
        }
        assertFalse(ReleaseAddress.parse(null).isPresent());
        assertFalse(ReleaseAddress.parse("https://github.com/max/" + "a".repeat(2048)).isPresent());
        assertFalse(ReleaseAddress.parse("https://gitlab.com/" + "g/".repeat(30) + "app").isPresent());
    }
}
