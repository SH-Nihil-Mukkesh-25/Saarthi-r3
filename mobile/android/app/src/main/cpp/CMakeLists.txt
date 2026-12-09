cmake_minimum_required(VERSION 3.22.1)
project(saarthi_ocr LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

if(NOT DEFINED NCNN_PREBUILT_DIR)
    message(FATAL_ERROR "NCNN_PREBUILT_DIR must be provided by Gradle")
endif()

set(ncnn_DIR "${NCNN_PREBUILT_DIR}/${ANDROID_ABI}/lib/cmake/ncnn")
find_package(ncnn REQUIRED)

add_library(saarthi_ocr SHARED
    saarthi_ocr_jni.cpp
)

target_compile_options(saarthi_ocr PRIVATE
    -Os
    -fvisibility=hidden
    -fvisibility-inlines-hidden
    -ffunction-sections
    -fdata-sections
    -fno-rtti
    -fno-exceptions
)

target_link_options(saarthi_ocr PRIVATE
    -Wl,--gc-sections
    -Wl,--exclude-libs,ALL
    $<$<CONFIG:Release>:-Wl,--strip-all>
)

target_link_libraries(saarthi_ocr
    PRIVATE
    ncnn
    android
    log
)
