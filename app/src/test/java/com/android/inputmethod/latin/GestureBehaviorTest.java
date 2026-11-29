package com.android.inputmethod.latin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Host-JVM tests for the swipe UX decisions (no Android framework needed). */
public class GestureBehaviorTest {
    @Test
    public void backspaceDeletesWholeGestureWordAndItsSeparator() {
        assertEquals(6, GestureWordBackspaceHelper.getDeletionLength(
                "hello", " ", "say hello "));
        assertEquals(6, GestureWordBackspaceHelper.getDeletionLength(
                "привет", "", "я привет"));
    }

    @Test
    public void backspaceFallsBackToOneCharacterWhenEditorChanged() {
        assertEquals(0, GestureWordBackspaceHelper.getDeletionLength(
                "hello", " ", "say hello x"));
        assertEquals(0, GestureWordBackspaceHelper.getDeletionLength(
                "hello", " ", "he"));
        assertEquals(0, GestureWordBackspaceHelper.getDeletionLength(
                "", " ", "anything"));
        assertEquals(0, GestureWordBackspaceHelper.getDeletionLength(
                "hello", " ", null));
    }

    @Test
    public void backspaceHandlesCyrillicDoubleLettersAndSoftSign() {
        assertEquals(9, GestureWordBackspaceHelper.getDeletionLength(
                "всё-таки", " ", "ну всё-таки "));
        assertEquals(8, GestureWordBackspaceHelper.getDeletionLength(
                "рассвет", " ", "рассвет "));
        assertEquals(6, GestureWordBackspaceHelper.getDeletionLength(
                "better", "", "better"));
    }

    @Test
    public void autoSpaceIsInsertedAfterWordsAndPunctuation() {
        assertTrue(GestureAutoSpaceHelper.shouldInsertAutoSpaceBeforeGesture('a', false, 0));
        assertTrue(GestureAutoSpaceHelper.shouldInsertAutoSpaceBeforeGesture('7', false, 0));
        assertTrue(GestureAutoSpaceHelper.shouldInsertAutoSpaceBeforeGesture(',', true, 'w'));
        assertTrue(GestureAutoSpaceHelper.shouldInsertAutoSpaceBeforeGesture('.', true, 'W'));
    }

    @Test
    public void autoSpaceIsSuppressedAtExistingBoundariesAndBeforePunctuation() {
        assertFalse(GestureAutoSpaceHelper.shouldInsertAutoSpaceBeforeGesture('a', false, ' '));
        assertFalse(GestureAutoSpaceHelper.shouldInsertAutoSpaceBeforeGesture('a', false, '.'));
        assertFalse(GestureAutoSpaceHelper.shouldInsertAutoSpaceBeforeGesture('a', false, ','));
        assertFalse(GestureAutoSpaceHelper.shouldInsertAutoSpaceBeforeGesture('a', false, '\''));
        assertFalse(GestureAutoSpaceHelper.shouldInsertAutoSpaceBeforeGesture('a', false, '\u2019'));
        assertFalse(GestureAutoSpaceHelper.shouldInsertAutoSpaceBeforeGesture('(', false, 'w'));
    }
}
