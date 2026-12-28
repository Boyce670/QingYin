#pragma once

#include "Burst.h"
#include <vector>

namespace burst {

// Same-size opaque RGBA8888 frames. All pointers start at row zero, strides in bytes.
// Writes [y0, y1) of a separate output. Modes 2..8: exposure, median, mean,
// lighten, darken, time slices, RGB. Exposure blends: normal, screen, multiply, soft light.
void creative(const std::vector<Image>& frames, int mode, float opacity, int blend,
              unsigned char* dst, int stride, int y0, int y1);

} // namespace burst
