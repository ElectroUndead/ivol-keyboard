package com.android.inputmethod.latin;

/**
 * Pure decision helper for the "one backspace deletes a whole swiped word" behavior.
 * Kept free of Android framework dependencies so it can be unit tested on the host JVM.
 */
public final class GestureWordBackspaceHelper {
    private GestureWordBackspaceHelper() {
        // This class is not instantiable.
    }

    /**
     * Returns the number of characters to delete when backspace is pressed right after a
     * gesture word was committed, or 0 when the ordinary single-character deletion applies.
     *
     * @param committedWord the word that was committed from the swipe.
     * @param separator the separator that committed the word, may be null or empty.
     * @param textBeforeCursor the editor text immediately before the cursor.
     */
    public static int getDeletionLength(final String committedWord, final String separator,
            final CharSequence textBeforeCursor) {
        if (committedWord == null || committedWord.length() == 0 || textBeforeCursor == null) {
            return 0;
        }
        final String sep = separator == null ? "" : separator;
        final int wordLength = committedWord.length();
        final int deletionLength = wordLength + sep.length();
        final int availableLength = textBeforeCursor.length();
        if (availableLength < deletionLength) {
            return 0;
        }
        // The separator is inserted after the word at commit time, so normally the editor
        // ends with word + separator. Accept an ending with just the word as well (for
        // commit paths that did not add a separator), but never delete more than exists.
        final String ending = textBeforeCursor.subSequence(
                availableLength - deletionLength, availableLength).toString();
        if (ending.equals(committedWord + sep)) {
            return deletionLength;
        }
        return textBeforeCursor.toString().endsWith(committedWord) ? wordLength : 0;
    }
}
