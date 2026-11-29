/*
 * IVOL: the top-bar mic must behave correctly in both voice modes, including a held
 * finger in tap-to-talk and a second tap that stops a running dictation.
 */

package com.android.inputmethod.latin.ivol;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class IvolVoiceButtonGestureTest {
    @Test
    public void holdToTalkStopsOnFingerUp() {
        assertFalse(IvolVoiceButtonGesture.releaseIsIgnored(false, false));
        assertEquals(IvolVoiceButtonGesture.Action.START,
                IvolVoiceButtonGesture.onDown(false));
        assertEquals(IvolVoiceButtonGesture.Action.STOP,
                IvolVoiceButtonGesture.onUp(false));
    }

    @Test
    public void tapToTalkKeepsRecordingAfterTheTap() {
        assertTrue(IvolVoiceButtonGesture.releaseIsIgnored(true, false));
        assertEquals(IvolVoiceButtonGesture.Action.START,
                IvolVoiceButtonGesture.onDown(false));
        assertEquals(IvolVoiceButtonGesture.Action.NONE,
                IvolVoiceButtonGesture.onUp(true));
    }

    @Test
    public void secondTapStopsATapToTalkSession() {
        assertTrue(IvolVoiceButtonGesture.releaseIsIgnored(true, true));
        assertEquals(IvolVoiceButtonGesture.Action.STOP,
                IvolVoiceButtonGesture.onDown(true));
        assertEquals(IvolVoiceButtonGesture.Action.NONE,
                IvolVoiceButtonGesture.onUp(true));
    }

    /** A lost finger-up in hold mode leaves a session that the next press must stop. */
    @Test
    public void heldFingerThatNeverCameUpIsStoppedByTheNextPress() {
        assertTrue(IvolVoiceButtonGesture.releaseIsIgnored(false, true));
        assertEquals(IvolVoiceButtonGesture.Action.STOP,
                IvolVoiceButtonGesture.onDown(true));
    }
}
