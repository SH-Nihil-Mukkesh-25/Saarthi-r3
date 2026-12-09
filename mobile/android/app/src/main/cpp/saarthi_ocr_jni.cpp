#include <jni.h>
#include "allocator.h"
#include "net.h"

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <new>
#include <string>
#include <vector>

#define SAARTHI_JNI_EXPORT __attribute__((visibility("default"))) JNIEXPORT

namespace {

struct OcrNetHolder {
    // Declared before `net` so they outlive it: per-net pools reuse blob and workspace memory
    // across frames instead of allocating on every inference (P3).
    ncnn::UnlockedPoolAllocator blob_pool;
    ncnn::PoolAllocator workspace_pool;
    ncnn::Net net;
    int input_idx = 0;
    int output_idx = 0;
    std::vector<uint8_t> pixel_scratch;
};

static std::string jstring_to_utf8(JNIEnv* env, jstring s) {
    if (!s) return {};
    const char* chars = env->GetStringUTFChars(s, nullptr);
    if (!chars) return {};
    std::string out(chars);
    env->ReleaseStringUTFChars(s, chars);
    return out;
}

static void argb_to_rgb(const jint* argb, int count, std::vector<uint8_t>& out, bool bgr) {
    out.resize(static_cast<size_t>(count) * 3U);
    uint8_t* dst = out.data();
    if (bgr) {
        for (int i = 0; i < count; ++i) {
            const uint32_t p = static_cast<uint32_t>(argb[i]);
            dst[0] = static_cast<uint8_t>(p & 0xFFU);
            dst[1] = static_cast<uint8_t>((p >> 8) & 0xFFU);
            dst[2] = static_cast<uint8_t>((p >> 16) & 0xFFU);
            dst += 3;
        }
    } else {
        for (int i = 0; i < count; ++i) {
            const uint32_t p = static_cast<uint32_t>(argb[i]);
            dst[0] = static_cast<uint8_t>((p >> 16) & 0xFFU);
            dst[1] = static_cast<uint8_t>((p >> 8) & 0xFFU);
            dst[2] = static_cast<uint8_t>(p & 0xFFU);
            dst += 3;
        }
    }
}

static OcrNetHolder* from_handle(jlong handle) {
    return handle > 0 ? reinterpret_cast<OcrNetHolder*>(static_cast<uintptr_t>(handle)) : nullptr;
}

}  // namespace

