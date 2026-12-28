// Нативный тест числа выборок размытия (0.8.34).
#include "render/BlurTapPolicy.h"
#include <cassert>
#include <cmath>
#include <cstdio>

using namespace vt::blurtaps;

int main() {
    assert(taps(0.f) == kMinTaps && taps(-3.f) == kMinTaps && taps(NAN) == kMinTaps);
    assert(taps(5.f) == 40 && taps(16.f) == 40);      // как раньше: небольшие радиусы на холсте и в 720p не меняются
    assert(taps(17.f) == 46);
    assert(taps(32.f) == 160 && taps(500.f) == kMaxTaps && taps(1e30f) == kMaxTaps);
    // шаг спирали в пикселях кадра не больше, чем у 40 выборок на 16 px, вплоть до 32 px (720p -> 1440p вдвое)
    const double ref = 16.0 / std::sqrt(40.0);
    for (float r = 1.f; r <= 32.f; r += 0.25f) assert(r / std::sqrt(static_cast<double>(taps(r))) <= ref * 1.0001);
    // число выборок не убывает с радиусом
    for (float r = 0.5f; r < 100.f; r += 0.5f) assert(taps(r + 0.5f) >= taps(r));
    // 0.9.0: LOD Motion/Zoom только в редакторе; экспорт и снимки - полный предел (0)
    assert(motionZoomCap(true, false) == 0 && motionZoomCap(false, true) == 0 && motionZoomCap(true, true) == 0);
    assert(motionZoomCap(false, false) == kMotionZoomPreview && kMotionZoomPreview < kMotionZoomFull);
    std::puts("BlurTapPolicyTest OK");
    return 0;
}
