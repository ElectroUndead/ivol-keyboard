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

package com.android.inputmethod.keyboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.android.inputmethod.keyboard.internal.DrawingProxy;
import com.android.inputmethod.keyboard.internal.KeyboardIconsSet;
import com.android.inputmethod.keyboard.internal.KeyboardParams;
import com.android.inputmethod.keyboard.internal.TimerProxy;
import com.android.inputmethod.keyboard.internal.TypingTimeRecorder;
import com.android.inputmethod.latin.common.Constants;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

public class PointerTrackerLongPressTest {
    private final List<String> mEvents = new ArrayList<>();
    private PointerTracker mTracker;
    private Object mPrevTimerProxy;
    private Object mPrevDrawingProxy;
    private Object mPrevListener;
    private Object mPrevParams;
    private Object mPrevTypingTimeRecorder;
    private boolean mPrevInGesture;

    @Before
    public void setUp() throws Exception {
        mEvents.clear();
        mPrevTimerProxy = getStaticField("sTimerProxy");
        mPrevDrawingProxy = getStaticField("sDrawingProxy");
        mPrevListener = getStaticField("sListener");
        mPrevParams = getStaticField("sParams");
        mPrevTypingTimeRecorder = getStaticField("sTypingTimeRecorder");
        mPrevInGesture = (Boolean) getStaticField("sInGesture");

        final TimerProxy timerProxy = (TimerProxy) Proxy.newProxyInstance(
                TimerProxy.class.getClassLoader(),
                new Class<?>[] { TimerProxy.class },
                (proxy, method, args) -> false);

        final DrawingProxy drawingProxy = (DrawingProxy) Proxy.newProxyInstance(
                DrawingProxy.class.getClassLoader(),
                new Class<?>[] { DrawingProxy.class },
                (proxy, method, args) -> {
                    if ("showMoreKeysKeyboard".equals(method.getName())) {
                        mEvents.add("showMoreKeysKeyboard");
                    }
                    return null;
                });

        final KeyboardActionListener listener = (KeyboardActionListener) Proxy.newProxyInstance(
                KeyboardActionListener.class.getClassLoader(),
                new Class<?>[] { KeyboardActionListener.class },
                (proxy, method, args) -> {
                    final String name = method.getName();
                    if ("onPressKey".equals(name) || "onReleaseKey".equals(name)) {
                        mEvents.add(name + ":" + args[0]);
                    } else if ("onCodeInput".equals(name)) {
                        mEvents.add("onCodeInput:" + args[0]);
                    } else if ("onCustomRequest".equals(name)) {
                        mEvents.add("onCustomRequest:" + args[0]);
                        return true;
                    }
                    return null;
                });

        setStaticField("sTimerProxy", timerProxy);
        setStaticField("sDrawingProxy", drawingProxy);
        PointerTracker.setKeyboardActionListener(listener);
        setStaticField("sParams", new PointerTracker.PointerTrackerParams());
        setStaticField("sTypingTimeRecorder", new TypingTimeRecorder(0, 0));
        setStaticField("sInGesture", false);

        final Constructor<PointerTracker> ctor = PointerTracker.class.getDeclaredConstructor(int.class);
        ctor.setAccessible(true);
        mTracker = ctor.newInstance(0);
        // A deferred language switch reaches callListenerOnCodeInput on UP, which consults the
        // keyboard for proximity correction. The old immediate-switch path never got here.
        final KeyboardParams keyboardParams = new KeyboardParams();
        keyboardParams.GRID_WIDTH = 8;
        keyboardParams.GRID_HEIGHT = 4;
        setInstanceField(mTracker, "mKeyboard", new Keyboard(keyboardParams));
    }

    @After
    public void tearDown() throws Exception {
        final Object queue = getStaticField("sPointerTrackerQueue");
        if (queue != null && mTracker != null) {
            final Method removeMethod = queue.getClass().getMethod("remove",
                    PointerTracker.class.getInterfaces()[0]);
            removeMethod.setAccessible(true);
            removeMethod.invoke(queue, mTracker);
        }
        setStaticField("sTimerProxy", mPrevTimerProxy);
        setStaticField("sDrawingProxy", mPrevDrawingProxy);
        setStaticField("sListener", mPrevListener);
        setStaticField("sParams", mPrevParams);
        setStaticField("sTypingTimeRecorder", mPrevTypingTimeRecorder);
        setStaticField("sInGesture", mPrevInGesture);
    }

