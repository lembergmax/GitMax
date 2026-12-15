package de.lembergmax.gitmax.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import de.lembergmax.gitmax.domain.IgnoreRules.Choice;
import de.lembergmax.gitmax.domain.IgnoreRules.Scope;

import org.junit.Test;

import java.util.List;

/** Prüft die Vorschläge und das Anhängen an eine {@code .gitignore}. */
public final class IgnoreRulesTest {

    @Test
    public void aFileInTheRootOffersTheFileAndItsExtension() {
        assertEquals(List.of(
                new Choice(Scope.FILE, "/debug.log", "debug.log"),
                new Choice(Scope.EXTENSION, "*.log", "*.log")),
                IgnoreRules.choices("debug.log"));
    }

    @Test
    public void aFileInAFolderAlsoOffersTheFolder() {
        assertEquals(List.of(
                new Choice(Scope.FILE, "/build/out/app.apk", "build/out/app.apk"),
                new Choice(Scope.FOLDER, "/build/out/", "build/out/"),
                new Choice(Scope.EXTENSION, "*.apk", "*.apk")),
                IgnoreRules.choices("build/out/app.apk"));
    }

    @Test
    public void onlyTheLastExtensionCounts() {
        assertEquals(new Choice(Scope.EXTENSION, "*.gz", "*.gz"), IgnoreRules.choices("a/b.tar.gz").get(2));
    }

    @Test
    public void aNameWithoutExtensionOffersNoExtension() {
        assertEquals(List.of(new Choice(Scope.FILE, "/Makefile", "Makefile")), IgnoreRules.choices("Makefile"));
    }

    @Test
    public void aDotFileOrANameEndingInADotHasNoExtension() {
        assertEquals(1, IgnoreRules.choices(".env").size());
        assertEquals(1, IgnoreRules.choices("ende.").size());
    }

    @Test
    public void specialCharactersAreEscaped() {
        assertEquals("/\\#notiz.txt", IgnoreRules.choices("#notiz.txt").get(0).pattern());
        assertEquals("/\\!wichtig.txt", IgnoreRules.choices("!wichtig.txt").get(0).pattern());
        assertEquals("/a\\*b\\?c\\[d\\\\e.txt", IgnoreRules.choices("a*b?c[d\\e.txt").get(0).pattern());
        assertEquals("/name\\ ", IgnoreRules.choices("name ").get(0).pattern());
        assertEquals("/ordner\\*/", IgnoreRules.choices("ordner*/datei").get(1).pattern());
    }

    @Test
    public void aSpaceInTheMiddleOrAtTheStartStaysAsItIs() {
        assertEquals("/ein name.txt", IgnoreRules.choices("ein name.txt").get(0).pattern());
        assertEquals("/ name.txt", IgnoreRules.choices(" name.txt").get(0).pattern());
    }

    @Test
    public void appendingToAnEmptyFileWritesTheLine() {
        assertEquals("/a.txt\n", IgnoreRules.append("", "/a.txt"));
    }

    @Test
    public void appendingKeepsTheExistingLinesAndAddsAMissingFinalNewline() {
        assertEquals("*.log\n/a.txt\n", IgnoreRules.append("*.log", "/a.txt"));
        assertEquals("*.log\n/a.txt\n", IgnoreRules.append("*.log\n", "/a.txt"));
    }

    @Test
    public void appendingKeepsTheLineEndingsOfTheFile() {
        assertEquals("*.log\r\n/a.txt\r\n", IgnoreRules.append("*.log\r\n", "/a.txt"));
        assertEquals("a\r\nb\r\n/p\r\n", IgnoreRules.append("a\r\nb", "/p"));
    }

    @Test
    public void aPatternThatIsAlreadyThereIsNotAddedAgain() {
        assertEquals("/a.txt\n*.log\n", IgnoreRules.append("/a.txt\n*.log\n", "/a.txt"));
        assertEquals("/a.txt\r\n", IgnoreRules.append("/a.txt\r\n", "/a.txt"));
    }

    @Test
    public void aLongerLineIsNotTakenForTheSamePattern() {
        assertEquals("/a.txt.bak\n/a.txt\n", IgnoreRules.append("/a.txt.bak\n", "/a.txt"));
    }

    @Test
    public void missingArgumentsAreRejected() {
        assertThrows(NullPointerException.class, () -> IgnoreRules.choices(null));
        assertThrows(NullPointerException.class, () -> IgnoreRules.append(null, "x"));
        assertThrows(NullPointerException.class, () -> IgnoreRules.append("x", null));
    }
}
