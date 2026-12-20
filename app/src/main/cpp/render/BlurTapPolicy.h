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

}  // namespace blurtaps
}  // namespace vt