extern "C" {

SAARTHI_JNI_EXPORT jlong JNICALL
Java_ai_saarthi_perception_ocr_NativeNcnnBridge_nativeCreateNet(
    JNIEnv* env,
    jobject /* thiz */,
    jstring j_param_path,
    jstring j_bin_path,
    jboolean use_fp16,
    jint num_threads) {
    const std::string param_path = jstring_to_utf8(env, j_param_path);
    const std::string bin_path = jstring_to_utf8(env, j_bin_path);
    if (param_path.empty() || bin_path.empty()) return 0L;

    OcrNetHolder* holder = new (std::nothrow) OcrNetHolder();
    if (!holder) return 0L;

    holder->net.opt.use_vulkan_compute = false;
    holder->net.opt.num_threads = std::max(1, static_cast<int>(num_threads));
    holder->net.opt.use_fp16_packed = (use_fp16 == JNI_TRUE);
    holder->net.opt.use_fp16_storage = (use_fp16 == JNI_TRUE);
    holder->net.opt.use_fp16_arithmetic = false;
    holder->net.opt.use_int8_inference = true;
    holder->net.opt.blob_allocator = &holder->blob_pool;
    holder->net.opt.workspace_allocator = &holder->workspace_pool;

    if (holder->net.load_param(param_path.c_str()) != 0 ||
        holder->net.load_model(bin_path.c_str()) != 0) {
        delete holder;
        return 0L;
    }

    const auto& inputs = holder->net.input_indexes();
    const auto& outputs = holder->net.output_indexes();
    if (inputs.empty() || outputs.empty()) {
        delete holder;
        return 0L;
    }
    holder->input_idx = inputs.front();
    holder->output_idx = outputs.back();
    return static_cast<jlong>(reinterpret_cast<uintptr_t>(holder));
}

SAARTHI_JNI_EXPORT void JNICALL
Java_ai_saarthi_perception_ocr_NativeNcnnBridge_nativeReleaseNet(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jlong handle) {
    OcrNetHolder* holder = from_handle(handle);
    if (holder) {
        holder->net.clear();
        holder->blob_pool.clear();
        holder->workspace_pool.clear();
        delete holder;
    }
}

SAARTHI_JNI_EXPORT jfloatArray JNICALL
Java_ai_saarthi_perception_ocr_NativeNcnnBridge_nativeDetect(
    JNIEnv* env,
    jobject /* thiz */,
    jlong handle,
    jintArray j_argb,
    jint img_w,
    jint img_h,
    jint target_w,
    jint target_h,
    jint pad_w,
    jint pad_h,
    jintArray j_out_dims) {
    OcrNetHolder* holder = from_handle(handle);
    if (!holder || !j_argb || !j_out_dims || img_w <= 0 || img_h <= 0 ||
        target_w <= 0 || target_h <= 0 || pad_w < target_w || pad_h < target_h) {
        return nullptr;
    }
    const jsize expected_len = img_w * img_h;
    if (env->GetArrayLength(j_argb) < expected_len || env->GetArrayLength(j_out_dims) < 2) {
        return nullptr;
    }

    jint* argb = env->GetIntArrayElements(j_argb, nullptr);
    if (!argb) return nullptr;
    argb_to_rgb(argb, expected_len, holder->pixel_scratch, /*bgr=*/false);
    env->ReleaseIntArrayElements(j_argb, argb, JNI_ABORT);

    ncnn::Mat in = ncnn::Mat::from_pixels_resize(
        holder->pixel_scratch.data(),
        ncnn::Mat::PIXEL_RGB,
        img_w,
        img_h,
        target_w,
        target_h);

    ncnn::Mat in_pad;
    if (pad_w == target_w && pad_h == target_h) {
        in_pad = in;
    } else {
        ncnn::copy_make_border(
            in,
            in_pad,
            0,
            pad_h - target_h,
            0,
            pad_w - target_w,
            ncnn::BORDER_CONSTANT,
            114.f);
    }

    const float mean_vals[3] = {0.485f * 255.f, 0.456f * 255.f, 0.406f * 255.f};
    const float norm_vals[3] = {1.f / (0.229f * 255.f), 1.f / (0.224f * 255.f), 1.f / (0.225f * 255.f)};
    in_pad.substract_mean_normalize(mean_vals, norm_vals);

    ncnn::Extractor ex = holder->net.create_extractor();
    if (ex.input(holder->input_idx, in_pad) != 0) return nullptr;

    ncnn::Mat out;
    if (ex.extract(holder->output_idx, out) != 0 || out.w <= 0 || out.h <= 0) {
        return nullptr;
    }

    jint dims[2] = {out.w, out.h};
    env->SetIntArrayRegion(j_out_dims, 0, 2, dims);

    const jsize map_len = static_cast<jsize>(out.w) * static_cast<jsize>(out.h);
    jfloatArray result = env->NewFloatArray(map_len);
    if (!result) return nullptr;

    // Output may have row stride padding; copy row-by-row cleanly.
    for (int y = 0; y < out.h; ++y) {
        env->SetFloatArrayRegion(result, static_cast<jsize>(y) * out.w, out.w, out.row(y));
    }
    return result;
}

SAARTHI_JNI_EXPORT jfloatArray JNICALL
Java_ai_saarthi_perception_ocr_NativeNcnnBridge_nativeRecognize(
    JNIEnv* env,
    jobject /* thiz */,
    jlong handle,
    jintArray j_crop_argb,
    jint crop_w,
    jint crop_h) {
    OcrNetHolder* holder = from_handle(handle);
    if (!holder || !j_crop_argb || crop_w <= 0 || crop_h <= 0) {
        return nullptr;
    }
    const jsize expected_len = crop_w * crop_h;
    if (env->GetArrayLength(j_crop_argb) < expected_len) {
        return nullptr;
    }

    jint* argb = env->GetIntArrayElements(j_crop_argb, nullptr);
    if (!argb) return nullptr;
    argb_to_rgb(argb, expected_len, holder->pixel_scratch, /*bgr=*/true);
    env->ReleaseIntArrayElements(j_crop_argb, argb, JNI_ABORT);

    ncnn::Mat in = ncnn::Mat::from_pixels(
        holder->pixel_scratch.data(),
        ncnn::Mat::PIXEL_BGR,
        crop_w,
        crop_h);
    const float mean_vals[3] = {127.5f, 127.5f, 127.5f};
    const float norm_vals[3] = {1.f / 127.5f, 1.f / 127.5f, 1.f / 127.5f};
    in.substract_mean_normalize(mean_vals, norm_vals);

    ncnn::Extractor ex = holder->net.create_extractor();
    if (ex.input(holder->input_idx, in) != 0) return nullptr;

    ncnn::Mat out;
    if (ex.extract(holder->output_idx, out) != 0 || out.w <= 0 || out.h <= 0) {
        return nullptr;
    }

    // Flat output: [token_0, prob_0, token_1, prob_1, ...]
    std::vector<float> pairs(static_cast<size_t>(out.h) * 2U);
    for (int t = 0; t < out.h; ++t) {
        const float* row = out.row(t);
        int best_idx = 0;
        float max_val = row[0];
        float min_val = row[0];
        float sum_val = 0.f;
        for (int c = 0; c < out.w; ++c) {
            const float v = row[c];
            sum_val += v;
            if (v > max_val) {
                max_val = v;
                best_idx = c;
            }
            if (v < min_val) {
                min_val = v;
            }
        }
        float prob = max_val;
        if (min_val < -1e-3f || max_val > 1.001f || std::fabs(sum_val - 1.0f) > 0.05f) {
            float exp_sum = 0.f;
            for (int c = 0; c < out.w; ++c) {
                exp_sum += std::exp(row[c] - max_val);
            }
            prob = exp_sum > 0.f ? (1.0f / exp_sum) : 0.f;
        }
        pairs[static_cast<size_t>(t) * 2U] = static_cast<float>(best_idx);
        pairs[static_cast<size_t>(t) * 2U + 1U] = prob;
    }

    jfloatArray out_arr = env->NewFloatArray(static_cast<jsize>(pairs.size()));
    if (!out_arr) return nullptr;
    env->SetFloatArrayRegion(out_arr, 0, static_cast<jsize>(pairs.size()), pairs.data());
    return out_arr;
}

SAARTHI_JNI_EXPORT jfloatArray JNICALL
Java_ai_saarthi_perception_ocr_NativeNcnnBridge_nativeDetectRegions(
    JNIEnv* env,
    jobject /* thiz */,
    jlong handle,
    jintArray j_argb,
    jint img_w,
    jint img_h,
    jint target_w,
    jint target_h,
    jintArray j_out_dims) {
    OcrNetHolder* holder = from_handle(handle);
    if (!holder || !j_argb || !j_out_dims || img_w <= 0 || img_h <= 0 ||
        target_w <= 0 || target_h <= 0 || env->GetArrayLength(j_out_dims) < 2) {
        return nullptr;
    }
    const jsize expected_len = img_w * img_h;
    if (env->GetArrayLength(j_argb) < expected_len) return nullptr;

    jint* argb = env->GetIntArrayElements(j_argb, nullptr);
    if (!argb) return nullptr;
    argb_to_rgb(argb, expected_len, holder->pixel_scratch, /*bgr=*/false);
    env->ReleaseIntArrayElements(j_argb, argb, JNI_ABORT);

    ncnn::Mat in = ncnn::Mat::from_pixels_resize(
        holder->pixel_scratch.data(),
        ncnn::Mat::PIXEL_RGB,
        img_w,
        img_h,
        target_w,
        target_h);
    const float mean_vals[3] = {0.485f * 255.f, 0.456f * 255.f, 0.406f * 255.f};
    const float norm_vals[3] = {1.f / (0.229f * 255.f), 1.f / (0.224f * 255.f), 1.f / (0.225f * 255.f)};
    in.substract_mean_normalize(mean_vals, norm_vals);

    ncnn::Extractor ex = holder->net.create_extractor();
    if (ex.input(holder->input_idx, in) != 0) return nullptr;

    ncnn::Mat out;
    if (ex.extract(holder->output_idx, out) != 0 || out.w <= 0 || out.h <= 0) {
        return nullptr;
    }

    jint dims[2] = {out.w, out.h};
    env->SetIntArrayRegion(j_out_dims, 0, 2, dims);

    const jsize len = static_cast<jsize>(out.w) * static_cast<jsize>(out.h);
    jfloatArray res = env->NewFloatArray(len);
    if (!res) return nullptr;
    for (int y = 0; y < out.h; ++y) {
        env->SetFloatArrayRegion(res, static_cast<jsize>(y) * out.w, out.w, out.row(y));
    }
    return res;
}

}  // extern "C"
