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

#include "suggest/policyimpl/gesture/gesture_weighting.h"

#include <algorithm>
#include <cmath>

#include "suggest/core/dicnode/dic_node.h"
#include "suggest/core/layout/proximity_info.h"
#include "suggest/core/layout/proximity_info_state.h"
#include "suggest/core/session/dic_traverse_session.h"
#include "suggest/policyimpl/gesture/gesture_scoring_params.h"
#include "utils/char_utils.h"

namespace latinime {

const GestureWeighting GestureWeighting::sInstance;

/* static */ int GestureWeighting::findKeyIdAndLayoutCodePoint(
        const ProximityInfo *const proximityInfo, const int codePoint,
        int *const outLayoutCodePoint) {
    const int lowerCode = CharUtils::toLowerCase(codePoint);
    const int baseLowerCode = CharUtils::toBaseCodePoint(lowerCode);
    int keyId = proximityInfo->getKeyIndexOf(lowerCode);
    if (keyId == NOT_AN_INDEX && baseLowerCode != lowerCode) {
        keyId = proximityInfo->getKeyIndexOf(baseLowerCode);
    }
    if (outLayoutCodePoint) {
        const int resolvedCode = (keyId != NOT_AN_INDEX)
                ? proximityInfo->getCodePointOf(keyId) : NOT_A_CODE_POINT;
        *outLayoutCodePoint = (resolvedCode != NOT_A_CODE_POINT) ? resolvedCode : baseLowerCode;
    }
    return keyId;
}

float GestureWeighting::getTerminalSpatialCost(
        const DicTraverseSession *const traverseSession, const DicNode *const dicNode) const {
    const ProximityInfoState *const pInfoState = traverseSession->getProximityInfoState(0);
    const int n = pInfoState->size();
    if (n <= 0) {
        return 0.0f;
    }
    const int keyId = findKeyIdAndLayoutCodePoint(
            traverseSession->getProximityInfo(), dicNode->getNodeCodePoint(), nullptr);
    if (keyId == NOT_AN_INDEX) {
        return 0.5f;
    }
    // Anchor the end of the word on the last sampled point, but also check the point just
    // before it. A word that happens to have a key under the stroke tail must not win
    // unless the stroke actually finishes on that key.
    const float endDistSq = pInfoState->getPointToKeyByIdLength(n - 1, keyId);
    float cost = endDistSq * GestureScoringParams::TERMINAL_END_DIST_WEIGHT;
    if (n >= 2 && endDistSq <= GestureScoringParams::MAX_KEY_DIST_SQ) {
        const float preEndDistSq = pInfoState->getPointToKeyByIdLength(n - 2, keyId);
        if (preEndDistSq <= GestureScoringParams::MAX_KEY_DIST_SQ) {
            cost += preEndDistSq * GestureScoringParams::TERMINAL_PRE_END_DIST_WEIGHT;
        }
    }
    return cost;
}

float GestureWeighting::getOmissionCost(
        const DicNode *const parentDicNode, const DicNode *const dicNode) const {
    return GestureScoringParams::INTENTIONAL_OMISSION_COST;
}

float GestureWeighting::getMatchedCost(const DicTraverseSession *const traverseSession,
        const DicNode *const dicNode, DicNode_InputStateG *inputStateG) const {
    const ProximityInfoState *const pInfoState = traverseSession->getProximityInfoState(0);
    const ProximityInfo *const proximityInfo = traverseSession->getProximityInfo();
    const int inputSize = pInfoState->size();
    const int startIndex = dicNode->getInputIndex(0);
    if (inputSize <= 0 || startIndex < 0 || startIndex >= inputSize) {
        return static_cast<float>(MAX_VALUE_FOR_WEIGHTING);
    }

    int layoutCodePoint = NOT_A_CODE_POINT;
    const int keyId = findKeyIdAndLayoutCodePoint(
            proximityInfo, dicNode->getNodeCodePoint(), &layoutCodePoint);
    if (keyId == NOT_AN_INDEX) {
        return static_cast<float>(MAX_VALUE_FOR_WEIGHTING);
    }

    if (dicNode->isFirstLetter()) {
        const float distSq = pInfoState->getPointToKeyByIdLength(0, keyId);
        if (distSq > GestureScoringParams::MAX_FIRST_KEY_DIST_SQ) {
            return static_cast<float>(MAX_VALUE_FOR_WEIGHTING);
        }
        const float rawProb = pInfoState->getProbability(0, keyId);
        const float probCost = (rawProb < 100.0f)
                ? rawProb : GestureScoringParams::FALLBACK_NEG_LOG_PROB;
        inputStateG->mNeedsToUpdateInputStateG = true;
        inputStateG->mPointerId = 0;
        inputStateG->mInputIndex = 1;
        inputStateG->mPrevCodePoint = layoutCodePoint;
        inputStateG->mTerminalDiffCost = 0.0f;
        inputStateG->mRawLength = 0.0f;
        inputStateG->mDoubleLetterLevel = NOT_A_DOUBLE_LETTER;
        return distSq * GestureScoringParams::SPATIAL_DIST_WEIGHT
                + probCost * GestureScoringParams::PROB_WEIGHT;
    }

    const float keyWidth = static_cast<float>(std::max(1, proximityInfo->getMostCommonKeyWidth()));
    const float keyWidthSq = keyWidth * keyWidth;
    const float kx = static_cast<float>(
            proximityInfo->getKeyCenterXOfKeyIdG(keyId, NOT_A_COORDINATE, true /* isGeometric */));
    const float ky = static_cast<float>(
            proximityInfo->getKeyCenterYOfKeyIdG(keyId, NOT_A_COORDINATE, true /* isGeometric */));

    float bestCost = static_cast<float>(MAX_VALUE_FOR_WEIGHTING);
    int bestNextIndex = startIndex;
    DoubleLetterLevel bestDoubleLevel = NOT_A_DOUBLE_LETTER;

    const int prevCodePoint = dicNode->getPrevCodePointG(0);
    if (layoutCodePoint == prevCodePoint) {
        const DoubleLetterLevel dll = pInfoState->getDoubleLetterLevel(std::max(0, startIndex - 1));
        if (dll == A_STRONG_DOUBLE_LETTER) {
            bestCost = GestureScoringParams::STRONG_DOUBLE_LETTER_COST;
        } else if (dll == A_DOUBLE_LETTER) {
            bestCost = GestureScoringParams::DOUBLE_LETTER_COST;
        } else {
            bestCost = GestureScoringParams::WEAK_DOUBLE_LETTER_COST;
        }
        bestNextIndex = startIndex;
        bestDoubleLevel = dll;
    }

    int prevKeyId = NOT_AN_INDEX;
    float pkx = 0.0f;
    float pky = 0.0f;
    if (prevCodePoint != NOT_A_CODE_POINT) {
        prevKeyId = proximityInfo->getKeyIndexOf(prevCodePoint);
        if (prevKeyId != NOT_AN_INDEX) {
            pkx = static_cast<float>(proximityInfo->getKeyCenterXOfKeyIdG(
                    prevKeyId, NOT_A_COORDINATE, true /* isGeometric */));
            pky = static_cast<float>(proximityInfo->getKeyCenterYOfKeyIdG(
                    prevKeyId, NOT_A_COORDINATE, true /* isGeometric */));
        }
    }

    float skipPenalty = 0.0f;
    for (int j = startIndex; j < inputSize; ++j) {
        const float d2 = pInfoState->getPointToKeyByIdLength(j, keyId);

        // Shark2-style shape matching: the local turn of the stroke tells us whether a
        // nearby key is a deliberate corner (anchor it) or just lies on a fast straight
        // run (do not give it the same weight).
        float turn = 0.0f;
        if (j > 0 && j < inputSize) {
            turn = fabsf(pInfoState->getDirection(j) - pInfoState->getDirection(j - 1));
            if (turn > 2.0f * 3.14159265f) {
                turn = 0.0f; // invalid direction data
            } else if (turn > 3.14159265f) {
                turn = 2.0f * 3.14159265f - turn;
            }
        }
        const float straightness = 1.0f - std::min(
                1.0f, turn / GestureScoringParams::CORNER_TURN_THRESHOLD);

        // Keys passed through along a straight segment between sampled corners/local-minima
        // may not have their own dedicated sampled point, so test segment (j - 1, j).
        if (j >= 1) {
            const float x0 = static_cast<float>(pInfoState->getInputX(j - 1));
            const float y0 = static_cast<float>(pInfoState->getInputY(j - 1));
            const float x1 = static_cast<float>(pInfoState->getInputX(j));
            const float y1 = static_cast<float>(pInfoState->getInputY(j));
            const float dx = x1 - x0;
            const float dy = y1 - y0;
            const float segLenSq = dx * dx + dy * dy;
            if (segLenSq > 0.09f * keyWidthSq) {
                const float t = ((kx - x0) * dx + (ky - y0) * dy) / segLenSq;
                if (t >= 0.08f && t <= 0.88f) {
                    const float px = x0 + t * dx;
                    const float py = y0 + t * dy;
                    const float segDistSq =
                            ((kx - px) * (kx - px) + (ky - py) * (ky - py)) / keyWidthSq;
                    if (segDistSq <= GestureScoringParams::MAX_SEGMENT_DIST_SQ && segDistSq < d2) {
                        float dirPenalty = 0.0f;
                        if (j == startIndex && prevKeyId != NOT_AN_INDEX) {
                            const float segLen = sqrtf(segLenSq);
                            const float dot = (kx - pkx) * dx + (ky - pky) * dy;
                            if (dot < -0.15f * keyWidth * segLen) {
                                dirPenalty = GestureScoringParams::BACKWARDS_SEGMENT_PENALTY;
                            }
                        }
                        const float candCost = segDistSq * GestureScoringParams::SPATIAL_DIST_WEIGHT
                                + GestureScoringParams::PASS_THROUGH_COST
                                + GestureScoringParams::STRAIGHT_PASS_PENALTY * straightness
                                * (pInfoState->getBeelineSpeedPercentile(j) > 60 ? 1.0f : 0.0f)
                                + dirPenalty + skipPenalty;
                        if (candCost < bestCost) {
                            bestCost = candCost;
                            bestNextIndex = j;
                            bestDoubleLevel = NOT_A_DOUBLE_LETTER;
                        }
                    }
                }
            }
        }

        if (d2 <= GestureScoringParams::MAX_KEY_DIST_SQ) {
            const float rawProb = pInfoState->getProbability(j, keyId);
            const float probCost = (rawProb < 100.0f)
                    ? rawProb : GestureScoringParams::FALLBACK_NEG_LOG_PROB;
            // A sampled point that sits on a sharp turn and close to the key center is
            // strong evidence that the user intentionally visited this key.
            const float cornerBonus = (turn > GestureScoringParams::CORNER_TURN_THRESHOLD
                    && d2 <= 0.64f
                    && pInfoState->getBeelineSpeedPercentile(j) < 40)
                            ? GestureScoringParams::CORNER_ANCHOR_BONUS : 0.0f;
            const float candCost = d2 * GestureScoringParams::SPATIAL_DIST_WEIGHT
                    + probCost * GestureScoringParams::PROB_WEIGHT + skipPenalty - cornerBonus;
            if (candCost < bestCost) {
                bestCost = candCost;
                bestNextIndex = j + 1;
                bestDoubleLevel = NOT_A_DOUBLE_LETTER;
            }
        }

        const float rawSkipProb = pInfoState->getProbability(j, NOT_AN_INDEX);
        const float skipNegLog = (rawSkipProb < 100.0f) ? rawSkipProb : 1.0f;
        skipPenalty += GestureScoringParams::BASE_SKIP_POINT_COST
                + GestureScoringParams::SKIP_LOGPROB_WEIGHT * skipNegLog;
        if (skipPenalty >= bestCost || skipPenalty > GestureScoringParams::MAX_SKIP_PENALTY) {
            break;
        }
    }

    if (bestCost >= static_cast<float>(MAX_VALUE_FOR_WEIGHTING)) {
        return static_cast<float>(MAX_VALUE_FOR_WEIGHTING);
    }

    inputStateG->mNeedsToUpdateInputStateG = true;
    inputStateG->mPointerId = 0;
    inputStateG->mInputIndex = static_cast<int16_t>(bestNextIndex);
    inputStateG->mPrevCodePoint = layoutCodePoint;
    inputStateG->mTerminalDiffCost = 0.0f;
    inputStateG->mRawLength = 0.0f;
    inputStateG->mDoubleLetterLevel = bestDoubleLevel;
    return bestCost;
}

float GestureWeighting::getCompletionCost(
        const DicTraverseSession *const traverseSession, const DicNode *const dicNode) const {
    int layoutCodePoint = NOT_A_CODE_POINT;
    const int keyId = findKeyIdAndLayoutCodePoint(
            traverseSession->getProximityInfo(), dicNode->getNodeCodePoint(), &layoutCodePoint);
    if (keyId != NOT_AN_INDEX && layoutCodePoint == dicNode->getPrevCodePointG(0)) {
        return GestureScoringParams::DOUBLE_LETTER_COMPLETION_COST;
    }
    return static_cast<float>(MAX_VALUE_FOR_WEIGHTING);
}

float GestureWeighting::getTerminalInsertionCost(
        const DicTraverseSession *const traverseSession, const DicNode *const dicNode) const {
    const ProximityInfoState *const pInfoState = traverseSession->getProximityInfoState(0);
    const int n = pInfoState->size();
    const int startIdx = dicNode->getInputIndex(0);
    if (n <= 0 || startIdx >= n) {
        return 0.0f;
    }
    const float keyWidth = static_cast<float>(
            std::max(1, traverseSession->getProximityInfo()->getMostCommonKeyWidth()));
    float tailLength = 0.0f;
    for (int i = std::max(1, startIdx); i < n; ++i) {
        const float dx = static_cast<float>(pInfoState->getInputX(i) - pInfoState->getInputX(i - 1));
        const float dy = static_cast<float>(pInfoState->getInputY(i) - pInfoState->getInputY(i - 1));
        tailLength += hypotf(dx, dy) / keyWidth;
    }
    return tailLength * GestureScoringParams::TERMINAL_TAIL_LENGTH_COST
            + static_cast<float>(n - startIdx) * GestureScoringParams::TERMINAL_SKIP_POINT_COST;
}

float GestureWeighting::getTerminalLanguageCost(const DicTraverseSession *const traverseSession,
        const DicNode *const dicNode, const float dicNodeLanguageImprobability) const {
    return dicNodeLanguageImprobability * GestureScoringParams::LANGUAGE_WEIGHT;
}

ErrorTypeUtils::ErrorType GestureWeighting::getErrorType(const CorrectionType correctionType,
        const DicTraverseSession *const traverseSession, const DicNode *const parentDicNode,
        const DicNode *const dicNode) const {
    return ErrorTypeUtils::NOT_AN_ERROR;
}
} // namespace latinime
