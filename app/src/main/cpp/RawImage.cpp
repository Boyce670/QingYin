// Histogram and orientation handling adapted from LibRaw 0.22.3,
// src/postprocessing/mem_image.cpp and src/write/file_write.cpp.
// Copyright 2008-2025 LibRaw LLC. See vendor/libraw/COPYRIGHT and LICENSE.LGPL.
#include "RawImage.h"

#include <algorithm>
#include <cmath>
#include <cstring>
#include <new>
#include <stdexcept>
#ifdef __ANDROID__
#include <sys/mman.h>
#include <unistd.h>
#endif

namespace qingyin {
namespace {
constexpr int64_t kMaxPixels = 64'000'000;

void check(int status) {
    if (status == LIBRAW_UNSUFFICIENT_MEMORY) throw std::bad_alloc();
    if (status != LIBRAW_SUCCESS) throw std::runtime_error(LibRaw::strerror(status));
}

void checkAspect(const libraw_image_sizes_t& s) {
    // LibRaw estimates the oriented dimensions using unsigned short arithmetic.
    if (!std::isfinite(s.pixel_aspect) || s.pixel_aspect < 0.25 || s.pixel_aspect > 4.0 ||
        s.width * s.pixel_aspect > 65535 || s.height / s.pixel_aspect > 65535)
        throw std::runtime_error("Invalid RAW pixel aspect");
}

void checkGeometry(const libraw_image_sizes_t& s, bool half) {
    checkAspect(s);
    // Also bound optical black margins and intermediate buffers, not just the final crop.
    const int step = half ? 2 : 1;
    const int64_t work = int64_t((s.width + step - 1) / step) * ((s.height + step - 1) / step);
    if (!s.width || !s.height || !s.raw_width || !s.raw_height ||
        int64_t(s.raw_width) * s.raw_height > 180'000'000 || work > kMaxPixels)
        throw std::runtime_error("Unsupported RAW sensor geometry");
}

void discardTail(uint8_t* first, uint8_t* end) {
#ifdef __ANDROID__
    // Only full, unused pages within the allocation. LibRaw retains ownership and frees it.
    const long page = sysconf(_SC_PAGESIZE);
    if (page <= 0) return;
    const auto start = (reinterpret_cast<uintptr_t>(first) + page - 1) / page * page;
    const auto stop = reinterpret_cast<uintptr_t>(end) / page * page;
    if (stop > start) madvise(reinterpret_cast<void*>(start), stop - start, MADV_DONTNEED);
#else
    (void)first;
    (void)end;
#endif
}
} // namespace

RawImage::RawImage(const char* path) : LibRaw(LIBRAW_OPTIONS_NO_DATAERR_CALLBACK) {
    imgdata.rawparams.max_raw_memory_mb = 512;
    auto& p = imgdata.params;
    p.use_camera_wb = 1;
    p.output_color = 1; // linear sRGB primaries, followed by the sRGB transfer curve below
    p.output_bps = 8;
    p.gamm[0] = 1.0 / 2.4;
    p.gamm[1] = 12.92;
    check(open_file(path));
    checkAspect(imgdata.sizes);
    int channels, bits;
    get_mem_image_format(&width_, &height_, &channels, &bits);
    if (width_ < 1 || height_ < 1) throw std::runtime_error("Invalid RAW dimensions");
}

void RawImage::develop(int targetWidth, int targetHeight) {
    if (packedWidth_ || targetWidth < 1 || targetHeight < 1 || targetWidth > width_ ||
        targetHeight > height_ || int64_t(targetWidth) * targetHeight > kMaxPixels)
        throw std::runtime_error("Invalid RAW output size");

    const bool half = imgdata.idata.filters && targetWidth * 2 <= width_ + 1 &&
                      targetHeight * 2 <= height_ + 1;
    checkGeometry(imgdata.sizes, half);
    check(unpack());
    if (error_count()) throw std::runtime_error("Damaged RAW data");
    const auto& raw = imgdata.rawdata;
    const bool halfCfa = half && imgdata.idata.filters && raw.raw_image &&
                         !raw.color3_image && !raw.color4_image && !raw.float3_image && !raw.float4_image;
    checkGeometry(imgdata.sizes, halfCfa);
    // raw2image_start recomputes shrink after unpack. Header sizes remain full resolution.
    imgdata.params.half_size = halfCfa;
    check(dcraw_process());
    recycle_datastream();

    // dcraw_process has copied the sensor data into a separate linear 16-bit image.
    auto& storage = imgdata.rawdata;
    if (storage.raw_alloc && storage.raw_alloc != imgdata.image) {
        free(storage.raw_alloc);
        storage.raw_alloc = nullptr;
        storage.raw_image = nullptr;
        storage.color3_image = nullptr;
        storage.color4_image = nullptr;
        storage.float_image = nullptr;
        storage.float3_image = nullptr;
        storage.float4_image = nullptr;
    }
    const auto& s = imgdata.sizes;
    const int channels = imgdata.idata.colors;
    if (!imgdata.image || !s.width || !s.height || int64_t(s.width) * s.height > kMaxPixels ||
        (channels != 1 && channels != 3)) throw std::runtime_error("Unsupported RAW output");
    prepareCurve(channels);
    const bool transpose = s.flip & 4;
    pack(transpose ? targetHeight : targetWidth, transpose ? targetWidth : targetHeight, channels);
}

void RawImage::prepareCurve(int channels) {
    // Match copy_mem_image's automatic white point without allocating its full RGB copy.
    const auto histogram = libraw_internal_data.output_data.histogram;
    if (!histogram) throw std::runtime_error("Missing RAW histogram");
    const auto& p = imgdata.params;
    const auto& s = imgdata.sizes;
    const int threshold = int(s.width * s.height * p.auto_bright_thr);
    int white = 32;
    for (int c = 0; c < channels; ++c) {
        int count = 0;
        for (int i = 8191; i > white; --i) {
            count += histogram[c][i];
            if (count > threshold) {
                white = i;
                break;
            }
        }
    }
    gamma_curve(p.gamm[0], p.gamm[1], 2, white * 8);
}

// Convert in sensor order. Each output pixel occupies four bytes in space already
// consumed from the eight-byte source. Average in linear light before applying gamma.
void RawImage::pack(int width, int height, int channels) {
    const int sw = imgdata.sizes.width, sh = imgdata.sizes.height;
    if (width > sw || height > sh) throw std::runtime_error("RAW dimensions changed during decode");
    auto* data = reinterpret_cast<uint8_t*>(imgdata.image);
    auto* dst = data;
    const auto* curve = imgdata.color.curve;
    const auto put = [&](unsigned r, unsigned g, unsigned b) {
        *dst++ = uint8_t(curve[r] >> 8);
        *dst++ = uint8_t(curve[channels == 1 ? r : g] >> 8);
        *dst++ = uint8_t(curve[channels == 1 ? r : b] >> 8);
        *dst++ = 255;
    };
    if (width == sw && height == sh) {
        for (int i = 0; i < sw * sh; ++i) {
            const auto* pixel = imgdata.image[i];
            put(pixel[0], pixel[1], pixel[2]);
        }
    } else {
        // Exact area resampling with integer overlap weights in units of 1/width, 1/height.
        const int64_t weight = int64_t(sw) * sh;
        for (int y = 0; y < height; ++y) {
            const int64_t y0 = int64_t(y) * sh, y1 = y0 + sh;
            for (int x = 0; x < width; ++x) {
                const int64_t x0 = int64_t(x) * sw, x1 = x0 + sw;
                int64_t sum[3] = {};
                for (int j = int(y0 / height); int64_t(j) * height < y1; ++j) {
                    const auto dy = std::min(y1, int64_t(j + 1) * height) - std::max(y0, int64_t(j) * height);
                    for (int i = int(x0 / width); int64_t(i) * width < x1; ++i) {
                        const auto dx = std::min(x1, int64_t(i + 1) * width) - std::max(x0, int64_t(i) * width);
                        const auto* pixel = imgdata.image[j * sw + i];
                        for (int c = 0; c < 3; ++c) sum[c] += pixel[c] * dx * dy;
                    }
                }
                put((sum[0] + weight / 2) / weight, (sum[1] + weight / 2) / weight,
                    (sum[2] + weight / 2) / weight);
            }
        }
    }
    packedWidth_ = width;
    packedHeight_ = height;
    discardTail(dst, data + size_t(sw) * sh * sizeof(*imgdata.image));
}

void RawImage::draw(uint8_t* pixels, size_t stride, int left, int top, int width, int height) const {
    const int flip = imgdata.sizes.flip;
    const int w = packedWidth_, h = packedHeight_;
    const bool transpose = flip & 4;
    if (!pixels || width < 1 || height < 1 || stride < size_t(width) * 4 || left < 0 || top < 0 ||
        left > (transpose ? h : w) - width || top > (transpose ? w : h) - height)
        throw std::runtime_error("Invalid RAW bitmap bounds");
    const auto* src = reinterpret_cast<const uint8_t*>(imgdata.image);
    const int dx = (flip & 1) ? -1 : 1;
    const int dy = (flip & 2) ? -w : w;
    const int start = ((flip & 1) ? w - 1 : 0) + ((flip & 2) ? (h - 1) * w : 0);
    const int stepX = transpose ? dy : dx, stepY = transpose ? dx : dy;
    for (int y = 0; y < height; ++y) {
        auto* row = pixels + size_t(y) * stride;
        int index = start + (top + y) * stepY + left * stepX;
        if (stepX == 1) {
            std::memcpy(row, src + index * 4, size_t(width) * 4);
        } else {
            for (int x = 0; x < width; ++x, index += stepX)
                std::memcpy(row + x * 4, src + index * 4, 4);
        }
    }
}
} // namespace qingyin
