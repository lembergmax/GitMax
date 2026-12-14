package de.lembergmax.gitmax.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class TokenInputTest {

    @Test
    public void invisibleCharactersFromACopiedPageAreRemovedEverywhere() {
        final String copied = " ghp_abc​def\nghi﻿ \t";

        assertEquals("ghp_abcdefghi", TokenInput.clean(copied));
        assertTrue(TokenInput.isUsable(TokenInput.clean(copied)));
    }

    @Test
    public void aTokenWithCharactersOutsideVisibleAsciiIsNotUsable() {
        assertFalse(TokenInput.isUsable(TokenInput.clean("glpat-äöü")));
        assertFalse(TokenInput.isUsable(TokenInput.clean("ghp_é")));
    }

    @Test
    public void anEmptyOrBlankTokenIsNotUsable() {
        assertEquals("", TokenInput.clean("  \n"));
        assertFalse(TokenInput.isUsable(""));
    }

    @Test
    public void ordinaryTokensStayAsTheyAre() {
        assertEquals("glpat-AbC_123.xyz~", TokenInput.clean("glpat-AbC_123.xyz~"));
        assertTrue(TokenInput.isUsable("glpat-AbC_123.xyz~"));
    }
}
