/*
 * IVOL: what a press on the big mic in the top bar means.
 *
 * Hold-to-talk and tap-to-talk share one button: in hold mode the finger-up stops the
 * recording, in tap mode the same finger-up must be ignored so the recording survives
 * the tap. Keeping that decision in one place makes it unit-testable without an IME.
 */

package com.android.inputmethod.latin.ivol;

public final class IvolVoiceButtonGesture {
    public enum Action { NONE, START, STOP }

    private IvolVoiceButtonGesture() {}

    /** Finger down: a running tap-to-talk session stops, anything else starts a recording. */
    public static Action onDown(final boolean toggleSession) {
        return toggleSession ? Action.STOP : Action.START;
    }

    /** True when this press must ignore its finger-up: a tap-to-talk session lives past it. */
    public static boolean releaseIsIgnored(final boolean toggleMode, final boolean toggleSession) {
        return toggleMode || toggleSession;
    }

    /** Finger up: hold-to-talk finishes the recording here, a stored tap session does not. */
    public static Action onUp(final boolean releaseIgnored) {
        return releaseIgnored ? Action.NONE : Action.STOP;
    }
}
