#pragma once

#include <android/bitmap.h>
#include <jni.h>
#include <stdexcept>

namespace {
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
        fail(env, "java/lang/OutOfMemoryError", "Insufficient image memory");
    } catch (const std::exception& e) {
        fail(env, "java/io/IOException", e.what());
    } catch (...) {
        fail(env, "java/io/IOException", "Image processing failed");
    }
}

class BitmapLock {
    JNIEnv* env_;
    jobject bitmap_;
public:
    void* pixels = nullptr;
    BitmapLock(JNIEnv* env, jobject bitmap) : env_(env), bitmap_(bitmap) {
        if (AndroidBitmap_lockPixels(env_, bitmap_, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS)
            throw std::runtime_error("Unable to lock bitmap");
    }
    ~BitmapLock() { AndroidBitmap_unlockPixels(env_, bitmap_); }
};
} // namespace
