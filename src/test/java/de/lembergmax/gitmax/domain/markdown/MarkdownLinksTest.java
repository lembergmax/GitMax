package de.lembergmax.gitmax.domain.markdown;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.List;
import java.util.Optional;

/** Prüft, wohin ein Link eines fremden Dokuments führen darf. */
public final class MarkdownLinksTest {

    private static Optional<MarkdownLink> resolve(
            final String destination
    ) {
        return MarkdownLinks.resolve(destination, "docs/guide/README.md");
    }

    private static Optional<MarkdownLink> web(
            final String address
    ) {
        return Optional.of(new MarkdownLink.Web(address));
    }

    private static Optional<MarkdownLink> file(
            final String path
    ) {
        return Optional.of(new MarkdownLink.RepoFile(path));
    }

    @Test
    public void webAddressesStayAsTheyAre() {
        assertEquals(web("https://example.invalid/a/b?c=d#e"), resolve("https://example.invalid/a/b?c=d#e"));
        assertEquals(web("HTTP://example.invalid:8080/"), resolve("  HTTP://example.invalid:8080/  "));
        assertEquals(web("https://example.invalid/%20x"), resolve("https://example.invalid/%20x"));
    }

    @Test
    public void charactersThatDeceiveTheReaderAreEncoded() {
        // Richtungsumkehr und ein kyrillisches „a“ im Host.
        assertEquals(web("https://example.invalid/%E2%80%AEfdp.exe"), resolve("https://example.invalid/\u202Efdp.exe"));
        assertEquals(web("https://%D0%B0pple.invalid/"), resolve("https://\u0430pple.invalid/"));
        // Browser läsen „\“ wie „/“.
        assertEquals(web("https://example.invalid/a%5Cb"), resolve("https://example.invalid/a\\b"));
        assertEquals(web("https://example.invalid/a%20b"), resolve("https://example.invalid/a b"));
    }

    @Test
    public void addressesWithAUserPartOrWithoutHostAreNotOpened() {
        for (final String destination : List.of("https://github.com@other.invalid/x", "https://user:secret@other.invalid",
                "https://", "https:///path", "http://?q=1", "https://example.invalid\\@other.invalid")) {
            assertEquals(destination, Optional.empty(), resolve(destination));
        }
    }

    @Test
    public void otherSchemesAreNoLinks() {
        for (final String destination : List.of("javascript:alert(1)", "JavaScript:alert(1)", "file:///etc/hosts",
                "intent://scan#Intent;end", "content://media/1", "mailto:someone@example.invalid", "ssh://host/repo",
                "data:text/html,x", "//other.invalid/x", "http:relative")) {
            assertEquals(destination, Optional.empty(), resolve(destination));
        }
    }

    @Test
    public void controlCharactersAndEndlessAddressesAreNoLinks() {
        assertEquals(Optional.empty(), resolve("https://example.invalid/a\nb"));
        assertEquals(Optional.empty(), resolve("file%0Aname.md"));
        assertEquals(Optional.empty(), resolve("https://example.invalid/" + "a".repeat(5_000)));
        assertEquals(Optional.empty(), resolve("   "));
    }

    @Test
    public void relativeTargetsStartAtTheFolderOfTheDocument() {
        assertEquals(file("docs/guide/setup.md"), resolve("setup.md"));
        assertEquals(file("docs/guide/setup.md"), resolve("./setup.md"));
        assertEquals(file("docs/guide/img/a.png"), resolve("img//a.png"));
        assertEquals(file("docs/api.md"), resolve("../api.md"));
        assertEquals(file("LICENSE"), resolve("../../LICENSE"));
        assertEquals(file("CHANGES.md"), resolve("/CHANGES.md"));
        assertEquals(file("docs/guide/setup.md"), resolve("setup.md#install"));
        assertEquals(file("docs/guide/setup.md"), resolve("setup.md?plain=1#L4"));
        assertEquals(file("top.md"), MarkdownLinks.resolve("top.md", "README.md"));
    }

    @Test
    public void encodedNamesAreDecoded() {
        assertEquals(file("docs/guide/My File+1.md"), resolve("My%20File+1.md"));
        assertEquals(file("docs/guide/Über.md"), resolve("%C3%9Cber.md"));
        assertEquals(file("docs/guide/100%.md"), resolve("100%.md"));
    }

    @Test
    public void nothingLeadsOutOfTheRepoOrIntoGit() {
        for (final String destination : List.of("../../../etc/hosts", "/../x", "%2e%2e/%2e%2e/%2e%2e/x", "..%2F..%2F..%2Fx",
                "a/../../../../x", ".git/config", "../.GIT/config", "%2Egit/config", "..\\..\\x", "..%5C..%5Cx", "#top", "?x",
                "docs/..%2F..%2F..%2F..")) {
            assertEquals(destination, Optional.empty(), resolve(destination));
        }
    }
}
