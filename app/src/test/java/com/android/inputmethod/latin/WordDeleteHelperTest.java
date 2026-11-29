/*
 * Copyright (C) 2026 The ivol Keyboard Authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.inputmethod.latin;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** Host-JVM tests for the held Delete key (no Android framework needed). */
public class WordDeleteHelperTest {
    @Test
    public void takesTheWordAndTheSeparatorBehindIt() {
        assertEquals(6, WordDeleteHelper.getWordDeletionLength("hello world "));
        assertEquals(5, WordDeleteHelper.getWordDeletionLength("hello world"));
        assertEquals(5, WordDeleteHelper.getWordDeletionLength("hello"));
        assertEquals(7, WordDeleteHelper.getWordDeletionLength("hello  "));
    }

    @Test
    public void keepsTheSpaceBeforeThePreviousWord() {
        // "hello world |" minus "world " leaves "hello ", so the next hold deletes "hello ".
        final String before = "hello world ";
        final int deleted = WordDeleteHelper.getWordDeletionLength(before);
        assertEquals("hello ", before.substring(0, before.length() - deleted));
        assertEquals(6, WordDeleteHelper.getWordDeletionLength("hello "));
    }

    @Test
    public void handlesCyrillicHyphensApostrophesAndPunctuation() {
        assertEquals(3, WordDeleteHelper.getWordDeletionLength("привет мир"));
        assertEquals(9, WordDeleteHelper.getWordDeletionLength("ну всё-таки "));
        assertEquals(5, WordDeleteHelper.getWordDeletionLength("I don't"));
        assertEquals(6, WordDeleteHelper.getWordDeletionLength("hello."));
        assertEquals(8, WordDeleteHelper.getWordDeletionLength("«привет»"));
    }

    @Test
    public void treatsLineBreaksAsSeparators() {
        assertEquals(5, WordDeleteHelper.getWordDeletionLength("hello\nworld"));
        assertEquals(6, WordDeleteHelper.getWordDeletionLength("world\n"));
    }

    @Test
    public void fallsBackToOneCharacterWhenNothingWordLikeIsBehind() {
        assertEquals(0, WordDeleteHelper.getWordDeletionLength(""));
        assertEquals(0, WordDeleteHelper.getWordDeletionLength(null));
        assertEquals(1, WordDeleteHelper.getWordDeletionLength("   "));
        assertEquals(1, WordDeleteHelper.getWordDeletionLength("\n\n"));
    }

    @Test
    public void englishSentenceDeletesFromAfterPreviousBoundary() {
        final String before = "Hello world. How are you?";
        final int deleted = WordDeleteHelper.getSentenceDeletionLength(before);
        assertEquals(13, deleted);
        assertEquals(" How are you?", before.substring(before.length() - deleted));
    }

    @Test
    public void russianSentenceDeletesFromAfterPreviousBoundary() {
        final String before = "Привет мир. Как дела?";
        final int deleted = WordDeleteHelper.getSentenceDeletionLength(before);
        assertEquals(10, deleted);
        assertEquals(" Как дела?", before.substring(before.length() - deleted));
    }

    @Test
    public void dotExclamationAndQuestionMarkAreBoundaries() {
        assertSentence("Hello. World!", " World!");
        assertSentence("Hello! World?", " World?");
        assertSentence("Hello? World.", " World.");
    }

    @Test
    public void newlineIsABoundaryAndATrailingNewlineIsDecorated() {
        assertSentence("Hello.\nWorld", "World");
        assertSentence("Hello.\nWorld\n", "World\n");
    }

    @Test
    public void closingQuotesAndBracketsAreSkippedAtTheCursor() {
        assertSentence("Hello. \"World\"", " \"World\"");
        assertSentence("Hello. (World)", " (World)");
        assertSentence("Hello. [World]", " [World]");
        assertSentence("Hello. {World}", " {World}");
        assertSentence("Привет. «Мир»", " «Мир»");
    }

    @Test
    public void emptyAndNullNeedNoDeletion() {
        assertEquals(0, WordDeleteHelper.getSentenceDeletionLength(""));
        assertEquals(0, WordDeleteHelper.getSentenceDeletionLength(null));
    }

    @Test
    public void whitespaceOnlyFallsBackToOneCharacter() {
        assertEquals(1, WordDeleteHelper.getSentenceDeletionLength("   "));
        assertEquals(1, WordDeleteHelper.getSentenceDeletionLength("\n\n"));
    }

    @Test
    public void cursorAtSentenceEndDeletesTheWholeCurrentSentence() {
        assertSentence("First sentence. Second sentence.", " Second sentence.");
    }

    @Test
    public void boundaryAtLookbehindEdgeIsFound() {
        final String before = "X." + repeat('a', 2045) + " Y";
        assertEquals(2047, WordDeleteHelper.getSentenceDeletionLength(before));
        assertSentence(before, repeat('a', 2045) + " Y");
    }

    @Test
    public void boundaryBeyondLookbehindDeletesTheWindowSuffix() {
        final String before = "X." + repeat('a', 2046) + " Y";
        assertEquals(2048, WordDeleteHelper.getSentenceDeletionLength(before));
        assertSentence(before, repeat('a', 2046) + " Y");
    }

    @Test
    public void noBoundaryDeletesTheWholeAvailableSuffix() {
        assertEquals(11, WordDeleteHelper.getSentenceDeletionLength("Hello world"));
        assertEquals(12, WordDeleteHelper.getSentenceDeletionLength("Hello world."));
        assertSentence("Hello world.", "Hello world.");
    }

    @Test
    public void longNoBoundaryDeletesTheWindowPlusTrailingDecorations() {
        final String before = repeat('a', 2049) + " \"";
        assertEquals(2050, WordDeleteHelper.getSentenceDeletionLength(before));
        assertSentence(before, repeat('a', 2048) + " \"");
    }

    @Test
    public void trailingDecorationsDoNotShrinkTheContentWindow() {
        final String before = "X." + repeat('a', 2047) + "   ";
        assertEquals(2050, WordDeleteHelper.getSentenceDeletionLength(before));
        assertSentence(before, repeat('a', 2047) + "   ");
    }

    private static void assertSentence(final String before, final String expectedDeletedSuffix) {
        final int deleted = WordDeleteHelper.getSentenceDeletionLength(before);
        assertEquals(expectedDeletedSuffix.length(), deleted);
        assertEquals(expectedDeletedSuffix, before.substring(before.length() - deleted));
    }

    private static String repeat(final char c, final int count) {
        final StringBuilder sb = new StringBuilder(count);
        for (int i = 0; i < count; i++) {
            sb.append(c);
        }
        return sb.toString();
    }
}
