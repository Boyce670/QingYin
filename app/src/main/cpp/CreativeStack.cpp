#include "CreativeStack.h"

#include <algorithm>
#include <cmath>
#include <cstddef>
#include <cstring>

namespace burst {
namespace {
using Byte = unsigned char;

// Standard soft light, with the cubic toe for dark base colors.
float softLight(float base, float layer) {
    const float b = base / 255.f;
    const float t = 2.f * layer / 255.f - 1.f;
    if (t <= 0.f) return base + t * base * (1.f - b);
    const float d = b <= .25f ? ((16.f * b - 12.f) * b + 4.f) * b : std::sqrt(b);
    return base + t * (255.f * d - base);
}

// All operations preserve opaque alpha, so contiguous RGBA bytes can be processed together.
void exposure(const Byte* a, const Byte* b, Byte* out, int bytes, float opacity, int blend) {
    auto apply = [&](auto mix) {
        for (int i = 0; i < bytes; ++i) {
            const float base = a[i];
            out[i] = static_cast<Byte>(base + opacity * (mix(base, b[i]) - base) + .5f);
        }
    };
    switch (blend) {
        case 0: apply([](float, float y) { return y; }); break;
        case 1: apply([](float x, float y) { return 255.f - (255.f - x) * (255.f - y) / 255.f; }); break;
        case 2: apply([](float x, float y) { return x * y / 255.f; }); break;
        case 3: apply(softLight); break;
    }
}

// Fixed counts let the compiler unroll the comparisons without per-pixel allocations.
template<int N>
void stackRow(const Byte* const* src, Byte* out, int bytes, int mode) {
    // Cache the row pointers before writing bytes so Clang can vectorize the loops.
    const Byte* rows[N];
    std::copy_n(src, N, rows);
    if (mode == 3) {
        for (int i = 0; i < bytes; ++i) {
            Byte v[N];
            for (int k = 0; k < N; ++k) {
                Byte next = rows[k][i];
                for (int j = 0; j < k; ++j) {
                    const Byte old = v[j];
                    v[j] = std::min(old, next);
                    next = std::max(old, next);
                }
                v[k] = next;
            }
            out[i] = static_cast<Byte>((v[(N - 1) / 2] + v[N / 2] + 1) / 2);
        }
    } else if (mode == 4) {
        for (int i = 0; i < bytes; ++i) {
            int sum = 0;
            for (int k = 0; k < N; ++k) sum += rows[k][i];
            out[i] = static_cast<Byte>((sum + N / 2) / N);
        }
    } else {
        for (int i = 0; i < bytes; ++i) {
            Byte value = rows[0][i];
            for (int k = 1; k < N; ++k)
                value = mode == 5 ? std::max(value, rows[k][i]) : std::min(value, rows[k][i]);
            out[i] = value;
        }
    }
}
} // namespace

void creative(const std::vector<Image>& frames, int mode, float opacity, int blend,
              unsigned char* dst, int stride, int y0, int y1) {
    if (!dst || frames.size() < 2 || frames.size() > 9 || mode < 2 || mode > 8) return;
    const int n = static_cast<int>(frames.size());
    if ((mode == 2 && (n != 2 || blend < 0 || blend > 3 || !std::isfinite(opacity))) ||
        (mode == 3 && n < 3) || (mode == 8 && n != 3)) return;
    const int w = frames[0].width, h = frames[0].height;
    if (w <= 0 || w > stride / 4 || y0 < 0 || y1 > h || y0 >= y1) return;
    for (const auto& frame : frames)
        if (!frame.data || frame.width != w || frame.height != h || frame.stride < w * 4) return;

    static constexpr decltype(&stackRow<2>) reducers[] = {
        stackRow<2>, stackRow<3>, stackRow<4>, stackRow<5>,
        stackRow<6>, stackRow<7>, stackRow<8>, stackRow<9>
    };
    for (int y = y0; y < y1; ++y) {
        const Byte* rows[9];
        for (int k = 0; k < n; ++k)
            rows[k] = frames[k].data + static_cast<std::size_t>(y) * frames[k].stride;
        Byte* out = dst + static_cast<std::size_t>(y) * stride;
        if (mode == 2) {
            exposure(rows[0], rows[1], out, w * 4, std::clamp(opacity, 0.f, 1.f), blend);
        } else if (mode == 7) {
            // Each x takes frame floor(x * n / w), including uneven and subpixel slices.
            int left = 0;
            for (int k = 0; k < n; ++k) {
                const int right = static_cast<int>(((k + 1LL) * w + n - 1) / n);
                if (right > left)
                    std::memcpy(out + 4 * left, rows[k] + 4 * left, 4 * (right - left));
                left = right;
            }
        } else if (mode == 8) {
            for (int i = 0; i < w * 4; i += 4) {
                out[i] = rows[0][i];
                out[i + 1] = rows[1][i + 1];
                out[i + 2] = rows[2][i + 2];
                out[i + 3] = 255;
            }
        } else {
            reducers[n - 2](rows, out, w * 4, mode);
        }
    }
}

} // namespace burst
