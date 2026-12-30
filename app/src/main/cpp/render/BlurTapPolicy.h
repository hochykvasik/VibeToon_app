// 0.8.34: число выборок размытия эффектов (Blur, Glow, Shadow, обводки) - от радиуса в пикселях цели.
// Чистая функция без GL: нативный тест в CI (app/src/test/cpp/BlurTapPolicyTest.cpp). Шейдер blurAt (Renderer.cpp)
// считает то же самое: int(clamp(ceil(rpx * rpx * 0.15625), 40.0, 160.0)).
//
// Было: всегда 40 выборок по спирали. Радиус эффекта задан в пикселях холста и умножается на масштаб вида, поэтому
// при экспорте 1080p/1440p (масштаб больше, чем у 720p) тот же радиус занимал вдвое больше пикселей кадра, а выборок
// оставалось 40 - промежутки между ними росли, размытие и свечение становились зернистыми/полосатыми («хуже, чем 720p»).
// Стало: до радиуса 16 px - те же 40 выборок (небольшие радиусы на холсте и в 720p выглядят как раньше), дальше число
// выборок растёт с квадратом радиуса (площадь круга), не больше 160: шаг спирали (радиус / корень из числа выборок)
// не превышает шаг 40 выборок на 16 px (~2.5 px) до радиуса 32 px; дальше шаг растёт, но вдвое медленнее, чем раньше.
#pragma once

namespace vt {
namespace blurtaps {

constexpr int kMinTaps = 40;
constexpr int kMaxTaps = 160;
constexpr float kAreaK = 0.15625f;   // 40 / 16^2

inline int taps(float radiusPx) {
    if (!(radiusPx > 0.f)) return kMinTaps;
    const float n = radiusPx * radiusPx * kAreaK;
    if (n >= static_cast<float>(kMaxTaps)) return kMaxTaps;
    const int ni = static_cast<int>(n);
    int c = (static_cast<float>(ni) < n) ? ni + 1 : ni;   // ceil
    if (c < kMinTaps) c = kMinTaps;
    if (c > kMaxTaps) c = kMaxTaps;
    return c;
}

// 0.8.39: предел выборок размытия для кадров РЕДАКТОРА при облегчённом бюджете эффектов (FxBudget.kt): уровень 1 -
// не больше 48 (радиусы до ~17 px - без изменений, большие - чуть зернистее, но в 3,3 раза дешевле 160), уровень 2 -
// не больше 32. 0 - без предела. Экспорт и снимки (screenFbo != 0) - всегда без предела: финальный кадр - полный бюджет.
constexpr int kPreviewCapLight = 48;
constexpr int kPreviewCapHeavy = 32;

inline int previewCap(int level, bool exportMode, bool offscreen) {
    if (exportMode || offscreen || level <= 0) return 0;
    return level == 1 ? kPreviewCapLight : kPreviewCapHeavy;
}

// 0.9.0: Motion Blur и Zoom Blur (по 24 выборки в шейдере) в редакторе - 12 выборок (LOD превью: в 2 раза дешевле,
// полосы заметны только в движении); экспорт и снимки (screenFbo != 0) - 0 = полные 24 выборки, как раньше.
constexpr int kMotionZoomFull = 24;
constexpr int kMotionZoomPreview = 12;

inline int motionZoomCap(bool exportMode, bool offscreen) {
    return (exportMode || offscreen) ? 0 : kMotionZoomPreview;
}

// Выборок с учётом предела [cap] (0 - без предела) - то же, что шейдер: min(taps(r), cap).
inline int cappedTaps(float radiusPx, int cap) {
    const int n = taps(radiusPx);
    return cap > 0 && cap < n ? cap : n;
}

}  // namespace blurtaps
}  // namespace vt
