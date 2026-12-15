package de.lembergmax.gitmax.domain;

import static org.junit.Assert.assertEquals;

import de.lembergmax.gitmax.domain.model.AccountEndpoint;
import de.lembergmax.gitmax.domain.model.ProviderType;

import org.junit.Test;

import java.util.List;

/** Prüft die Adressen der Webseiten bei GitHub, GitLab und selbst gehosteten Servern. */
public final class WebLinksTest {

    private static RemoteUrl url(
            final String text
    ) {
        return RemoteUrl.parse(text).orElseThrow();
    }

    @Test
    public void theRepoPageHasNoGitSuffix() {
        assertEquals("https://github.com/max/alpha", WebLinks.repo(url("https://github.com/max/alpha.git"), true));
        assertEquals("https://github.com/max/alpha", WebLinks.repo(url("git@github.com:max/alpha.git"), true));
    }

    @Test
    public void aServerWithoutHttpsGetsAnHttpPageAndKeepsItsPort() {
        assertEquals("http://git.example.invalid:8080/team/proj", WebLinks.repo(url("http://git.example.invalid:8080/team/proj.git"), false));
    }

    @Test
    public void aSshPortIsNotCarriedOverToTheWebPage() {
        assertEquals("https://git.example.invalid/team/proj", WebLinks.repo(url("ssh://git@git.example.invalid:2222/team/proj.git"), true));
    }

    @Test
    public void aGitHubCommitPageHasNoDashSegment() {
        assertEquals("https://github.com/max/alpha/commit/abc123",
                WebLinks.commit("https://github.com/max/alpha", ProviderType.GITHUB, "abc123"));
    }

    @Test
    public void aGitLabCommitPageLiesBehindTheDashSegment() {
        assertEquals("https://gitlab.com/max/alpha/-/commit/abc123",
                WebLinks.commit("https://gitlab.com/max/alpha", ProviderType.GITLAB, "abc123"));
    }

    @Test
    public void aFilePageEncodesEverySegmentAndDropsEmptyOnes() {
        assertEquals("https://github.com/max/alpha/blob/feature%2Fx/src/mit%20leerzeichen/%C3%A4.txt",
                WebLinks.file("https://github.com/max/alpha", ProviderType.GITHUB, "feature/x", "src//mit leerzeichen/ä.txt"));
        assertEquals("https://gitlab.com/max/alpha/-/blob/main/a.txt",
                WebLinks.file("https://gitlab.com/max/alpha", ProviderType.GITLAB, "main", "a.txt"));
    }

    @Test
    public void theAccountOfTheHostDecidesTheProvider() {
        final List<AccountEndpoint> accounts = List.of(
                new AccountEndpoint(ProviderType.GITLAB, "git.firma.invalid:8443", "https://git.firma.invalid:8443/api/v4"));

        assertEquals(ProviderType.GITLAB, WebLinks.providerFor(url("https://GIT.firma.invalid/team/proj.git"), accounts));
    }

    @Test
    public void withoutAnAccountTheHostNameGuessesTheProvider() {
        assertEquals(ProviderType.GITLAB, WebLinks.providerFor(url("https://gitlab.pidev.example/a/b.git"), List.of()));
        assertEquals(ProviderType.GITHUB, WebLinks.providerFor(url("https://code.example/a/b.git"), List.of()));
    }
}
