/*
 * Copyright (C) 2026 IVOL Keyboard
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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.MotionEvent;

import com.android.inputmethod.keyboard.MainKeyboardView.IvolSpaceSwipeState;

import org.junit.Test;

public class SpaceSwipeTest {
    private static final float SPACE_WIDTH = 400f;
    private static final float DENSITY = 2f; // threshold = max(80, 64) = 80

    @Test
    public void tapWithoutCrossingThresholdDoesNotSwallow() {
        final IvolSpaceSwipeState state = new IvolSpaceSwipeState();
        assertFalse(state.onEvent(MotionEvent.ACTION_DOWN, 0, 200f, true, false, 0f, SPACE_WIDTH, DENSITY));
        assertEquals(0, state.pendingDirection);
        assertFalse(state.onEvent(MotionEvent.ACTION_MOVE, 0, 220f, false, true, 220f, SPACE_WIDTH, DENSITY));
        assertEquals(0, state.pendingDirection);
        assertFalse(state.onEvent(MotionEvent.ACTION_UP, 0, 220f, false, false, 0f, SPACE_WIDTH, DENSITY));
        assertEquals(-1, state.pointerId);
    }

    @Test
    public void swipeRightSwitchesNextAndSwallowsUntilUp() {
        final IvolSpaceSwipeState state = new IvolSpaceSwipeState();
        assertFalse(state.onEvent(MotionEvent.ACTION_DOWN, 0, 200f, true, false, 0f, SPACE_WIDTH, DENSITY));
        assertTrue(state.onEvent(MotionEvent.ACTION_MOVE, 0, 285f, false, true, 285f, SPACE_WIDTH, DENSITY));
        assertEquals(1, state.pendingDirection);

        // Subsequent moves stay swallowed without re-triggering.
        assertTrue(state.onEvent(MotionEvent.ACTION_MOVE, 0, 320f, false, true, 320f, SPACE_WIDTH, DENSITY));
        assertEquals(0, state.pendingDirection);

        // Finger-up is swallowed so space is not typed, and state resets.
        assertTrue(state.onEvent(MotionEvent.ACTION_UP, 0, 320f, false, false, 0f, SPACE_WIDTH, DENSITY));
        assertEquals(-1, state.pointerId);
        assertFalse(state.swiped);
    }

    @Test
    public void swipeLeftSwitchesPrevious() {
        final IvolSpaceSwipeState state = new IvolSpaceSwipeState();
        assertFalse(state.onEvent(MotionEvent.ACTION_DOWN, 1, 200f, true, false, 0f, SPACE_WIDTH, DENSITY));
        assertTrue(state.onEvent(MotionEvent.ACTION_MOVE, 1, 115f, false, true, 115f, SPACE_WIDTH, DENSITY));
        assertEquals(-1, state.pendingDirection);
        assertTrue(state.onEvent(MotionEvent.ACTION_CANCEL, 1, 115f, false, false, 0f, SPACE_WIDTH, DENSITY));
        assertEquals(-1, state.pointerId);
    }

    @Test
    public void minimumDensityThresholdAppliesOnNarrowSpaceKey() {
        assertEquals(96f, IvolSpaceSwipeState.threshold(200f, 3f), 0.01f);
        final IvolSpaceSwipeState state = new IvolSpaceSwipeState();
        assertFalse(state.onEvent(MotionEvent.ACTION_DOWN, 0, 100f, true, false, 0f, 200f, 3f));
        // dx = 50 exceeds 200/5 = 40, but is below 32 * 3 = 96.
        assertFalse(state.onEvent(MotionEvent.ACTION_MOVE, 0, 150f, false, true, 150f, 200f, 3f));
        assertEquals(0, state.pendingDirection);
        assertTrue(state.onEvent(MotionEvent.ACTION_MOVE, 0, 196f, false, true, 196f, 200f, 3f));
        assertEquals(1, state.pendingDirection);
    }

    @Test
    public void nonSpaceDownAndOtherPointerUpAreIgnored() {
        final IvolSpaceSwipeState state = new IvolSpaceSwipeState();
        assertFalse(state.onEvent(MotionEvent.ACTION_DOWN, 0, 50f, false, false, 0f, SPACE_WIDTH, DENSITY));
        assertFalse(state.onEvent(MotionEvent.ACTION_MOVE, 0, 200f, false, true, 200f, SPACE_WIDTH, DENSITY));

        // Space pointer active (id=0), second pointer (id=1) lifts without resetting space swipe.
        assertFalse(state.onEvent(MotionEvent.ACTION_DOWN, 0, 200f, true, false, 0f, SPACE_WIDTH, DENSITY));
        assertTrue(state.onEvent(MotionEvent.ACTION_MOVE, 0, 290f, false, true, 290f, SPACE_WIDTH, DENSITY));
        assertFalse(state.onEvent(MotionEvent.ACTION_POINTER_UP, 1, 50f, false, false, 0f, SPACE_WIDTH, DENSITY));
        assertTrue(state.swiped);
        assertTrue(state.onEvent(MotionEvent.ACTION_POINTER_UP, 0, 290f, false, false, 0f, SPACE_WIDTH, DENSITY));
        assertFalse(state.swiped);
    }

    @Test
    public void primaryFingerUpDoesNotDisarmSecondarySpaceSwipe() {
        final IvolSpaceSwipeState state = new IvolSpaceSwipeState();
        assertFalse(state.onEvent(MotionEvent.ACTION_DOWN, 0, 50f, false, false, 0f, SPACE_WIDTH, DENSITY));
        assertFalse(state.onEvent(MotionEvent.ACTION_POINTER_DOWN, 1, 200f, true, false, 0f, SPACE_WIDTH, DENSITY));
        assertEquals(1, state.pointerId);

        // The primary finger lifts first; the armed space pointer must stay armed.
        assertFalse(state.onEvent(MotionEvent.ACTION_UP, 0, 50f, false, false, 0f, SPACE_WIDTH, DENSITY));
        assertEquals(1, state.pointerId);
        assertFalse(state.swiped);

        assertTrue(state.onEvent(MotionEvent.ACTION_MOVE, 1, 290f, false, true, 290f, SPACE_WIDTH, DENSITY));
        assertEquals(1, state.pendingDirection);
        assertTrue(state.onEvent(MotionEvent.ACTION_MOVE, 1, 320f, false, true, 320f, SPACE_WIDTH, DENSITY));
        assertEquals(0, state.pendingDirection);
        assertTrue(state.onEvent(MotionEvent.ACTION_UP, 1, 320f, false, false, 0f, SPACE_WIDTH, DENSITY));
        assertEquals(-1, state.pointerId);
    }

    @Test
    public void subtypeIndexWrapsInBothDirections() {
        assertEquals(1, LatinIME.ivolNextSubtypeIndex(0, 1, 2));
        assertEquals(0, LatinIME.ivolNextSubtypeIndex(1, 1, 2));
        assertEquals(1, LatinIME.ivolNextSubtypeIndex(0, -1, 2));
        assertEquals(0, LatinIME.ivolNextSubtypeIndex(1, -1, 2));
        assertEquals(2, LatinIME.ivolNextSubtypeIndex(0, -1, 3));
        assertEquals(0, LatinIME.ivolNextSubtypeIndex(2, 1, 3));
    }
}
