// Film Edge's CPU fallback surface renderer, GPL-3.0-or-later.
//
// A formula-for-formula mirror of surface_android.comp, used when Vulkan is
// unavailable, when a frame exceeds the device's storage-buffer range, or when
// a dispatch fails. The two are written against the same expressions on
// purpose: the fallback is only trustworthy if it reads like the shader.
#pragma once

#include <array>
#include <cstdint>
#include <vector>

namespace filmedge {

// The subset of spk_overscan.glsl the compositor calls, in the shader's own
// order and with its own float arithmetic.
namespace cpu {

// spk_trig.glsl: atan2, sin and cos to float accuracy, independent of the
// host libm, so the fallback agrees with the compiled SPIR-V.
float spk_atan01(float z);
float spk_atan2(float y, float x);
float spk_reduce_pio2(float x, int& quadrant);
float spk_sin_poly(float x);
float spk_cos_poly(float x);
float spk_sin(float x);
float spk_cos(float x);
float spk_asin(float u);

// spk_overscan.glsl: the hashes, the gate, the perforations and the film.
uint32_t hash_u(uint32_t x);
float hash_f(int i, uint32_t seed);
float value_noise(float x, uint32_t seed);
float sd_quad(float px, float py, const float* P, uint32_t q0);
float gate_sdf(float sx, float sy, const float* P);
float penumbra(float d, float r);
float perf_sdf(float sx, float sy, const float* P, uint32_t& hole);
float erf_as(float x);
float film_alpha(float sx, float sy, const float* P);

}  // namespace cpu

struct CpuSurfaceInputs {
    const float* params = nullptr;   // 313 floats, the OsP ABI
    const float* surface = nullptr;  // 20 floats, the Android surface block
    const float* mask = nullptr;     // 4 floats per pixel, the rasterised imprints
    const uint32_t* photo = nullptr; // proxy then full source, see surface_android.comp
    uint32_t canvas_width = 0;
    uint32_t canvas_height = 0;
    uint32_t tile_start = 0;
    uint32_t tile_count = 0;
};

/// Renders `inputs.tile_count` pixels starting at `inputs.tile_start` into
/// `out` (one RGBA8 word each), using up to `threads` worker threads.
void renderTile(const CpuSurfaceInputs& inputs, uint32_t* out, unsigned threads);

/// The worker count the fallback uses: hardware concurrency clamped to 1..8.
unsigned defaultThreadCount();

}  // namespace filmedge
