/*
 * Host/on-device benchmark for the native gesture decoder.
 *
 * Builds the real AOSP/LatinIME suggestion pipeline against the bundled binary
 * dictionaries and feeds it synthetic, deliberately messy swipe traces.  The
 * goal is to verify that common English/Russian words beat rare ones, that
 * corner cuts and double letters are handled, and that "ё" words can be
 * reached from the "е" key.
 *
 * The JNI environment is a tiny fake: the native decoder only uses JNI to read
 * primitive arrays and to log, none of which needs a real VM.
 */

#include <jni.h>

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <cstdlib>
#include <string>
#include <vector>

#include "defines.h"
#include "dictionary/property/ngram_context.h"
#include "dictionary/structure/dictionary_structure_with_buffer_policy_factory.h"
#include "suggest/core/dictionary/dictionary.h"
#include "suggest/core/layout/proximity_info.h"
#include "suggest/core/result/suggestion_results.h"
#include "suggest/core/session/dic_traverse_session.h"
#include "suggest/core/suggest_options.h"

using namespace latinime;

namespace {

constexpr int GRID_W = 32;
constexpr int GRID_H = 16;
constexpr int KEYBOARD_W = 1080;
constexpr int KEYBOARD_H = 480;
constexpr int MAX_TRACE_POINTS = 512;

template <typename T>
struct FakeArray {
    jsize length;
    T data[16384];
};

FakeArray<jint> gIntArrays[16];
FakeArray<jfloat> gFloatArrays[8];
int gIntArrayCount = 0;
int gFloatArrayCount = 0;

jintArray newIntArray(const std::vector<int> &values) {
    if (gIntArrayCount >= static_cast<int>(sizeof(gIntArrays) / sizeof(gIntArrays[0]))) {
        std::abort();
    }
    FakeArray<jint> *array = &gIntArrays[gIntArrayCount++];
    array->length = static_cast<jsize>(values.size());
    for (size_t i = 0; i < values.size() && i < 16384; ++i) {
        array->data[i] = values[i];
    }
    return reinterpret_cast<jintArray>(array);
}

jfloatArray newFloatArray(const std::vector<float> &values) {
    if (gFloatArrayCount >= static_cast<int>(sizeof(gFloatArrays) / sizeof(gFloatArrays[0]))) {
        std::abort();
    }
    FakeArray<jfloat> *array = &gFloatArrays[gFloatArrayCount++];
    array->length = static_cast<jsize>(values.size());
    for (size_t i = 0; i < values.size() && i < 16384; ++i) {
        array->data[i] = values[i];
    }
    return reinterpret_cast<jfloatArray>(array);
}

jsize JNICALL fakeGetArrayLength(JNIEnv *, jarray array) {
    return reinterpret_cast<FakeArray<jint> *>(array)->length;
}

void JNICALL fakeGetIntArrayRegion(JNIEnv *, jintArray array, jsize start, jsize len,
        jint *buffer) {
    FakeArray<jint> *a = reinterpret_cast<FakeArray<jint> *>(array);
    for (jsize i = 0; i < len; ++i) {
        buffer[i] = a->data[start + i];
    }
}

void JNICALL fakeGetFloatArrayRegion(JNIEnv *, jfloatArray array, jsize start, jsize len,
        jfloat *buffer) {
    FakeArray<jfloat> *a = reinterpret_cast<FakeArray<jfloat> *>(array);
    for (jsize i = 0; i < len; ++i) {
        buffer[i] = a->data[start + i];
    }
}

void JNICALL fakeSetIntArrayRegion(JNIEnv *, jintArray array, jsize start, jsize len,
        const jint *buffer) {
    FakeArray<jint> *a = reinterpret_cast<FakeArray<jint> *>(array);
    for (jsize i = 0; i < len; ++i) {
        a->data[start + i] = buffer[i];
    }
}

void JNICALL fakeSetFloatArrayRegion(JNIEnv *, jfloatArray array, jsize start, jsize len,
        const jfloat *buffer) {
    FakeArray<jfloat> *a = reinterpret_cast<FakeArray<jfloat> *>(array);
    for (jsize i = 0; i < len; ++i) {
        a->data[start + i] = buffer[i];
    }
}

jclass JNICALL fakeFindClass(JNIEnv *, const char *) {
    return nullptr; // Off-device: logging is optional.
}

void JNICALL fakeExceptionClear(JNIEnv *) {}

JNINativeInterface gJniFunctions;
JNIEnv gEnv;

void initFakeJni() {
    std::memset(&gJniFunctions, 0, sizeof(gJniFunctions));
    gJniFunctions.GetArrayLength = fakeGetArrayLength;
    gJniFunctions.GetIntArrayRegion = fakeGetIntArrayRegion;
    gJniFunctions.GetFloatArrayRegion = fakeGetFloatArrayRegion;
    gJniFunctions.SetIntArrayRegion = fakeSetIntArrayRegion;
    gJniFunctions.SetFloatArrayRegion = fakeSetFloatArrayRegion;
    gJniFunctions.FindClass = fakeFindClass;
    gJniFunctions.ExceptionClear = fakeExceptionClear;
    std::memset(&gEnv, 0, sizeof(gEnv));
    gEnv.functions = &gJniFunctions;
}

struct Key {
    int code;
    int x;
    int y;
    int width;
    int height;
};

struct Point {
    int x;
    int y;
};

// Physical QWERTY positions; Cyrillic uses the same positional mapping as the
// app's Russian keyboard (Й on Q, Ф on A, Я on Z, Ё on the backtick key).
std::vector<Key> makeKeyboard(bool russian) {
    static const char *const en[] = {
        "qwertyuiop", "asdfghjkl", "zxcvbnm"
    };
    static const char *const ru[] = {
        "йцукенгшщз", "фывапролдж", "ячсмитьбю"
    };
    static const int ruCodes[][10] = {
        {0x0439, 0x0446, 0x0443, 0x043A, 0x0435, 0x043D, 0x0433, 0x0448, 0x0449, 0x0437},
        {0x0444, 0x044B, 0x0432, 0x0430, 0x043F, 0x0440, 0x043E, 0x043B, 0x0434},
        {0x044F, 0x0447, 0x0441, 0x043C, 0x0438, 0x0442, 0x044C}
    };
    std::vector<Key> keys;
    const int counts[3] = {10, 9, 7};
    for (int row = 0; row < 3; ++row) {
        const int y = 70 + row * 120;
        const int startX = 40 + row * 50;
        for (int i = 0; i < counts[row]; ++i) {
            int code;
            if (russian) {
                code = ruCodes[row][i];
            } else {
                code = static_cast<unsigned char>(en[row][i]);
            }
            keys.push_back({code, startX + i * 100, y, 90, 80});
        }
    }
    if (russian) {
        keys.push_back({0x0451, 0, 70, 90, 80}); // ё
    } else {
        keys.push_back({'\'', 940, 310, 90, 80});
        keys.push_back({',', 940 + 50, 310, 90, 80});
        keys.push_back({'.', 940 + 100, 310, 90, 80});
    }
    keys.push_back({' ', 540, 420, 500, 80});
    return keys;
}

ProximityInfo *createProximityInfo(const std::vector<Key> &keys) {
    std::vector<int> proximityChars(GRID_W * GRID_H * MAX_PROXIMITY_CHARS_SIZE, 0);
    const int cellW = KEYBOARD_W / GRID_W;
    const int cellH = KEYBOARD_H / GRID_H;
    for (int gy = 0; gy < GRID_H; ++gy) {
        for (int gx = 0; gx < GRID_W; ++gx) {
            const int cx = gx * cellW + cellW / 2;
            const int cy = gy * cellH + cellH / 2;
            std::vector<std::pair<int, int>> nearest;
            for (size_t k = 0; k < keys.size(); ++k) {
                const int dx = (keys[k].x + keys[k].width / 2) - cx;
                const int dy = (keys[k].y + keys[k].height / 2) - cy;
                nearest.push_back({dx * dx + dy * dy, static_cast<int>(k)});
            }
            std::sort(nearest.begin(), nearest.end());
            int *cell = &proximityChars[(gy * GRID_W + gx) * MAX_PROXIMITY_CHARS_SIZE];
            for (int i = 0; i < MAX_PROXIMITY_CHARS_SIZE; ++i) {
                cell[i] = keys[nearest[std::min(i, static_cast<int>(nearest.size()) - 1)].second].code;
            }
        }
    }
    std::vector<int> xs, ys, ws, hs, codes;
    std::vector<float> sweetX, sweetY, radii;
    for (const Key &key : keys) {
        xs.push_back(key.x);
        ys.push_back(key.y);
        ws.push_back(key.width);
        hs.push_back(key.height);
        codes.push_back(key.code);
        sweetX.push_back(static_cast<float>(key.x + key.width / 2));
        sweetY.push_back(static_cast<float>(key.y + key.height / 2));
        radii.push_back(0.0f);
    }
    return new ProximityInfo(&gEnv, KEYBOARD_W, KEYBOARD_H, GRID_W, GRID_H, 90, 80,
            newIntArray(proximityChars), static_cast<int>(keys.size()), newIntArray(xs),
            newIntArray(ys), newIntArray(ws), newIntArray(hs), newIntArray(codes),
            newFloatArray(sweetX), newFloatArray(sweetY), newFloatArray(radii));
}

int utf8ToCodePoint(const std::string &word, size_t *index) {
    const unsigned char first = static_cast<unsigned char>(word[*index]);
    int result = first;
    int extra = 0;
    if (first < 0x80) {
        extra = 0;
    } else if ((first & 0xE0) == 0xC0) {
        result = first & 0x1F;
        extra = 1;
    } else if ((first & 0xF0) == 0xE0) {
        result = first & 0x0F;
        extra = 2;
    } else {
        result = first & 0x07;
        extra = 3;
    }
    ++(*index);
    for (int i = 0; i < extra && *index < word.size(); ++i) {
        result = (result << 6) | (static_cast<unsigned char>(word[(*index)++]) & 0x3F);
    }
    return result;
}

std::string codePointToUtf8(int codePoint) {
    std::string out;
    if (codePoint < 0x80) {
        out.push_back(static_cast<char>(codePoint));
    } else if (codePoint < 0x800) {
        out.push_back(static_cast<char>(0xC0 | (codePoint >> 6)));
        out.push_back(static_cast<char>(0x80 | (codePoint & 0x3F)));
    } else {
        out.push_back(static_cast<char>(0xE0 | (codePoint >> 12)));
        out.push_back(static_cast<char>(0x80 | ((codePoint >> 6) & 0x3F)));
        out.push_back(static_cast<char>(0x80 | (codePoint & 0x3F)));
    }
    return out;
}

std::vector<int> wordCodePoints(const std::string &word) {
    std::vector<int> result;
    size_t index = 0;
    while (index < word.size()) {
        result.push_back(utf8ToCodePoint(word, &index));
    }
    return result;
}

const Key *findKey(const std::vector<Key> &keys, int codePoint) {
    for (const Key &key : keys) {
        if (key.code == codePoint) {
            return &key;
        }
    }
    return nullptr;
}

// Generate a swipe trace: jittered key centers, corner cuts toward the chord
// between neighbors, and fast straight segments that pass over nearby keys.
std::vector<Point> makeTrace(const std::string &word, const std::vector<Key> &keys,
        bool russian, unsigned *seed, int style) {
    std::vector<int> codePoints = wordCodePoints(word);
    std::vector<Point> centers;
    for (int cp : codePoints) {
        if (russian && cp == 0x0435) {
            // "ё" words are swiped through the Е key, as requested.
            const Key *key = findKey(keys, cp);
            if (key) centers.push_back({key->x + key->width / 2, key->y + key->height / 2});
            continue;
        }
        if (cp == '-' || cp == '\'' || cp == ' ') {
            continue; // Hyphen/apostrophe/space are not separate gesture stops.
        }
        const Key *key = findKey(keys, cp);
        if (!key && russian && cp >= 0x410 && cp <= 0x44F) {
            key = findKey(keys, cp + 0x20); // uppercase -> lowercase
        }
        if (!key && !russian && cp >= 'A' && cp <= 'Z') {
            key = findKey(keys, cp + 0x20);
        }
        if (!key) {
            continue;
        }
        centers.push_back({key->x + key->width / 2, key->y + key->height / 2});
    }
    const bool perfect = std::getenv("TEST_GESTURE_PERFECT") != nullptr;
    std::vector<Point> trace;
    auto rnd = [seed]() {
        *seed = *seed * 1103515245u + 12345u;
        return static_cast<int>((*seed >> 16) & 0xFF) - 128;
    };
    // Real gestures produce dense samples (~every 10-20 px). Build a polyline
    // through slightly-missed key centers, then resample it densely.
    std::vector<Point> stops;
    for (size_t i = 0; i < centers.size(); ++i) {
        Point point = centers[i];
        const bool isEnd = (i == 0 || i + 1 == centers.size());
        if (!perfect) {
            const int jitterX = isEnd ? 12 : (style % 2 == 0 ? 22 : 32);
            point.x += ((rnd() & 0xFF) % jitterX) - jitterX / 2;
            point.y += ((rnd() & 0xFF) % 20) - 10;
        }
        if (!isEnd && !perfect) {
            // Bounded corner cut: keep the stop inside its key.
            const float chordX = static_cast<float>(centers[i - 1].x + centers[i + 1].x) / 2.0f;
            const float chordY = static_cast<float>(centers[i - 1].y + centers[i + 1].y) / 2.0f;
            const float dx = chordX - point.x;
            const float dy = chordY - point.y;
            const float len = std::sqrt(dx * dx + dy * dy);
            if (len > 0.001f) {
                const float maxCut = style == 2 ? 14.0f : 7.0f;
                const float cut = std::min(len * 0.1f, maxCut);
                point.x += static_cast<int>(dx * cut / len);
                point.y += static_cast<int>(dy * cut / len);
            }
        }
        // Double letters land on the same key. Nudge the second stop slightly so
        // the sampler keeps two distinct points instead of collapsing them.
        if (i > 0 && point.x == stops.back().x && point.y == stops.back().y) {
            point.x += (i % 2 == 0) ? 8 : -8;
            point.y += 6;
        }
        stops.push_back(point);
    }
    if (stops.empty()) return trace;
    const float step = style % 2 == 0 ? 14.0f : 20.0f;
    for (size_t i = 0; i + 1 < stops.size(); ++i) {
        const float ax = static_cast<float>(stops[i].x);
        const float ay = static_cast<float>(stops[i].y);
        const float bx = static_cast<float>(stops[i + 1].x);
        const float by = static_cast<float>(stops[i + 1].y);
        const float len = std::sqrt((bx - ax) * (bx - ax) + (by - ay) * (by - ay));
        const int count = std::max(1, static_cast<int>(len / step));
        for (int s = 0; s < count && trace.size() < MAX_TRACE_POINTS - 4; ++s) {
            const float t = static_cast<float>(s) / count;
            Point p;
            p.x = static_cast<int>(ax + (bx - ax) * t);
            p.y = static_cast<int>(ay + (by - ay) * t);
            if (!perfect) {
                const float bow = (style % 3 == 1 ? 10.0f : 4.0f);
                p.y += static_cast<int>(std::sin(t * 3.14159f) * bow);
                p.x += ((rnd() & 0xFF) % 7) - 3;
                p.y += ((rnd() & 0xFF) % 7) - 3;
            }
            trace.push_back(p);
        }
    }
    trace.push_back(stops.back());
    return trace;
}

struct TestCase {
    const char *language;
    const char *word;
    const char *expected;
};

const TestCase TEST_CASES[] = {
    {"en", "hi", "hi"}, {"en", "we", "we"}, {"en", "go", "go"},
    {"en", "no", "no"}, {"en", "you", "you"},
    {"en", "hello", "hello"}, {"en", "world", "world"},
    {"en", "typing", "typing"}, {"en", "swipe", "swipe"},
    {"en", "keyboard", "keyboard"}, {"en", "better", "better"},
    {"en", "letter", "letter"}, {"en", "coffee", "coffee"},
    {"en", "balloon", "balloon"}, {"en", "dont", "don't"},
    {"en", "cant", "can't"}, {"en", "quick", "quick"},
    {"en", "brown", "brown"}, {"en", "gesture", "gesture"},
    {"en", "space", "space"}, {"en", "please", "please"},
    {"en", "small", "small"}, {"en", "still", "still"},
    {"en", "all", "all"}, {"en", "good", "good"},
    {"ru", "привет", "привет"}, {"ru", "мир", "мир"},
    {"ru", "клавиатура", "клавиатура"}, {"ru", "жест", "жест"},
    {"ru", "рассвет", "рассвет"}, {"ru", "всетаки", "всё-таки"},
    {"ru", "чтото", "что-то"}, {"ru", "изза", "из-за"},
    {"ru", "хорошо", "хорошо"}, {"ru", "язык", "язык"},
    {"ru", "солнце", "солнце"}, {"ru", "москва", "москва"},
    {"ru", "просто", "просто"}, {"ru", "снова", "снова"},
    {"ru", "который", "который"}, {"ru", "лли", "лли"},
    {"ru", "ссс", "ссс"}, {"ru", "нн", "нн"},
    {"ru", "мама", "мама"}, {"ru", "папа", "папа"},
};

int fileSize(const char *path) {
    FILE *file = std::fopen(path, "rb");
    if (!file) return 0;
    std::fseek(file, 0, SEEK_END);
    const int size = static_cast<int>(std::ftell(file));
    std::fclose(file);
    return size;
}

Dictionary *loadDictionary(const char *path) {
    const int size = fileSize(path);
    if (size <= 0) {
        std::fprintf(stderr, "Cannot open dictionary: %s\n", path);
        return nullptr;
    }
    auto policy = DictionaryStructureWithBufferPolicyFactory::newPolicyForExistingDictFile(
            path, 0, size, false);
    if (!policy) {
        std::fprintf(stderr, "Cannot load dictionary policy: %s\n", path);
        return nullptr;
    }
    return new Dictionary(&gEnv, std::move(policy));
}

int runCase(Dictionary *dictionary, ProximityInfo *proximityInfo, const TestCase &test,
        unsigned *seed, int style, std::string *topWords, int topWordsCapacity) {
    const std::vector<Key> keys = makeKeyboard(std::strcmp(test.language, "ru") == 0);
    const std::vector<Point> trace = makeTrace(test.word, keys,
            std::strcmp(test.language, "ru") == 0, seed, style);
    if (trace.size() < 2) {
        return 0;
    }
    std::vector<int> xs, ys, times, pointerIds;
    int time = 1000;
    for (const Point &point : trace) {
        xs.push_back(point.x);
        ys.push_back(point.y);
        times.push_back(time);
        pointerIds.push_back(0);
        time += style % 2 == 0 ? 8 : 6; // fast swipes
    }
    // ProximityInfo copied its arrays on construction; the scratch arrays below
    // can safely reuse the fake slots for every case.
    gIntArrayCount = 0;
    gFloatArrayCount = 0;
    const int options[] = {1, 0, 0, 0, 1000};
    const SuggestOptions suggestOptions(options, 5);
    NgramContext ngramContext;
    void *sessionMemory = DicTraverseSession::getSessionInstance(
            &gEnv, nullptr, fileSize("/data/local/tmp/main_en.dict"));
    auto *session = static_cast<DicTraverseSession *>(sessionMemory);
    session->init(dictionary, &ngramContext, &suggestOptions);
    static int emptyInputCodePoints[1] = {0};
    const int inputSize = static_cast<int>(xs.size());
    // For gesture input, inputSize is the number of touch points; the code-point
    // array stays empty (the decoder reads the trace from the proximity state).
    session->setupForGetSuggestions(proximityInfo, emptyInputCodePoints, inputSize, xs.data(),
            ys.data(), times.data(), pointerIds.data(), 4.0f, 1);
    if (std::getenv("TEST_GESTURE_DEBUG") && std::strcmp(test.word, "hello") == 0 && style == 0) {
        const ProximityInfoState *state = session->getProximityInfoState(0);
        std::fprintf(stderr, "DEBUG sampled coords:");
        for (int k = 0; k < state->size(); ++k) {
            std::fprintf(stderr, " (%d,%d)", state->getInputX(k), state->getInputY(k));
        }
        std::fprintf(stderr, "\n");
        std::fprintf(stderr, "DEBUG word=%s rawPoints=%zu sampled=%d first=(%d,%d) last=(%d,%d)\n",
                test.word, trace.size(), state->size(), xs.front(), ys.front(), xs.back(),
                ys.back());
        for (size_t i = 0; i < trace.size(); ++i) {
            std::fprintf(stderr, "DEBUG raw[%zu]=(%d,%d) t=%d\n", i, trace[i].x, trace[i].y,
                    times[i]);
        }
        for (int i = 0; i < state->size(); ++i) {
            std::fprintf(stderr, "DEBUG sampled[%d] len(q)=%f\n", i,
                    state->getPointToKeyByIdLength(i, proximityInfo->getKeyIndexOf('q')));
        }
        // Replicate the decoder's local-minimum sampling to see which points survive.
        {
            using Map = std::unordered_map<int, float>;
            Map nearMaps[3];
            int cur = 0, prev = 1, prevPrev = 2;
            std::vector<Point> sampled;
            const int keyCount = proximityInfo->getKeyCount();
            for (size_t i = 0; i < trace.size(); ++i) {
                Map m;
                for (int k = 0; k < keyCount; ++k) {
                    const float d = proximityInfo->getNormalizedSquaredDistanceFromCenterFloatG(
                            k, trace[i].x, trace[i].y, true);
                    if (d < 2.0f) m[k] = d;
                }
                nearMaps[cur] = m;
                bool popped = false;
                if (sampled.size() > 1) {
                    bool localMin = false;
                    for (const auto &entry : nearMaps[prev]) {
                        const auto pp = nearMaps[prevPrev].find(entry.first);
                        const auto c = nearMaps[cur].find(entry.first);
                        const bool ppNear = pp == nearMaps[prevPrev].end()
                                || pp->second > entry.second + 0.01f;
                        const bool cNear = c == nearMaps[cur].end()
                                || c->second > entry.second + 0.01f;
                        if (ppNear && cNear) { localMin = true; break; }
                    }
                    if (!localMin) {
                        sampled.pop_back();
                        popped = true;
                    }
                }
                sampled.push_back(trace[i]);
                if (popped) {
                    const int t = prev; prev = cur; cur = t;
                } else {
                    const int t = prevPrev; prevPrev = prev; prev = cur; cur = t;
                }
                std::fprintf(stderr, "DEBUG sim i=%zu sampled=%zu popped=%d\n", i,
                        sampled.size(), popped ? 1 : 0);
            }
        }
        int probable[MAX_WORD_LENGTH] = {0};
        state->getMostProbableString(probable);
        std::fprintf(stderr, "DEBUG probable codepoints:");
        for (int cp : probable) {
            if (!cp) break;
            std::fprintf(stderr, " %d", cp);
        }
        std::fprintf(stderr, "\n");
    }

    FakeArray<jint> *outCodePoints = &gIntArrays[gIntArrayCount++];
    outCodePoints->length = MAX_WORD_LENGTH * MAX_RESULTS;
    FakeArray<jint> *outCount = &gIntArrays[gIntArrayCount++];
    outCount->length = 1;
    FakeArray<jint> *outScores = &gIntArrays[gIntArrayCount++];
    outScores->length = MAX_RESULTS;
    FakeArray<jint> *outSpaceIndices = &gIntArrays[gIntArrayCount++];
    outSpaceIndices->length = MAX_RESULTS;
    FakeArray<jint> *outTypes = &gIntArrays[gIntArrayCount++];
    outTypes->length = MAX_RESULTS;
    FakeArray<jint> *outAutoCommit = &gIntArrays[gIntArrayCount++];
    outAutoCommit->length = 1;
    FakeArray<jfloat> *outWeight = &gFloatArrays[gFloatArrayCount++];
    outWeight->length = 1;
    SuggestionResults results(MAX_RESULTS);
    dictionary->getSuggestions(proximityInfo, session, xs.data(), ys.data(), times.data(),
            pointerIds.data(), emptyInputCodePoints, inputSize, &ngramContext, &suggestOptions,
            1.0f, &results);
    results.outputSuggestions(&gEnv, reinterpret_cast<jintArray>(outCount),
            reinterpret_cast<jintArray>(outCodePoints), reinterpret_cast<jintArray>(outScores),
            reinterpret_cast<jintArray>(outSpaceIndices), reinterpret_cast<jintArray>(outTypes),
            reinterpret_cast<jintArray>(outAutoCommit),
            reinterpret_cast<jfloatArray>(outWeight));
    const int count = std::min(outCount->data[0], MAX_RESULTS);
    if (std::getenv("TEST_GESTURE_DEBUG") && std::strcmp(test.word, "hello") == 0 && style == 0) {
        std::fprintf(stderr, "DEBUG scores:");
        for (int i = 0; i < count; ++i) std::fprintf(stderr, " %d", outScores->data[i]);
        std::fprintf(stderr, "\n");
    }
    // Native outputSuggestions() emits the min-heap's top (worst score) first.
    // The app re-sorts by score descending in Java SuggestionResults (TreeSet),
    // so mirror that ordering here before evaluating top-1/top-3.
    struct Entry { int score; int length; int index; };
    std::vector<Entry> entries;
    for (int i = 0; i < count; ++i) {
        int length = 0;
        while (length < MAX_WORD_LENGTH
                && outCodePoints->data[i * MAX_WORD_LENGTH + length] != 0) {
            ++length;
        }
        entries.push_back({outScores->data[i], length, i});
    }
    std::sort(entries.begin(), entries.end(), [](const Entry &a, const Entry &b) {
        if (a.score != b.score) return a.score > b.score;
        return a.length < b.length;
    });
    const int outputCount = std::min(count, topWordsCapacity);
    for (int i = 0; i < outputCount; ++i) {
        std::string word;
        const int base = entries[i].index * MAX_WORD_LENGTH;
        for (int j = 0; j < MAX_WORD_LENGTH; ++j) {
            const int cp = outCodePoints->data[base + j];
            if (cp == 0) break;
            word += codePointToUtf8(cp);
        }
        topWords[i] = word;
    }
    DicTraverseSession::releaseSessionInstance(session);
    return outputCount;
}

} // namespace

