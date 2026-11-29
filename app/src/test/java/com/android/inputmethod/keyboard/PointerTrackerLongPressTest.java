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
import com.android.inputmethod.keyboard.internal.TimerProxy;
import com.android.inputmethod.latin.common.Constants;

import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

public class PointerTrackerLongPressTest {
    private final List<String> mEvents = new ArrayList<>();
    private PointerTracker mTracker;

    @Before
    public void setUp() throws Exception {
        mEvents.clear();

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

        final Constructor<PointerTracker> ctor = PointerTracker.class.getDeclaredConstructor(int.class);
        ctor.setAccessible(true);
        mTracker = ctor.newInstance(0);
    }

    @Test
    public void longPressLanguageKeySwitchesLanguageInsteadOfImePicker() throws Exception {
        final Key languageKey = new Key(null /* label */, KeyboardIconsSet.ICON_UNDEFINED,
                Constants.CODE_LANGUAGE_SWITCH, null /* outputText */, null /* hintLabel */,
                0 /* labelFlags */, Key.BACKGROUND_TYPE_FUNCTIONAL,
                0, 0, 100, 100, 0, 0);
        setInstanceField(mTracker, "mCurrentKey", languageKey);

        mTracker.onLongPressed();

        assertFalse("Tracking should be disabled after long-press switch so key-up does not fire again",
                mTracker.isInOperation());
        assertTrue(mEvents.contains("onPressKey:" + Constants.CODE_LANGUAGE_SWITCH));
        assertTrue(mEvents.contains("onCodeInput:" + Constants.CODE_LANGUAGE_SWITCH));
        assertTrue(mEvents.contains("onReleaseKey:" + Constants.CODE_LANGUAGE_SWITCH));
        assertFalse(mEvents.contains("onCustomRequest:" + Constants.CUSTOM_CODE_SHOW_INPUT_METHOD_PICKER));
        assertFalse(mEvents.contains("showMoreKeysKeyboard"));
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
