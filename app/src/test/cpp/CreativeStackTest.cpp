#include "CreativeStack.h"

#include <algorithm>
#include <cassert>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <numeric>
#include <random>
#include <vector>

namespace {
using Byte = unsigned char;
using Buffer = std::vector<Byte>;

int reference(std::vector<int> values, int x, int w, int channel, int mode, int blend, float opacity) {
    const int n = static_cast<int>(values.size());
    if (channel == 3) return 255;
    if (mode == 7) return values[x * n / w];
    if (mode == 8) return values[channel];
    if (mode == 2) {
        const double a = values[0], b = values[1];
        double target = b;
        if (blend == 1) target = a + b - a * b / 255.;
        if (blend == 2) target = a * b / 255.;
        if (blend == 3) {
            const double u = a / 255., v = b / 255.;
            const double d = u <= .25 ? 16*u*u*u - 12*u*u + 4*u : std::sqrt(u);
            target = 255 * (v <= .5 ? u - (1 - 2*v)*u*(1 - u) : u + (2*v - 1)*(d - u));
        }
        return static_cast<int>(std::round(a * (1 - double(opacity)) + target * opacity));
    }
    std::sort(values.begin(), values.end());
    if (mode == 3) return (values[(n - 1) / 2] + values[n / 2] + 1) / 2;
    if (mode == 4) return (std::accumulate(values.begin(), values.end(), 0) + n / 2) / n;
    return mode == 5 ? values.back() : values.front();
}

void check(int w, int n, int mode, int blend = 0, float opacity = 1.f) {
    constexpr int h = 5, guard = 7;
    const int stride = 4 * w + 13;
    std::mt19937 random(12345 + n * w);
    std::vector<Buffer> input(n);
    std::vector<burst::Image> frames;
    for (int k = 0; k < n; ++k) {
        const int pitch = 4 * w + k + 1;
        input[k].resize(pitch * h + 2 * guard, 0xCA);
        Byte* data = input[k].data() + guard;
        for (int y = 0; y < h; ++y) {
            for (int i = 0; i < 4 * w; ++i)
                data[y * pitch + i] = i % 4 == 3 ? 255 : static_cast<Byte>(random());
        }
        frames.push_back({data, w, h, pitch});
    }
    const auto original = input;
    Buffer actual(stride * h + 2 * guard, 0xA5), expected = actual;
    auto band = [&](int start, int end) {
        burst::creative(frames, mode, opacity, blend, actual.data() + guard, stride, start, end);
        for (int y = start; y < end; ++y) {
            for (int i = 0; i < 4 * w; ++i) {
                std::vector<int> values;
                for (const auto& frame : frames) values.push_back(frame.data[y * frame.stride + i]);
                const int pos = guard + y * stride + i;
                expected[pos] = static_cast<Byte>(reference(values, i / 4, w, i % 4, mode, blend, opacity));
                if (actual[pos] != expected[pos]) {
                    std::fprintf(stderr, "mode %d blend %d opacity %g n %d at (%d,%d,%d): %d != %d\n",
                                 mode, blend, opacity, n, i / 4, y, i % 4, actual[pos], expected[pos]);
                    std::abort();
                }
            }
        }
        assert(actual == expected); // Includes untouched rows, padding and both guards.
        assert(input == original);
    };
    band(2, 2);
    band(1, 4);
    band(4, 5);
    band(0, 1);
}
} // namespace

int main() {
    for (int w : {1, 5, 37, 256}) {
        for (int blend = 0; blend <= 3; ++blend)
            for (float opacity : {0.f, .25f, .5f, 1.f}) check(w, 2, 2, blend, opacity);
        for (int mode = 3; mode <= 7; ++mode)
            for (int n = mode == 3 ? 3 : 2; n <= 9; ++n) check(w, n, mode);
        check(w, 3, 8);
    }
    // Outliers and a half-integer middle pair. Each channel has a different ordering.
    const Byte pixels[][4] = {{255, 0, 1, 255}, {12, 254, 255, 255},
                              {11, 252, 1, 255}, {0, 255, 201, 255}};
    std::vector<burst::Image> inputs;
    for (const auto& pixel : pixels) inputs.push_back({pixel, 1, 1, 4});
    Byte out[4]{};
    burst::creative(inputs, 3, 0, 0, out, 4, 0, 1);
    assert(out[0] == 12 && out[1] == 253 && out[2] == 101 && out[3] == 255);
    std::puts("CreativeStack: all 7 modes passed");
}
