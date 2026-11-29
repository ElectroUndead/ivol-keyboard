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

#ifndef LATINIME_GESTURE_WEIGHTING_H
#define LATINIME_GESTURE_WEIGHTING_H

#include "defines.h"
#include "suggest/core/dicnode/dic_node_utils.h"
#include "suggest/core/dictionary/error_type_utils.h"
#include "suggest/core/policy/weighting.h"
#include "suggest/core/session/dic_traverse_session.h"
#include "suggest/policyimpl/gesture/gesture_scoring_params.h"

namespace latinime {

class DicNode;
struct DicNode_InputStateG;
class DicTraverseSession;
class MultiBigramMap;
class ProximityInfo;

class GestureWeighting : public Weighting {
 public:
    static const GestureWeighting *getInstance() { return &sInstance; }

    static int findKeyIdAndLayoutCodePoint(const ProximityInfo *const proximityInfo,
            const int codePoint, int *const outLayoutCodePoint);

 protected:
    float getTerminalSpatialCost(const DicTraverseSession *const traverseSession,
            const DicNode *const dicNode) const override;

    float getOmissionCost(
            const DicNode *const parentDicNode, const DicNode *const dicNode) const override;

    float getMatchedCost(const DicTraverseSession *const traverseSession,
            const DicNode *const dicNode, DicNode_InputStateG *inputStateG) const override;

    bool isProximityDicNode(const DicTraverseSession *const traverseSession,
            const DicNode *const dicNode) const override {
        return false;
    }

    float getTranspositionCost(const DicTraverseSession *const traverseSession,
            const DicNode *const parentDicNode, const DicNode *const dicNode) const override {
        return static_cast<float>(MAX_VALUE_FOR_WEIGHTING);
    }

    float getInsertionCost(const DicTraverseSession *const traverseSession,
            const DicNode *const parentDicNode, const DicNode *const dicNode) const override {
        return static_cast<float>(MAX_VALUE_FOR_WEIGHTING);
    }

    float getSpaceOmissionCost(const DicTraverseSession *const traverseSession,
            const DicNode *const dicNode, DicNode_InputStateG *const inputStateG) const override {
        return static_cast<float>(MAX_VALUE_FOR_WEIGHTING);
    }

    // Gestures must use the language model as well as the spatial model, otherwise rare
    // strings that happen to pass closer to the touch points beat common words. The bigram
    // context is the strongest available signal for multi-word swipes, so enable it here
    // (it used to be disabled with MAX_VALUE_FOR_WEIGHTING).
    float getNewWordBigramLanguageCost(const DicTraverseSession *const traverseSession,
            const DicNode *const dicNode, MultiBigramMap *const multiBigramMap) const override {
        if (!traverseSession || !dicNode || !multiBigramMap
                || !traverseSession->getDictionaryStructurePolicy()) {
            return static_cast<float>(MAX_VALUE_FOR_WEIGHTING);
        }
        return DicNodeUtils::getBigramNodeImprobability(
                traverseSession->getDictionaryStructurePolicy(), dicNode, multiBigramMap)
                * GestureScoringParams::LANGUAGE_WEIGHT;
    }

    float getCompletionCost(const DicTraverseSession *const traverseSession,
            const DicNode *const dicNode) const override;

    float getTerminalInsertionCost(const DicTraverseSession *const traverseSession,
            const DicNode *const dicNode) const override;

    float getTerminalLanguageCost(const DicTraverseSession *const traverseSession,
            const DicNode *const dicNode, float dicNodeLanguageImprobability) const override;

    AK_FORCE_INLINE bool needsToNormalizeCompoundDistance() const override {
        return false;
    }

    AK_FORCE_INLINE float getAdditionalProximityCost() const override {
        return static_cast<float>(MAX_VALUE_FOR_WEIGHTING);
    }

    AK_FORCE_INLINE float getSubstitutionCost() const override {
        return static_cast<float>(MAX_VALUE_FOR_WEIGHTING);
    }

    AK_FORCE_INLINE float getSpaceSubstitutionCost(
            const DicTraverseSession *const traverseSession,
            const DicNode *const dicNode) const override {
        return static_cast<float>(MAX_VALUE_FOR_WEIGHTING);
    }

    ErrorTypeUtils::ErrorType getErrorType(const CorrectionType correctionType,
            const DicTraverseSession *const traverseSession, const DicNode *const parentDicNode,
            const DicNode *const dicNode) const override;

 private:
    DISALLOW_COPY_AND_ASSIGN(GestureWeighting);
    static const GestureWeighting sInstance;

    GestureWeighting() {}
    ~GestureWeighting() {}
};
} // namespace latinime
#endif // LATINIME_GESTURE_WEIGHTING_H
