cmake_minimum_required(VERSION 3.22.1)
set(ANDROID_STL c++_shared CACHE STRING "Android C++ runtime")
project(qingyin_raw LANGUAGES CXX)

# LibRaw 0.22.3, LGPL-2.1. Build the vendored C++ decoder only, without
# examples, C wrappers, optional SDKs, OpenMP or external JPEG/LCMS libraries.
set(raw_root "${CMAKE_CURRENT_SOURCE_DIR}/vendor/libraw")
file(GLOB_RECURSE libraw_sources CONFIGURE_DEPENDS "${raw_root}/src/*.cpp")
add_library(raw_engine STATIC ${libraw_sources})
target_include_directories(raw_engine PUBLIC "${raw_root}")
target_compile_definitions(raw_engine PUBLIC USE_ZLIB)
target_compile_options(raw_engine PRIVATE -Wno-deprecated-declarations)

add_library(qingyin_raw SHARED RawImage.cpp RawJni.cpp Burst.cpp CreativeStack.cpp StackJni.cpp)
target_link_libraries(qingyin_raw PRIVATE raw_engine jnigraphics z)
target_link_options(qingyin_raw PRIVATE -Wl,--gc-sections -Wl,--no-undefined)
foreach(target raw_engine qingyin_raw)
    target_compile_features(${target} PRIVATE cxx_std_17)
    target_compile_options(${target} PRIVATE -ffunction-sections -fdata-sections)
    set_target_properties(${target} PROPERTIES POSITION_INDEPENDENT_CODE ON
        CXX_VISIBILITY_PRESET hidden VISIBILITY_INLINES_HIDDEN ON)
endforeach()
