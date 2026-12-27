#pragma once

#include <algorithm>
#include <cstddef>
#include <cstdint>

namespace vt::pixels {

inline void boxFilter(const uint8_t* const ch[4], int w, int h, int tw, int th, uint8_t* rgba) {
    // Box-фильтр: усредняем исходные пиксели, попадающие в целевой пиксель.
    // Усредняем premultiplied значения, чтобы на краях не было тёмной каймы.
    for (int ty = 0; ty < th; ++ty) {
        const int sy0 = static_cast<int>(static_cast<int64_t>(ty) * h / th);
        const int sy1 = std::max(sy0 + 1, static_cast<int>(static_cast<int64_t>(ty + 1) * h / th));
        for (int tx = 0; tx < tw; ++tx) {
            const int sx0 = static_cast<int>(static_cast<int64_t>(tx) * w / tw);
            const int sx1 = std::max(sx0 + 1, static_cast<int>(static_cast<int64_t>(tx + 1) * w / tw));
            uint64_t sa = 0, sr = 0, sg = 0, sb = 0;
            for (int y = sy0; y < sy1; ++y) {
                const size_t row = static_cast<size_t>(y) * w;
                for (int x = sx0; x < sx1; ++x) {
                    const size_t i = row + x;
                    const uint32_t a = ch[3] ? ch[3][i] : 255u;
                    sa += a;
                    sr += ch[0][i] * a;
                    sg += ch[1][i] * a;
                    sb += ch[2][i] * a;
                }
            }
            const uint64_t n = static_cast<uint64_t>(sy1 - sy0) * (sx1 - sx0);
            uint8_t* px = &rgba[(static_cast<size_t>(ty) * tw + tx) * 4];
            px[0] = static_cast<uint8_t>(sr / (255 * n));
            px[1] = static_cast<uint8_t>(sg / (255 * n));
            px[2] = static_cast<uint8_t>(sb / (255 * n));
            px[3] = static_cast<uint8_t>(sa / n);
        }
    }
}

inline void packLayer(const uint8_t* const ch[4], int w, int h, int tw, int th, uint8_t* rgba) {
    if (tw == w && th == h) {
        const size_t count = static_cast<size_t>(w) * h;
        const uint8_t* r = ch[0];
        const uint8_t* g = ch[1];
        const uint8_t* b = ch[2];
        const uint8_t* alpha = ch[3];
        for (size_t i = 0; i < count; ++i) {
            const unsigned a = alpha ? alpha[i] : 255u;
            rgba[4 * i]     = static_cast<uint8_t>(r[i] * a / 255u);
            rgba[4 * i + 1] = static_cast<uint8_t>(g[i] * a / 255u);
            rgba[4 * i + 2] = static_cast<uint8_t>(b[i] * a / 255u);
            rgba[4 * i + 3] = static_cast<uint8_t>(a);
        }
        return;
    }

    boxFilter(ch, w, h, tw, th, rgba);
}

}  // namespace vt::pixels
