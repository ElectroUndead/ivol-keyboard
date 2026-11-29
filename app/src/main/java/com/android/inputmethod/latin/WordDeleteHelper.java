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

/**
 * IVOL: how much text a held Delete key removes.
 *
 * The editor is the only source of truth here: the keyboard does not remember the words that
 * were typed into it, so "one word" is read back from the text before the cursor as the trailing
 * run of non-space characters plus the spaces that follow it. That is what a person expects when
 * holding Delete on Gboard or Yandex: the word and the separator that committed it disappear
 * together, so the caret lands right after the previous word.
 */
public final class WordDeleteHelper {
    private static final int MAX_SENTENCE_LOOKBEHIND = 2048;

    private WordDeleteHelper() {
        // This class is not supposed to be instantiated.
    }

    /**
     * @param textBeforeCursor the text between the start of the line and the cursor, as read with
     *     {@code getTextBeforeCursor}.
     * @return the number of characters (UTF-16 units) to delete before the cursor to remove the
     *     previous word, including the spaces that follow it. Zero when there is nothing to
     *     delete, one when the cursor only has spaces and line breaks behind it.
     */
    public static int getWordDeletionLength(final CharSequence textBeforeCursor) {
        if (textBeforeCursor == null || textBeforeCursor.length() == 0) {
            return 0;
        }
        final int length = textBeforeCursor.length();
        int end = length;
        while (end > 0 && Character.isWhitespace(textBeforeCursor.charAt(end - 1))) {
            end--;
        }
        if (end == 0) {
            // Only spaces or line breaks behind the cursor. Deleting an indentation in one go is
            // more surprising than helpful, so fall back to the single character behaviour.
            return 1;
        }
        int start = end;
        while (start > 0 && !Character.isWhitespace(textBeforeCursor.charAt(start - 1))) {
            start--;
        }
        return length - start;
    }

    /**
     * @param textBeforeCursor the text between the start of the line and the cursor, as read with
     *     {@code getTextBeforeCursor}.
     * @return the number of characters (UTF-16 units) to delete before the cursor to remove the
     *     current sentence. The scan starts just after the previous '.', '!', '?' or line break,
     *     so the separator whitespace after that boundary is removed too. Trailing whitespace,
     *     closing quotes and brackets, and the current sentence's own terminator at the cursor are
     *     decorations rather than boundaries and are skipped first. Only the last 2048 characters
     *     of content are scanned, so trailing decorations do not shrink that window. With no
     *     earlier boundary, deletion starts at the scan start: a short text is removed whole and a
     *     long one loses its 2048-character window plus the trailing decorations. With no content
     *     at all, the single character word fallback applies.
     */
    public static int getSentenceDeletionLength(final CharSequence textBeforeCursor) {
        if (textBeforeCursor == null || textBeforeCursor.length() == 0) {
            return 0;
        }
        final int length = textBeforeCursor.length();
        int contentEnd = length;
        while (contentEnd > 0 && isSentenceDecoration(textBeforeCursor.charAt(contentEnd - 1))) {
            contentEnd--;
        }
        final int scanStart = Math.max(0, contentEnd - MAX_SENTENCE_LOOKBEHIND);
        for (int i = contentEnd - 1; i >= scanStart; i--) {
            if (isSentenceTerminator(textBeforeCursor.charAt(i))) {
                return length - i - 1;
            }
        }
        return contentEnd == 0 ? getWordDeletionLength(textBeforeCursor) : length - scanStart;
    }

    private static boolean isSentenceDecoration(final char c) {
        return isSentenceTerminator(c) || isClosingQuoteOrBracket(c) || Character.isWhitespace(c);
    }

    private static boolean isSentenceTerminator(final char c) {
        return c == '.' || c == '!' || c == '?' || c == '\n' || c == '\r';
    }

    private static boolean isClosingQuoteOrBracket(final char c) {
        return c == '"' || c == '\'' || c == ')' || c == ']' || c == '}'
                || c == '\u00bb' || c == '\u203a';
    }
}