int main(int argc, char **argv) {
    initFakeJni();
    const char *enPath = argc > 1 ? argv[1] : "/data/local/tmp/main_en.dict";
    const char *ruPath = argc > 2 ? argv[2] : "/data/local/tmp/main_ru.dict";
    Dictionary *enDictionary = loadDictionary(enPath);
    Dictionary *ruDictionary = loadDictionary(ruPath);
    if (!enDictionary || !ruDictionary) {
        return 2;
    }
    if (std::getenv("TEST_GESTURE_DICTCHECK")) {
        const char *words[] = {"hello", "world", "he'll", "better", "letter", nullptr};
        for (int i = 0; words[i]; ++i) {
            std::vector<int> cps = wordCodePoints(words[i]);
            const int prob = enDictionary->getProbability(
                    CodePointArrayView(cps.data(), static_cast<int>(cps.size())));
            std::fprintf(stderr, "DICTCHECK en %s prob=%d\n", words[i], prob);
        }
        const char *ruWords[] = {"привет", "мир", "всё-таки", nullptr};
        for (int i = 0; ruWords[i]; ++i) {
            std::vector<int> cps = wordCodePoints(ruWords[i]);
            const int prob = ruDictionary->getProbability(
                    CodePointArrayView(cps.data(), static_cast<int>(cps.size())));
            std::fprintf(stderr, "DICTCHECK ru %s prob=%d\n", ruWords[i], prob);
        }
    }
    ProximityInfo *enProximity = createProximityInfo(makeKeyboard(false));
    ProximityInfo *ruProximity = createProximityInfo(makeKeyboard(true));

    int top1 = 0;
    int top3 = 0;
    int misses = 0;
    unsigned seed = 20261129u;
    const int caseCount = static_cast<int>(sizeof(TEST_CASES) / sizeof(TEST_CASES[0]));
    for (int i = 0; i < caseCount; ++i) {
        const TestCase &test = TEST_CASES[i];
        const bool russian = std::strcmp(test.language, "ru") == 0;
        Dictionary *dictionary = russian ? ruDictionary : enDictionary;
        ProximityInfo *proximity = russian ? ruProximity : enProximity;
        for (int style = 0; style < 3; ++style) {
            std::string topWords[10];
            const int count = runCase(dictionary, proximity, test, &seed, style, topWords, 10);
            bool found = false;
            int rank = -1;
            for (int j = 0; j < count && j < 10; ++j) {
                if (topWords[j] == test.expected) {
                    found = true;
                    rank = j;
                    break;
                }
            }
            if (rank == 0) ++top1;
            if (rank >= 0 && rank < 3) ++top3; else ++misses;
            std::printf("%2d/%d %-6s %-12s style=%d -> ",
                    i + 1, caseCount, test.language, test.word, style);
            for (int j = 0; j < count && j < 10; ++j) {
                std::printf("%s%s", j ? " | " : "", topWords[j].c_str());
            }
            std::printf("  [%s]\n", found ? (rank == 0 ? "TOP1" : "TOP3") : "MISS");
        }
    }
    std::printf("TOTAL cases=%d styles=%d top1=%d top3=%d misses=%d\n",
            caseCount, caseCount * 3, top1, top3, misses);
    return 0;
}
