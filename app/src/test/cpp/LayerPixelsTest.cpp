#include "psd/LayerPixels.h"

#include <chrono>
#include <cstdio>
#include <random>
#include <vector>

// Pass any argument for the benchmark. Use -O2 without LTO.
int main(int argc, char**) {
    using namespace vt::pixels;
    using Clock = std::chrono::steady_clock;
    const bool benchmark = argc > 1;
    std::mt19937 rng(42);
    // Keep dimensions dynamic for both loops, as in PsdSession::decode.
    decltype(&packLayer) volatile loops[] = {boxFilter, packLayer};
    for (int w : {1024, 2048}) {
        const int h = benchmark ? w : 37;
        const size_t n = static_cast<size_t>(w) * h;
        std::vector<uint8_t> src(4 * n);
        for (auto& byte : src) byte = static_cast<uint8_t>(rng());
        for (bool alpha : {true, false}) {
            const auto* p = src.data();
            const uint8_t* ch[] = {p, p + n, p + 2 * n, alpha ? p + 3 * n : nullptr};
            std::vector<uint8_t> out[] = {std::vector<uint8_t>(4 * n), std::vector<uint8_t>(4 * n, 123)};
            std::vector<double> times[2];
            for (int i = 0; i <= (benchmark ? 21 : 0); ++i) {
                for (int j : {i % 2, 1 - i % 2}) {
                    const auto start = Clock::now();
                    loops[j](ch, w, h, w, h, out[j].data());
                    const auto elapsed = Clock::now() - start;
                    if (i) times[j].push_back(std::chrono::duration<double, std::milli>(elapsed).count());
                }
                if (out[0] != out[1]) return 1;
            }
            if (benchmark) {
                for (auto& t : times) std::sort(t.begin(), t.end());
                std::printf("%dx%d alpha=%d box=%.3f ms direct=%.3f ms %.2fx\n",
                            w, h, alpha, times[0][10], times[1][10], times[0][10] / times[1][10]);
            }
            boxFilter(ch, w, h, w / 3, h / 2, out[0].data());
            packLayer(ch, w, h, w / 3, h / 2, out[1].data());
            if (out[0] != out[1]) return 2;
        }
    }
}
