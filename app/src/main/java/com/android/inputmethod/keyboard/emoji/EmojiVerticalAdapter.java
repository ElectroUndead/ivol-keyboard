/*
 * Copyright (C) 2026 IVOL. Licensed under the Apache License, Version 2.0.
 * Based on EmojiPalettesAdapter (Copyright (C) 2014 The Android Open Source Project).
 */

package com.android.inputmethod.keyboard.emoji;

import android.util.SparseArray;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;

import com.android.inputmethod.keyboard.Key;
import com.android.inputmethod.keyboard.KeyboardView;
import com.android.inputmethod.latin.R;

/**
 * IVOL: emoji pages stacked in a vertical list (scroll up / down instead of
 * swiping sideways).
 * Each row of the list is one emoji page keyboard; rows are recycled while
 * scrolling.
 */
final class EmojiVerticalAdapter extends BaseAdapter {
    private final EmojiPageKeyboardView.OnKeyEventListener mListener;
    private final DynamicGridKeyboard mRecentsKeyboard;
    private final SparseArray<EmojiPageKeyboardView> mActiveKeyboardViews = new SparseArray<>();
    private final EmojiCategory mEmojiCategory;

    EmojiVerticalAdapter(final EmojiCategory emojiCategory,
            final EmojiPageKeyboardView.OnKeyEventListener listener) {
        mEmojiCategory = emojiCategory;
        mListener = listener;
        mRecentsKeyboard = mEmojiCategory.getKeyboard(EmojiCategory.ID_RECENTS, 0);
    }

    private void invalidateRecents() {
        // Recents is always the first category -> its pages start at position 0.
        final KeyboardView v = mActiveKeyboardViews.get(0);
        if (v != null) {
            v.invalidateAllKeys();
        }
    }

    public void flushPendingRecentKeys() {
        mRecentsKeyboard.flushPendingRecentKeys();
        invalidateRecents();
    }

    public void addRecentKey(final Key key) {
        if (mEmojiCategory.isInRecentTab()) {
            mRecentsKeyboard.addPendingKey(key);
            return;
        }
        mRecentsKeyboard.addKeyFirst(key);
        invalidateRecents();
    }

    /**
     * Cancel pending key-down highlight on every visible page (the list started
     * scrolling).
     */
    public void releaseCurrentKey(final boolean withKeyRegistering) {
        for (int i = 0; i < mActiveKeyboardViews.size(); i++) {
            mActiveKeyboardViews.valueAt(i).releaseCurrentKey(withKeyRegistering);
        }
    }

    @Override
    public int getCount() {
        return mEmojiCategory.getTotalPageCountOfAllCategories();
    }

    @Override
    public Object getItem(final int position) {
        return mEmojiCategory.getKeyboardFromPagePosition(position);
    }

    @Override
    public long getItemId(final int position) {
        return position;
    }

    @Override
    public View getView(final int position, final View convertView, final ViewGroup parent) {
        EmojiPageKeyboardView view;
        if (convertView instanceof EmojiPageKeyboardView) {
            view = (EmojiPageKeyboardView) convertView;
            view.releaseCurrentKey(false /* withKeyRegistering */);
            final int old = mActiveKeyboardViews.indexOfValue(view);
            if (old >= 0) {
                mActiveKeyboardViews.removeAt(old);
            }
        } else {
            view = (EmojiPageKeyboardView) LayoutInflater.from(parent.getContext()).inflate(
                    R.layout.emoji_keyboard_page, parent, false /* attachToRoot */);
            view.setOnKeyEventListener(mListener);
        }
        view.setKeyboard(mEmojiCategory.getKeyboardFromPagePosition(position));
        mActiveKeyboardViews.put(position, view);
        return view;
    }
}
