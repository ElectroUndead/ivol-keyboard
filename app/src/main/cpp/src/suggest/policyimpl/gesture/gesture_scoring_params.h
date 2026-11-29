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

#ifndef LATINIME_GESTURE_SCORING_PARAMS_H
#define LATINIME_GESTURE_SCORING_PARAMS_H

#include "defines.h"

namespace latinime {

class GestureScoringParams {
 public:
    static constexpr float MAX_SPATIAL_DISTANCE = 4.0f;
    static constexpr float MAX_FIRST_KEY_DIST_SQ = 2.25f;
    static constexpr float MAX_KEY_DIST_SQ = 2.25f;
    static constexpr float MAX_SEGMENT_DIST_SQ = 1.25f;

    static constexpr float SPATIAL_DIST_WEIGHT = 1.15f;
    static constexpr float PROB_WEIGHT = 0.08f;
    static constexpr float FALLBACK_NEG_LOG_PROB = 13.0f;
    static constexpr float PASS_THROUGH_COST = 0.18f;
    static constexpr float BACKWARDS_SEGMENT_PENALTY = 1.2f;

    // Shark2-like shape matching: a key that sits on a sharp turn of the stroke is a
    // much stronger signal than a key the stroke merely crosses on a straight run.
    static constexpr float CORNER_TURN_THRESHOLD = 0.15f; // radians
    static constexpr float CORNER_ANCHOR_BONUS = 0.16f;
    static constexpr float STRAIGHT_PASS_PENALTY = 0.10f;

    // A flat cost per sampled point that the path passes over penalises the *word length*
    // instead of the skip itself: a stroke is sampled into far more points than it has
    // letters (a 5-letter swipe yields ~34 sampled points), so a longer word consumes more
    // points and pays less. Measured on the gesture harness this favoured absurdly long
    // candidates (world -> writings, keyboard -> jitterbuggers): turning the flat part off
    // lifted top-1 from 82/135 to 111/135 while the probability-weighted part below keeps
    // the real signal, since passing over a probable key is what has to stay expensive.
    static constexpr float BASE_SKIP_POINT_COST = 0.0f;
    static constexpr float SKIP_LOGPROB_WEIGHT = 0.35f;
    static constexpr float MAX_SKIP_PENALTY = 4.5f;

    static constexpr float STRONG_DOUBLE_LETTER_COST = 0.02f;
    static constexpr float DOUBLE_LETTER_COST = 0.08f;
    static constexpr float WEAK_DOUBLE_LETTER_COST = 0.25f;
    static constexpr float DOUBLE_LETTER_COMPLETION_COST = 0.28f;

    static constexpr float INTENTIONAL_OMISSION_COST = 0.15f;

    static constexpr float TERMINAL_END_DIST_WEIGHT = 0.85f;
    static constexpr float TERMINAL_PRE_END_DIST_WEIGHT = 0.20f;
    static constexpr float TERMINAL_TAIL_LENGTH_COST = 1.50f;
    static constexpr float TERMINAL_SKIP_POINT_COST = 0.60f;

    static constexpr float LANGUAGE_WEIGHT = 1.20f;
    static constexpr float ZERO_PROB_PENALTY = 0.50f;
    static constexpr float BASE_OUTPUT_SCORE = 10.0f;
    static constexpr float OUTPUT_SCORE_LEN_FACTOR = 0.50f;

    static constexpr int MAX_CACHE_DIC_NODE_SIZE = 240;
    static constexpr int MAX_CACHE_DIC_NODE_SIZE_FOR_SINGLE_POINT = 310;
    static constexpr int MAX_CACHE_DIC_NODE_SIZE_FOR_LOW_PROBABILITY_LOCALE = 80;
    static constexpr float LOCALE_WEIGHT_THRESHOLD_FOR_SMALL_CACHE_SIZE = 0.99f;

 private:
    DISALLOW_IMPLICIT_CONSTRUCTORS(GestureScoringParams);
};
} // namespace latinime
#endif // LATINIME_GESTURE_SCORING_PARAMS_H