    @Test
    public void longPressLanguageKeyArmsGestureInsteadOfImePicker() throws Exception {
        final Key languageKey = new Key(null /* label */, KeyboardIconsSet.ICON_UNDEFINED,
                Constants.CODE_LANGUAGE_SWITCH, null /* outputText */, null /* hintLabel */,
                0 /* labelFlags */, Key.BACKGROUND_TYPE_FUNCTIONAL,
                0, 0, 100, 100, 0, 0);
        setInstanceField(mTracker, "mCurrentKey", languageKey);

        mTracker.onLongPressed();

        // The tracker stays alive so a subsequent swipe can choose the language direction. The
        // ordinary next-language switch is emitted by the UP path when no swipe crosses the
        // threshold, so nothing is sent at long-press time any more.
        assertTrue("Tracker must stay armed for a directional swipe after long press",
                mTracker.isInOperation());
        assertTrue(mEvents.isEmpty());
        assertFalse(mEvents.contains("onCustomRequest:" + Constants.CUSTOM_CODE_SHOW_INPUT_METHOD_PICKER));
        assertFalse(mEvents.contains("showMoreKeysKeyboard"));
    }

    @Test
    public void longPressLanguageKeyLifecycleSwitchesOnKeyUp() throws Exception {
        final Key languageKey = new Key(null /* label */, KeyboardIconsSet.ICON_UNDEFINED,
                Constants.CODE_LANGUAGE_SWITCH, null /* outputText */, null /* hintLabel */,
                0 /* labelFlags */, Key.BACKGROUND_TYPE_FUNCTIONAL,
                0, 0, 100, 100, 0, 0);
        final KeyDetector detector = new KeyDetector() {
            @Override
            public Key detectHitKey(final int x, final int y) {
                return languageKey;
            }
        };
        setInstanceField(mTracker, "mKeyDetector", detector);

        final Method onDownEvent = PointerTracker.class.getDeclaredMethod(
                "onDownEvent", int.class, int.class, long.class, KeyDetector.class);
        onDownEvent.setAccessible(true);
        final Method onUpEvent = PointerTracker.class.getDeclaredMethod(
                "onUpEvent", int.class, int.class, long.class);
        onUpEvent.setAccessible(true);

        onDownEvent.invoke(mTracker, 50, 50, 1000L, detector);
        assertTrue(mTracker.isInOperation());

        mTracker.onLongPressed();
        assertTrue("Tracker must survive long press so a swipe can still be observed",
                mTracker.isInOperation());
        assertEquals(List.of("onPressKey:" + Constants.CODE_LANGUAGE_SWITCH), mEvents);

        onUpEvent.invoke(mTracker, 50, 50, 1500L);
        assertEquals(List.of(
                "onPressKey:" + Constants.CODE_LANGUAGE_SWITCH,
                "onCodeInput:" + Constants.CODE_LANGUAGE_SWITCH,
                "onReleaseKey:" + Constants.CODE_LANGUAGE_SWITCH), mEvents);
    }

    @Test
    public void longPressSpaceStillShowsImePicker() throws Exception {
        final Key spaceKey = new Key(null /* label */, KeyboardIconsSet.ICON_UNDEFINED,
                Constants.CODE_SPACE, null /* outputText */, null /* hintLabel */,
                0 /* labelFlags */, Key.BACKGROUND_TYPE_SPACEBAR,
                0, 0, 400, 100, 0, 0);
        setInstanceField(mTracker, "mCurrentKey", spaceKey);

        mTracker.onLongPressed();

        assertFalse(mTracker.isInOperation());
        assertEquals(List.of(
                "onCustomRequest:" + Constants.CUSTOM_CODE_SHOW_INPUT_METHOD_PICKER,
                "onReleaseKey:" + Constants.CODE_SPACE), mEvents);
    }

    private static Object getStaticField(final String name) throws Exception {
        final Field field = PointerTracker.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(null);
    }

    private static void setStaticField(final String name, final Object value) throws Exception {
        final Field field = PointerTracker.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(null, value);
    }

    private static void setInstanceField(final Object target, final String name, final Object value)
            throws Exception {
        final Field field = PointerTracker.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }
}
