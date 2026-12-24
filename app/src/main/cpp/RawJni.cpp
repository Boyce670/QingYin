#include "RawImage.h"

#include <android/bitmap.h>
#include <jni.h>
#include <memory>
#include <stdexcept>
#include <string>

namespace {
using qingyin::RawImage;

void fail(JNIEnv* env, const char* type, const char* message) {
    if (!env->ExceptionCheck()) {
        if (jclass cls = env->FindClass(type)) env->ThrowNew(cls, message);
    }
}

// All JNI calls are synchronous. Never let native exceptions cross into the VM.
template<typename F>
void guarded(JNIEnv* env, F fn) {
    try {
        fn();
    } catch (const std::bad_alloc&) {
        fail(env, "java/lang/OutOfMemoryError", "Insufficient RAW decode memory");
    } catch (const std::exception& e) {
        fail(env, "java/io/IOException", e.what());
    } catch (...) {
        fail(env, "java/io/IOException", "RAW decode failed");
    }
}

class BitmapLock {
    JNIEnv* env_;
    jobject bitmap_;
public:
    void* pixels = nullptr;
    BitmapLock(JNIEnv* env, jobject bitmap) : env_(env), bitmap_(bitmap) {
        if (AndroidBitmap_lockPixels(env_, bitmap_, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS)
            throw std::runtime_error("Unable to lock RAW bitmap");
    }
    ~BitmapLock() { AndroidBitmap_unlockPixels(env_, bitmap_); }
};
} // namespace

#define RAW_JNI(method) Java_com_boyce_guangjian_grading_RawDecoder_##method

extern "C" JNIEXPORT jlong JNICALL RAW_JNI(nativeOpen)(
        JNIEnv* env, jobject, jbyteArray bytes, jintArray dimensions) {
    jlong result = 0;
    guarded(env, [&] {
        const auto length = env->GetArrayLength(bytes);
        if (length <= 0 || length >= 4096 || env->GetArrayLength(dimensions) != 2)
            throw std::runtime_error("Invalid RAW path or dimensions");
        // Standard UTF-8, including supplementary Unicode characters in Android filenames.
        std::string path(length, '\0');
        env->GetByteArrayRegion(bytes, 0, length, reinterpret_cast<jbyte*>(path.data()));
        if (env->ExceptionCheck()) return;
        if (path.find('\0') != std::string::npos) throw std::runtime_error("Invalid RAW path");
        auto image = std::make_unique<RawImage>(path.c_str());
        const jint size[] = {image->width(), image->height()};
        env->SetIntArrayRegion(dimensions, 0, 2, size);
        if (!env->ExceptionCheck()) result = reinterpret_cast<jlong>(image.release());
    });
    return result;
}

extern "C" JNIEXPORT void JNICALL RAW_JNI(nativeDevelop)(
        JNIEnv* env, jobject, jlong handle, jint width, jint height) {
    guarded(env, [&] { reinterpret_cast<RawImage*>(handle)->develop(width, height); });
}

extern "C" JNIEXPORT void JNICALL RAW_JNI(nativeDraw)(
        JNIEnv* env, jobject, jlong handle, jobject bitmap, jint left, jint top) {
    guarded(env, [&] {
        AndroidBitmapInfo info{};
        if (AndroidBitmap_getInfo(env, bitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS ||
            info.format != ANDROID_BITMAP_FORMAT_RGBA_8888)
            throw std::runtime_error("Expected ARGB_8888 RAW bitmap");
        BitmapLock lock(env, bitmap);
        reinterpret_cast<RawImage*>(handle)->draw(static_cast<uint8_t*>(lock.pixels), info.stride,
                                                 left, top, info.width, info.height);
    });
}

extern "C" JNIEXPORT void JNICALL RAW_JNI(nativeClose)(JNIEnv*, jobject, jlong handle) {
    delete reinterpret_cast<RawImage*>(handle);
}
