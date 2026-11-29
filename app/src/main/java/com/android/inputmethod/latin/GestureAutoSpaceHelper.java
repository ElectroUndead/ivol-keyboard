package com.android.inputmethod.latin;

/**
 * Pure decision helper for auto-spacing around swipe gestures. No Android framework
 * dependencies, so the behavior can be unit tested on the host JVM.
 */
public final class GestureAutoSpaceHelper {
    private GestureAutoSpaceHelper() {
        // This class is not instantiable.
    }

    /**
     * Whether starting a swipe after the current cursor position should schedule an
     * automatic space before the swiped word.
     *
     * A space is useful after a word or after punctuation that normally precedes a word
     * (comma, period, ...). It must not be inserted when the text already has a whitespace
     * boundary, or when the cursor sits immediately before closing punctuation: "word ."
     * would be wrong.
     */
    public static boolean shouldInsertAutoSpaceBeforeGesture(final int codePointBeforeCursor,
            final boolean isUsuallyFollowedBySpace, final int codePointAfterCursor) {
        if (!isUsuallyFollowedBySpace && !Character.isLetterOrDigit(codePointBeforeCursor)) {
            return false;
        }
        // A code point <= 0 means there is no character after the cursor: the word is at
        // the end of the editor text, which is exactly where a space is wanted.
        if (codePointAfterCursor > 0
                && (Character.isWhitespace(codePointAfterCursor)
                        || isClosingPunctuation(codePointAfterCursor))) {
            return false;
        }
        return true;
    }

    private static boolean isClosingPunctuation(final int codePoint) {
        switch (codePoint) {
            case '.':
            case ',':
            case '!':
            case '?':
            case ';':
            case ':':
            case ')':
            case ']':
            case '}':
            case '\'':
            case '"':
            case '\u00BB': // »

            case '\u2019': // ’
            case '\u201D': // ”
                return true;
            default:
                return false;
        }
    }
}
