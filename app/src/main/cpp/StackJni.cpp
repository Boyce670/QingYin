#include "BitmapJni.h"
#include "CreativeStack.h"
#include <cmath>
#include <sys/mman.h>
#include <sys/stat.h>

#define STACK_JNI(method) Java_com_boyce_guangjian_grading_StackEngine_##method

namespace {
// Inputs are tightly packed RGBA. The Java array keeps the mappings alive across this call.
burst::Image image(JNIEnv* env, jobject buffer, int w, int h) {
    if (!buffer || w < 1 || h < 1 || w > 8192 || h > 8192 ||
            env->GetDirectBufferCapacity(buffer) < jlong(w)*h*4)
        throw std::invalid_argument("Invalid frame size");
    const auto* data = static_cast<const unsigned char*>(env->GetDirectBufferAddress(buffer));
    if (!data) throw std::invalid_argument("Invalid pixel buffer");
    return {data, w, h, 4*w};
}

std::vector<burst::Shift> shiftsFor(JNIEnv* env, jfloatArray positions, int n) {
    if (!positions || n < 2 || n > 9 || env->GetArrayLength(positions) != 2*n)
        throw std::invalid_argument("Invalid shift count");
    float xy[18];
    env->GetFloatArrayRegion(positions, 0, 2*n, xy);
    if (env->ExceptionCheck()) throw std::runtime_error("Invalid shifts");
    if (xy[0] != 0 || xy[1] != 0) throw std::invalid_argument("Invalid anchor");
    std::vector<burst::Shift> shifts;
    for (int i=0; i<2*n; i+=2) {
        if (!(std::abs(xy[i]) <= 256 && std::abs(xy[i+1]) <= 256))
            throw std::invalid_argument("Invalid shift");
        shifts.push_back({xy[i], xy[i+1], true});
    }
    return shifts;
}
}

extern "C" JNIEXPORT jobject JNICALL STACK_JNI(mapFile)(JNIEnv* env, jobject, jint fd, jint bytes) {
    jobject result = nullptr;
    guarded(env, [&] {
        struct stat st{};
        if (bytes <= 0 || fstat(fd, &st) || st.st_size < bytes)
            throw std::invalid_argument("Invalid frame store");
        void* data = mmap(nullptr, bytes, PROT_READ | PROT_WRITE, MAP_SHARED, fd, 0);
        if (data == MAP_FAILED) throw std::bad_alloc();
        result = env->NewDirectByteBuffer(data, bytes);
        if (!result) {
            munmap(data, bytes);
            throw std::bad_alloc();
        }
    });
    return result;
}

// The Kotlin caller owns the original buffer. No slice may escape its try/finally.
extern "C" JNIEXPORT void JNICALL STACK_JNI(releaseMap)(JNIEnv* env, jobject, jobject buffer) {
    munmap(env->GetDirectBufferAddress(buffer), env->GetDirectBufferCapacity(buffer));
}

extern "C" JNIEXPORT jboolean JNICALL STACK_JNI(canResolve)(JNIEnv* env, jobject, jfloatArray positions) {
    bool valid = false;
    guarded(env, [&] {
        if (positions) valid = burst::canResolve(shiftsFor(env, positions, env->GetArrayLength(positions)/2));
    });
    return valid;
}

extern "C" JNIEXPORT jboolean JNICALL STACK_JNI(align)(
        JNIEnv* env, jobject, jobject ref, jobject other, jint w, jint h, jfloatArray positions, jint i) {
    bool valid = false;
    guarded(env, [&] {
        if (!positions || i < 1 || i >= env->GetArrayLength(positions)/2)
            throw std::invalid_argument("Invalid shift index");
        auto shift = burst::align(image(env,ref,w,h), image(env,other,w,h));
        valid = shift.valid;
        if (valid) {
            float xy[] = {shift.x, shift.y};
            env->SetFloatArrayRegion(positions, 2*i, 2, xy);
        }
    });
    return valid;
}

extern "C" JNIEXPORT void JNICALL STACK_JNI(rows)(
        JNIEnv* env, jobject, jobjectArray buffers, jfloatArray positions, jint mode,
        jfloat opacity, jint blend, jobject output, jint y0, jint y1) {
    guarded(env, [&] {
        AndroidBitmapInfo info{};
        if (AndroidBitmap_getInfo(env, output, &info) != ANDROID_BITMAP_RESULT_SUCCESS ||
            info.format != ANDROID_BITMAP_FORMAT_RGBA_8888 || y0 < 0 || y0 >= y1 ||
            y1 > int(info.height) || info.width > info.stride/4 || !buffers || !positions)
            throw std::invalid_argument("Invalid output strip");
        const int n = env->GetArrayLength(buffers);
        if (n<2 || n>9 || env->GetArrayLength(positions)!=2*n || mode<0 || mode>8 ||
            (mode==2 && (n!=2 || blend<0 || blend>3 || !std::isfinite(opacity))) ||
            (mode==3 && n<3) || (mode==8 && n!=3))
            throw std::invalid_argument("Invalid stack");
        const int factor = mode==1 ? 2 : 1;
        if (info.width%factor || info.height%factor) throw std::invalid_argument("Invalid dimensions");
        std::vector<burst::Image> frames;
        const auto shifts = shiftsFor(env, positions, n);
        for (int i=0; i<n; ++i) {
            auto buffer = env->GetObjectArrayElement(buffers, i);
            if (env->ExceptionCheck()) return;
            frames.push_back(image(env, buffer, info.width/factor, info.height/factor));
        }
        BitmapLock lock(env,output);
        auto* dst = static_cast<unsigned char*>(lock.pixels);
        if (mode<=1) burst::render(frames,shifts,mode==1,dst,info.stride,y0,y1);
        else burst::creative(frames,mode,opacity,blend,dst,info.stride,y0,y1);
    });
}
