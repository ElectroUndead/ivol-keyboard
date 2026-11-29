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
}
