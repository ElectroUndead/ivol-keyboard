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

#ifndef LATINIME_GESTURE_TRAVERSAL_H
#define LATINIME_GESTURE_TRAVERSAL_H

#include "defines.h"
#include "suggest/core/dicnode/dic_node.h"
#include "suggest/core/dicnode/dic_node_vector.h"
#include "suggest/core/layout/proximity_info_state.h"
#include "suggest/core/layout/proximity_info_utils.h"
#include "suggest/core/policy/traversal.h"
#include "suggest/core/session/dic_traverse_session.h"
#include "suggest/policyimpl/gesture/gesture_scoring_params.h"
#include "suggest/policyimpl/gesture/gesture_weighting.h"

namespace latinime {

class GestureTraversal : public Traversal {
 public:
    static const GestureTraversal *getInstance() { return &sInstance; }

    AK_FORCE_INLINE int getMaxPointerCount() const override {
        return MAX_POINTER_COUNT;
    }

    AK_FORCE_INLINE bool allowsErrorCorrections(const DicNode *const dicNode) const override {
        return false;
    }

    AK_FORCE_INLINE bool isOmission(const DicTraverseSession *const traverseSession,
            const DicNode *const dicNode, const DicNode *const childDicNode,
            const bool allowsErrorCorrections) const override {
        return childDicNode->canBeIntentionalOmission();
    }

    AK_FORCE_INLINE bool isSpaceSubstitutionTerminal(
            const DicTraverseSession *const traverseSession,
            const DicNode *const dicNode) const override {
        return false;
    }

    AK_FORCE_INLINE bool isSpaceOmissionTerminal(
            const DicTraverseSession *const traverseSession,
            const DicNode *const dicNode) const override {
        return false;
    }

    AK_FORCE_INLINE bool shouldDepthLevelCache(
            const DicTraverseSession *const traverseSession) const override {
        return false;
    }

    AK_FORCE_INLINE bool shouldNodeLevelCache(
            const DicTraverseSession *const traverseSession,
            const DicNode *const dicNode) const override {
        return false;
    }

    AK_FORCE_INLINE bool canDoLookAheadCorrection(
            const DicTraverseSession *const traverseSession,
            const DicNode *const dicNode) const override {
        return false;
    }

    AK_FORCE_INLINE ProximityType getProximityType(
            const DicTraverseSession *const traverseSession, const DicNode *const dicNode,
            const DicNode *const childDicNode) const override {
        const ProximityInfoState *const pInfoState = traverseSession->getProximityInfoState(0);
        const int index = dicNode->getInputIndex(0);
        if (!pInfoState->isUsed() || index < 0 || index >= pInfoState->size()) {
            return UNRELATED_CHAR;
        }
        return pInfoState->getProximityTypeG(index, childDicNode->getNodeCodePoint());
    }

    AK_FORCE_INLINE bool needsToTraverseAllUserInput() const override {
        return true;
    }

    AK_FORCE_INLINE float getMaxSpatialDistance() const override {
        return GestureScoringParams::MAX_SPATIAL_DISTANCE;
    }

    AK_FORCE_INLINE int getDefaultExpandDicNodeSize() const override {
        return DicNodeVector::DEFAULT_NODES_SIZE_FOR_OPTIMIZATION;
    }

    AK_FORCE_INLINE int getMaxCacheSize(
            const int inputSize, const float weightForLocale) const override {
        if (inputSize <= 1) {
            return GestureScoringParams::MAX_CACHE_DIC_NODE_SIZE_FOR_SINGLE_POINT;
        }
        if (weightForLocale
                < GestureScoringParams::LOCALE_WEIGHT_THRESHOLD_FOR_SMALL_CACHE_SIZE) {
            return GestureScoringParams::MAX_CACHE_DIC_NODE_SIZE_FOR_LOW_PROBABILITY_LOCALE;
        }
        return GestureScoringParams::MAX_CACHE_DIC_NODE_SIZE;
    }

    AK_FORCE_INLINE int getTerminalCacheSize() const override {
        return MAX_RESULTS;
    }

    AK_FORCE_INLINE bool isPossibleOmissionChildNode(
            const DicTraverseSession *const traverseSession, const DicNode *const parentDicNode,
            const DicNode *const dicNode) const override {
        int layoutCodePoint = NOT_A_CODE_POINT;
        const int keyId = GestureWeighting::findKeyIdAndLayoutCodePoint(
                traverseSession->getProximityInfo(), dicNode->getNodeCodePoint(), &layoutCodePoint);
        if (keyId != NOT_AN_INDEX && layoutCodePoint == parentDicNode->getPrevCodePointG(0)) {
            return true;
        }
        const ProximityType proximityType =
                getProximityType(traverseSession, parentDicNode, dicNode);
        return ProximityInfoUtils::isMatchOrProximityChar(proximityType);
    }

    AK_FORCE_INLINE bool isGoodToTraverseNextWord(
            const DicNode *const dicNode, const int probability) const override {
        return false;
    }

 private:
    DISALLOW_COPY_AND_ASSIGN(GestureTraversal);
    static const GestureTraversal sInstance;

    GestureTraversal() {}
    ~GestureTraversal() {}
};
} // namespace latinime
#endif // LATINIME_GESTURE_TRAVERSAL_H
