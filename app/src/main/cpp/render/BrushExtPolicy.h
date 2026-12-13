// 0.3.0: расширенные параметры кисти (свои кисти): разбор упакованного массива из Kotlin (BrushGpu.pack), режимы
// смешивания штриха со слоем, проверка текстур кончика/узора и выбор вытесняемой текстуры кэша. Чистые правила без GL -
// проверяются нативным тестом в CI (BrushExtPolicyTest), Paint.cpp только переводит их в вызовы GL.
#pragma once

#include <cmath>
#include <cstdint>
#include <vector>

namespace vt {
namespace brushext {

// Порядок полей - как в BrushGpu.kt (менять только вместе).
enum Field : int {
    kTipStrength = 0,    // 0 - кончика нет (круг/квадрат как раньше)
    kShapeSmoothing,     // 0 - жёсткий порог маски кончика, 1 - плавная маска
    kType,               // 0 - моно, 1 - акварель, 2 - двойная, 3 - обводка (0.8.17)
    kBlend,              // 0 - обычный, 1 - сложение, 2 - экран, 3 - позади
    kPatMode,            // 0 - узора нет, 1 - на холсте, 2 - в штампе
    kPatStrength,
    kPatLower,
    kPatScale,
    kPatAngle,           // радианы
    kPatOffX,
    kPatOffY,
    kPatSmoothing,
    kHsv,                // 1 - у штампов есть разброс цвета (HSV в шейдере)
    kOutlineRing,        // 0.8.17: «Обводка» - доля радиуса под тёмную кайму (0.05..0.9)
    kOutlineDark,        // 0.8.17: насколько кайма темнее цвета кисти (0..1)
    kGrainSlab,          // 0.8.18: зерно «вдоль штриха» - полуширина полосы ближайших штампов (доля радиуса; 0 - нет)
    kAux,                // 0.8.19: 1 - штампы несут путь штриха (поле 6) и нажим (поле 7) вместо сдвигов цвета
    kPressureGrain,      // 0.8.19: «Нажим → зерно» 0..1 - слабый нажим рассыпает зерно, сильный насыщает
    kGrainShade,         // 0.8.19: «Объём текстуры» 0..1 - впадины зерна темнее цвета кисти
    kHatchSpacing,       // 0.8.19: базовый интервал кисти (шаг штампов для штриховки «║»)
    kCount = 20
};

constexpr int kMaxSide = 256;   // как BrushTextures.MAX_SIDE
constexpr int kMinSide = 4;
constexpr int kCacheMax = 24;   // текстур кончиков/узоров в GPU (по 64 КБ максимум)

struct Ext {
    float tipStrength = 0.f;
    float shapeSmoothing = 1.f;
    int type = 0;
    int blend = 0;
    int patMode = 0;
    float patStrength = 1.f, patLower = 0.f, patScale = 1.f, patAngle = 0.f, patOffX = 0.f, patOffY = 0.f, patSmoothing = 1.f;
    int hsv = 0;
    float outlineRing = 0.32f, outlineDark = 0.5f;
    float grainSlab = 0.f;
    int aux = 0;
    float pressureGrain = 0.f, grainShade = 0.f, hatchSpacing = 0.f;
};

constexpr int kTypeOutline = 3;

inline float clampf(float v, float lo, float hi, float def) {
    if (!std::isfinite(v)) return def;
    return v < lo ? lo : (v > hi ? hi : v);
}
inline float clamp01(float v) { return v < 0.f ? 0.f : (v > 1.f ? 1.f : v); }
inline int clampi(float v, int lo, int hi) {
    if (!std::isfinite(v)) return lo;
    const int i = static_cast<int>(std::lround(v));
    return i < lo ? lo : (i > hi ? hi : i);
}

// Массив короче kCount или null - значения по умолчанию (кисть как в 0.2). NaN/выход за пределы - в допустимое.
inline Ext unpack(const float* v, int n) {
    Ext e;
    if (!v || n < kCount) return e;
    e.tipStrength = clampf(v[kTipStrength], 0.f, 1.f, 0.f);
    e.shapeSmoothing = clampf(v[kShapeSmoothing], 0.f, 1.f, 1.f);
    e.type = clampi(v[kType], 0, kTypeOutline);
    e.blend = clampi(v[kBlend], 0, 3);
    e.patMode = clampi(v[kPatMode], 0, 2);
    e.patStrength = clampf(v[kPatStrength], 0.f, 1.f, 1.f);
    e.patLower = clampf(v[kPatLower], 0.f, 1.f, 0.f);
    e.patScale = clampf(v[kPatScale], 0.1f, 10.f, 1.f);
    e.patAngle = clampf(v[kPatAngle], -6.2832f, 6.2832f, 0.f);
    e.patOffX = clampf(v[kPatOffX], -4096.f, 4096.f, 0.f);
    e.patOffY = clampf(v[kPatOffY], -4096.f, 4096.f, 0.f);
    e.patSmoothing = clampf(v[kPatSmoothing], 0.f, 1.f, 1.f);
    e.hsv = clampi(v[kHsv], 0, 1);
    e.outlineRing = clampf(v[kOutlineRing], 0.05f, 0.9f, 0.32f);
    e.outlineDark = clampf(v[kOutlineDark], 0.f, 1.f, 0.5f);
    e.grainSlab = clampf(v[kGrainSlab], 0.f, 2.f, 0.f);
    e.aux = clampi(v[kAux], 0, 1);
    e.pressureGrain = clampf(v[kPressureGrain], 0.f, 1.f, 0.f);
    e.grainShade = clampf(v[kGrainShade], 0.f, 1.f, 0.f);
    e.hatchSpacing = clampf(v[kHatchSpacing], 0.f, 3.f, 0.f);
    if (e.hsv == 1) e.aux = 0;   // поля 6-8 заняты сдвигами цвета
    return e;
}

// ---- 0.8.19: зерно по пути штриха и процедурные штриховки (GrainGl.kt) ----
constexpr int kGrainStroke = 5, kHatchAlong = 6, kHatchAcross = 7, kHatchCross = 8;

// Режим зерна для шейдера: режимам по пути штриха нужны путь и нажим в штампах; без них (старый Kotlin, разброс
// цвета) - режимы 0.8.18: волокна и «═» - полосой вдоль штриха (4), «║» и перекрёстная - на холсте (3).
inline int effectiveGrainMode(int mode, int aux) {
    if (mode < kGrainStroke || mode > kHatchCross) return mode < 0 ? 0 : mode;
    if (aux) return mode;
    return (mode == kGrainStroke || mode == kHatchAlong) ? 4 : 3;
}

// Модель «Нажим → зерно» (та же формула в kDabFrag): g - зерно 0..1 после контраста, pressure - нажим, k - сила,
// shape - форма штампа 0..1 (к краю штампа зерно рассыпается сильнее). Слабый нажим: краска только на «вершинах»
// зерна; сильный: впадины частично заполняются (насыщеннее).
inline float grainPressure(float g, float pressure, float k, float shape) {
    const float pr = clamp01(pressure);
    const float kk = clamp01(k);
    const float crumb = kk * clamp01((1.f - pr) + (1.f - clamp01(shape)) * 0.6f);
    const float lo = 0.6f * crumb;
    const float hi = lo + (1.f - 0.7f * crumb);
    float v = clamp01((g - lo) / (hi - lo));
    v = v + (1.f - v) * (0.4f * kk * pr);
    return v;
}

// 0.8.19: «Объём текстуры» (shade 0..1): зерно становится рельефом, а не дырами - покрытие тянется к 1
// (густая краска закрывает впадины), а впадины темнее цвета кисти. shade = 0 - как раньше (альфа * g, тон 1).
inline float grainAlpha(float g, float shade) { const float s = clamp01(shade); return clamp01(g) * (1.f - s) + s; }
inline float grainTone(float g, float shade) { return 1.f - clamp01(shade) * 0.5f * (1.f - clamp01(g)); }

// ---- 0.8.17: кисть «Обводка» (как в ToonSquid): внутри - цвет кисти, снаружи - кайма темнее того же оттенка ----
// Штамп пишет в буфер мазка «конус» (1 в центре -> 0 у края), буфер копит GL_MAX: максимум конусов - поле расстояния
// до объединения штампов. Запекание переводит поле в два цвета по порогу [outlineRing]. Перекрытие мазка самим собой
// (круг одним штрихом) не даёт внутренних линий и завитков: кайма - только по внешнему контуру объединения.

// Буфер мазка обводки копится только максимумом (накопление «поверх» сломало бы поле расстояния).
inline bool outlineUsesMax(int type, int mode) { return type == kTypeOutline && mode != 2; }

// Цвет каймы: тот же оттенок, темнее на [dark] (0 - как кисть, 1 - чёрный).
inline void outlineRingColor(const float fill[3], float dark, float out[3]) {
    const float k = 1.f - clampf(dark, 0.f, 1.f, 0.5f);
    for (int c = 0; c < 3; ++c) out[c] = fill[c] * k;
}

// 0.8.18: поле обводки - в трёх каналах буфера мазка (все копятся GL_MAX, объединение штампов точное):
//   R - крутой спад у внешнего края: (r + 2 - d) / kOutlineRampPx, G - то же у границы заливки (радиус r*(1-ring)),
//   B и A - прежний «конус» 1 - d/r (ластик и совместимость).
// 0.8.17 брал край из конуса через fwidth: на 8 битах у широкой кисти край шёл лесенкой в 2 px (производные по
// четвёркам пикселей), кайма «пикселила». Крутой спад даёт 64 уровня на пиксель - край сглажен на любом радиусе.
constexpr float kOutlineRampPx = 4.f;


// Значения штампа в пикселе на расстоянии [dist] от центра (радиус [radius], доля каймы [ring]); out - RGBA.
inline void outlineDabField(float dist, float radius, float ring, float out[4]) {
    const float r = radius > 0.5f ? radius : 0.5f;
    const float rg = clampf(ring, 0.05f, 0.9f, 0.32f);
    out[0] = clamp01((r + 2.f - dist) / kOutlineRampPx);
    out[1] = clamp01((r * (1.f - rg) + 2.f - dist) / kOutlineRampPx);
    out[2] = out[3] = clamp01(1.f - dist / r);
}

// Покрытие (сглаживание ±0.5 px вокруг края) по значению крутого спада.
inline float outlineCover(float ramp) { return clamp01(ramp * kOutlineRampPx - 1.5f); }

// Пиксель запекания (модель kOutlineFrag на CPU - превью кистей и тест): [field] - RGBA буфера мазка 0..1.
// Результат - premultiplied RGBA 0..1: внутри цвет кисти, у края кайма темнее того же оттенка.
inline void outlinePixel(const float field[4], const float fill[3], float dark, float out[4]) {
    const float cover = outlineCover(field[0]);
    const float inner = outlineCover(field[1]);
    float rc[3];
    outlineRingColor(fill, dark, rc);
    for (int c = 0; c < 3; ++c) out[c] = (rc[c] + (fill[c] - rc[c]) * inner) * cover;
    out[3] = cover;
}

// Текстура маски из Kotlin: стороны в пределах и байт хватает (w * h, по байту на пиксель).
inline bool validTexture(int w, int h, long long len) {
    return w >= kMinSide && h >= kMinSide && w <= kMaxSide && h <= kMaxSide && len >= static_cast<long long>(w) * h;
}

// Множители смешивания запекания штриха (premultiplied): out = src * S + dst * D, отдельно для цвета и альфы.
enum Factor : int { kZero, kOne, kSrcAlpha, kOneMinusSrcAlpha, kDstAlpha, kOneMinusDstAlpha, kOneMinusSrcColor };
struct BlendFn { Factor srcRgb, dstRgb, srcA, dstA; };

// erase - ластик, alphaLock - замок прозрачности: у них свои правила, режим кисти не применяется.
inline BlendFn bakeBlend(int blend, bool erase, bool alphaLock) {
    if (alphaLock) return erase ? BlendFn{kZero, kOne, kZero, kOne} : BlendFn{kDstAlpha, kOneMinusSrcAlpha, kZero, kOne};
    if (erase) return BlendFn{kZero, kOneMinusSrcAlpha, kZero, kOneMinusSrcAlpha};
    switch (blend) {
        case 1: return BlendFn{kOne, kOne, kOne, kOneMinusSrcAlpha};                      // сложение: цвет светлеет, альфа как «поверх»
        case 2: return BlendFn{kOne, kOneMinusSrcColor, kOne, kOneMinusSrcAlpha};         // экран: s + d - s*d
        case 3: return BlendFn{kOneMinusDstAlpha, kOne, kOneMinusDstAlpha, kOne};         // позади: краска только под прозрачным
        default: return BlendFn{kOne, kOneMinusSrcAlpha, kOne, kOneMinusSrcAlpha};        // обычный «поверх»
    }
}

// Модель смешивания на CPU (тест): src/dst - premultiplied RGBA 0..1, результат обрезается до 1, как в RGBA8.
inline float factorValue(Factor f, const float* s, const float* d, int ch) {
    switch (f) {
        case kZero: return 0.f;
        case kOne: return 1.f;
        case kSrcAlpha: return s[3];
        case kOneMinusSrcAlpha: return 1.f - s[3];
        case kDstAlpha: return d[3];
        case kOneMinusDstAlpha: return 1.f - d[3];
        case kOneMinusSrcColor: return 1.f - s[ch];
    }
    return 0.f;
}
inline void blendModel(const BlendFn& fn, const float* s, const float* d, float* out) {
    for (int c = 0; c < 4; ++c) {
        const Factor sf = c < 3 ? fn.srcRgb : fn.srcA;
        const Factor df = c < 3 ? fn.dstRgb : fn.dstA;
        const float v = s[c] * factorValue(sf, s, d, c) + d[c] * factorValue(df, s, d, c);
        out[c] = v > 1.f ? 1.f : (v < 0.f ? 0.f : v);
    }
}

// Кэш текстур: какую запись вытеснить при переполнении - давно не использованную и не занятую текущим штрихом.
// -1 - вытеснять нечего (кэш не полон или всё занято).
struct CacheEntry { uint64_t key; uint64_t lastUse; };
inline int pickEvict(const std::vector<CacheEntry>& entries, uint64_t busyA, uint64_t busyB, int maxEntries = kCacheMax) {
    if (static_cast<int>(entries.size()) < maxEntries) return -1;
    int best = -1;
    for (int i = 0; i < static_cast<int>(entries.size()); ++i) {
        const auto& e = entries[i];
        if ((busyA && e.key == busyA) || (busyB && e.key == busyB)) continue;
        if (best < 0 || e.lastUse < entries[best].lastUse) best = i;
    }
    return best;
}

}  // namespace brushext
}  // namespace vt
