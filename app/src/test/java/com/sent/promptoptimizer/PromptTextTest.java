package com.sent.promptoptimizer;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public final class PromptTextTest {
    @Test public void countsSupplementaryAndCombiningCharactersAsCodePoints() {
        assertEquals(5, PromptText.codePointCount("A✨😀e\u0301"));
        assertEquals(0, PromptText.codePointCount(null));
    }

    @Test public void replacementFilterUsesRemainingDestinationAndNeverSplitsSurrogatePairs() {
        CharSequence destination = "😀x";
        assertNull(PromptText.filterToCodePointLimit("yz", 0, 2, destination, 2, 3, 3));

        CharSequence filtered = PromptText.filterToCodePointLimit("🛰️z", 0, "🛰️z".length(),
            destination, 2, 3, 2);
        assertEquals("🛰", filtered.toString());
        assertEquals(1, PromptText.codePointCount(filtered));
        assertTrue(Character.isSurrogatePair(filtered.charAt(0), filtered.charAt(1)));
    }

    @Test public void acceptsExactlySixThousandEmojiAndTruncatesAtTheSameBoundary() {
        String exact = "😀".repeat(PromptOptimizer.MAX_INPUT_LENGTH);
        CharSequence clipped = PromptText.filterToCodePointLimit(exact, 0, exact.length(), "", 0, 0,
            PromptOptimizer.MAX_INPUT_LENGTH);
        assertNull(clipped);
        assertEquals(PromptOptimizer.MAX_INPUT_LENGTH, PromptText.codePointCount(exact));

        String over = exact + "🔥";
        CharSequence filtered = PromptText.filterToCodePointLimit(over, 0, over.length(), "", 0, 0,
            PromptOptimizer.MAX_INPUT_LENGTH);
        assertEquals(exact, filtered.toString());
    }
}
