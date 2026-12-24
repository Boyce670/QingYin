#pragma once

#include <cstddef>
#include <cstdint>
#include <libraw/libraw.h>

namespace qingyin {

// Heap-allocated, single-use LibRaw instance. No Java pixel arrays or intermediate RGB image.
class RawImage final : private LibRaw {
public:
    explicit RawImage(const char* path);
    int width() const { return width_; }
    int height() const { return height_; }
    void develop(int targetWidth, int targetHeight);
    void draw(uint8_t* pixels, size_t stride, int left, int top, int width, int height) const;

private:
    int width_ = 0, height_ = 0;
    int packedWidth_ = 0, packedHeight_ = 0;
    void prepareCurve(int channels);
    void pack(int width, int height, int channels);
};

} // namespace qingyin
