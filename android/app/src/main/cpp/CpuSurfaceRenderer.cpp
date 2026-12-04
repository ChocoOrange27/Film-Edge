// Film Edge's CPU fallback surface renderer, GPL-3.0-or-later.
//
// Every expression below is the one surface_android.comp compiles, with the
// same float width and the same operation order, so the two agree to well
// inside a code value. Where the shader writes `const float x = ...` this file
// writes the same thing; nothing here is a "close enough" approximation.
#include "CpuSurfaceRenderer.h"

#include <algorithm>
#include <cmath>
#include <thread>

namespace filmedge {
namespace cpu {

namespace {
constexpr float SPK_PI = 3.14159265358979323846f;

inline float clampf(float v, float a, float b) { return v < a ? a : (v > b ? b : v); }
inline float minf(float a, float b) { return a < b ? a : b; }
inline float maxf(float a, float b) { return a > b ? a : b; }
inline float mixf(float a, float b, float t) { return a + (b - a) * t; }
inline float mixf3(float a, float b, float t) { return a * (1.0f - t) + b * t; }
inline float smoothstepf(float e0, float e1, float x) {
    const float t = clampf((x - e0) / (e1 - e0), 0.0f, 1.0f);
    return t * t * (3.0f - 2.0f * t);
}
inline float lengthf(float x, float y) { return std::sqrt(x * x + y * y); }

// GLSL's `pow` is undefined for a negative base; the shader clamps first where
// that can happen, and this mirrors those clamps rather than inventing its own.
inline float powf(float b, float e) { return std::pow(b, e); }

struct Vec3 {
    float x = 0, y = 0, z = 0;
    Vec3() = default;
    Vec3(float a, float b, float c) : x(a), y(b), z(c) {}
    Vec3 operator+(const Vec3& o) const { return {x + o.x, y + o.y, z + o.z}; }
    Vec3 operator-(const Vec3& o) const { return {x - o.x, y - o.y, z - o.z}; }
    Vec3 operator*(float s) const { return {x * s, y * s, z * s}; }
    Vec3 operator*(const Vec3& o) const { return {x * o.x, y * o.y, z * o.z}; }
    Vec3& operator+=(const Vec3& o) { x += o.x; y += o.y; z += o.z; return *this; }
    Vec3& operator*=(float s) { x *= s; y *= s; z *= s; return *this; }
};

inline Vec3 mix3(const Vec3& a, const Vec3& b, float t) {
    return {mixf3(a.x, b.x, t), mixf3(a.y, b.y, t), mixf3(a.z, b.z, t)};
}
inline Vec3 clamp3(const Vec3& v) {
    return {clampf(v.x, 0.0f, 1.0f), clampf(v.y, 0.0f, 1.0f), clampf(v.z, 0.0f, 1.0f)};
}

struct Vec2 {
    float x = 0, y = 0;
};

struct Vec4 {
    float x = 0, y = 0, z = 0, w = 0;
};

inline Vec4 unpackUnorm4x8(uint32_t v) {
    return {float(v & 0xFFu) / 255.0f, float((v >> 8) & 0xFFu) / 255.0f,
            float((v >> 16) & 0xFFu) / 255.0f, float((v >> 24) & 0xFFu) / 255.0f};
}

// round-to-nearest, matching packUnorm4x8's conversion of a clamped float.
inline uint32_t packUnorm4x8(float x, float y, float z, float w) {
    auto q = [](float v) -> uint32_t {
        const float s = clampf(v, 0.0f, 1.0f) * 255.0f + 0.5f;
        return uint32_t(s);
    };
    return q(x) | (q(y) << 8) | (q(z) << 16) | (q(w) << 24);
}

}  // namespace

float spk_atan01(float z) {
    const float z2 = z * z;
    float p = -0.0040540580f;
    p = p * z2 + 0.0218612288f;
    p = p * z2 - 0.0559098861f;
    p = p * z2 + 0.0964200441f;
    p = p * z2 - 0.1390853351f;
    p = p * z2 + 0.1994653599f;
    p = p * z2 - 0.3332985605f;
    p = p * z2 + 0.9999993329f;
    return p * z;
}

float spk_atan2(float y, float x) {
    constexpr float PI = 3.14159265358979323846f;
    constexpr float PI_2 = 1.57079632679489661923f;
    const float ax = std::fabs(x), ay = std::fabs(y);
    if (ax == 0.0f && ay == 0.0f) return 0.0f;
    float r = ay <= ax ? spk_atan01(ay / ax) : PI_2 - spk_atan01(ax / ay);
    if (x < 0.0f) r = PI - r;
    return y < 0.0f ? -r : r;
}

float spk_reduce_pio2(float x, int& quadrant) {
    const float j = std::floor(x * 0.63661977236758134308f + 0.5f);
    quadrant = int(j) & 3;
    return ((x - j * 1.5703125f) - j * 4.8375129699707031e-4f) - j * 7.5497899548918821e-8f;
}

float spk_sin_poly(float x) {
    const float z = x * x;
    return ((-1.9515295891e-4f * z + 8.3321608736e-3f) * z - 1.6666654611e-1f) * z * x + x;
}

float spk_cos_poly(float x) {
    const float z = x * x;
    return ((2.443315711809948e-5f * z - 1.388731625493765e-3f) * z + 4.166664568298827e-2f) * z * z - 0.5f * z + 1.0f;
}

float spk_sin(float x) {
    int q = 0;
    const float r = spk_reduce_pio2(x, q);
    const float v = (q & 1) == 0 ? spk_sin_poly(r) : spk_cos_poly(r);
    return (q & 2) == 0 ? v : -v;
}

float spk_cos(float x) {
    int q = 0;
    const float r = spk_reduce_pio2(x, q);
    const float v = (q & 1) == 0 ? spk_cos_poly(r) : spk_sin_poly(r);
    return ((q + 1) & 2) == 0 ? v : -v;
}

float spk_asin(float u) { return spk_atan2(u, std::sqrt(maxf(1.0f - u * u, 0.0f))); }

uint32_t hash_u(uint32_t x) {
    x ^= x >> 16; x *= 0x7feb352du;
    x ^= x >> 15; x *= 0x846ca68bu;
    x ^= x >> 16;
    return x;
}

float hash_f(int i, uint32_t seed) {
    return float(hash_u(uint32_t(i) * 0x9E3779B9u ^ seed)) * (1.0f / 4294967295.0f);
}

float value_noise(float x, uint32_t seed) {
    const float i0 = std::floor(x), f = x - i0;
    const float w = f * f * (3.0f - 2.0f * f);
    return mixf3(hash_f(int(i0), seed), hash_f(int(i0) + 1, seed), w);
}

float sd_quad(float px, float py, const float* P, uint32_t q0) {
    const float vx[4] = {P[q0], P[q0 + 2u], P[q0 + 4u], P[q0 + 6u]};
    const float vy[4] = {P[q0 + 1u], P[q0 + 3u], P[q0 + 5u], P[q0 + 7u]};
    float d = (px - vx[0]) * (px - vx[0]) + (py - vy[0]) * (py - vy[0]);
    float sgn = 1.0f;
    for (uint32_t i = 0u, j = 3u; i < 4u; j = i, ++i) {
        const float ex = vx[j] - vx[i], ey = vy[j] - vy[i];
        const float wx = px - vx[i], wy = py - vy[i];
        const float ee = ex * ex + ey * ey;
        if (ee < 1e-12f) continue;
        const float t = clampf((wx * ex + wy * ey) / ee, 0.0f, 1.0f);
        const float bx = wx - ex * t, by = wy - ey * t;
        d = minf(d, bx * bx + by * by);
        const bool c0 = py >= vy[i], c1 = py < vy[j], c2 = ex * wy > ey * wx;
        if ((c0 && c1 && c2) || (!c0 && !c1 && !c2)) sgn = -sgn;
    }
    return sgn * std::sqrt(d);
}

float gate_sdf(float sx, float sy, const float* P) {
    constexpr uint32_t P_GS0 = 14u, P_GT0 = 15u, P_GW = 16u, P_GH = 17u, P_GATE_R = 95u;
    constexpr uint32_t P_WOB_A = 20u, P_WOB_PH = 32u, P_N_Q = 99u, P_Q = 100u, kQStride = 10u;
    constexpr uint32_t P_ROUGH_AMP = 180u, P_ROUGH_PERIOD = 181u, P_ROUGH_SEED = 182u;
    const float hw = 0.5f * P[P_GW], hh = 0.5f * P[P_GH];
    const float ds = sx - (P[P_GS0] + hw), dt = sy - (P[P_GT0] + hh);
    const float r = ds > 0.0f ? (dt > 0.0f ? P[P_GATE_R + 2u] : P[P_GATE_R + 1u])
                              : (dt > 0.0f ? P[P_GATE_R + 3u] : P[P_GATE_R + 0u]);
    const float qs = std::fabs(ds) - (hw - r), qt = std::fabs(dt) - (hh - r);
    float d = lengthf(maxf(qs, 0.0f), maxf(qt, 0.0f)) + minf(maxf(qs, qt), 0.0f) - r;
    uint32_t side;
    float along, len;
    if (qs > qt) { side = ds > 0.0f ? 1u : 3u; along = dt + hh; len = 2.0f * hh; }
    else         { side = dt > 0.0f ? 2u : 0u; along = ds + hw; len = 2.0f * hw; }
    const float u = clampf(along / len, 0.0f, 1.0f);
    float w = 0.0f;
    for (uint32_t k = 0u; k < 3u; ++k)
        w += P[P_WOB_A + side * 3u + k] * spk_sin(float(k + 1u) * SPK_PI * u + P[P_WOB_PH + side * 3u + k]);
    d -= w * spk_sin(SPK_PI * u);
    const uint32_t nq = uint32_t(P[P_N_Q]);
    for (uint32_t k = 0u; k < nq; ++k) {
        const uint32_t q = P_Q + kQStride * k;
        float dq;
        if (std::fabs(P[q + 9u]) > 1.5f) {
            const float rrx = maxf(P[q + 2u], 1e-4f), rry = maxf(P[q + 3u], 1e-4f);
            dq = (lengthf((sx - P[q]) / rrx, (sy - P[q + 1u]) / rry) - 1.0f) * minf(rrx, rry);
        } else {
            dq = sd_quad(sx, sy, P, q) - P[q + 8u];
        }
        d = P[q + 9u] > 0.0f ? minf(d, dq) : maxf(d, -dq);
    }
    if (P[P_ROUGH_AMP] > 0.0f) {
        const uint32_t seed = uint32_t(P[P_ROUGH_SEED]);
        const float per = maxf(P[P_ROUGH_PERIOD], 1e-3f);
        d += P[P_ROUGH_AMP] * (value_noise(sx / per, seed) + value_noise(sy / per, seed ^ 0x5bd1e995u) - 1.0f);
    }
    return d;
}

float penumbra(float d, float r) {
    if (r <= 1e-6f) return d < 0.0f ? 1.0f : 0.0f;
    const float u = clampf(-d / r, -1.0f, 1.0f);
    return 0.5f + (u * std::sqrt(maxf(1.0f - u * u, 0.0f)) + spk_asin(u)) * (1.0f / SPK_PI);
}

float perf_sdf(float sx, float sy, const float* P, uint32_t& hole) {
    constexpr uint32_t P_FILM_W = 44u, P_PERF_PITCH = 84u, P_PERF_W = 85u, P_PERF_H = 86u;
    constexpr uint32_t P_PERF_EDGE = 87u, P_PERF_R = 88u, P_PERF_PHASE = 89u, P_PERF_SEED = 187u;
    constexpr uint32_t P_PERF_DT = 283u, P_PERF_SHAPE = 304u, P_PERF_ROWS = 305u;
    constexpr uint32_t P_PERF_RMIN = 306u, P_PERF_RMAX = 307u, P_PERF_JIT = 308u;
    const float W = P[P_FILM_W];
    const float pitch = P[P_PERF_PITCH], ph = P[P_PERF_PHASE];
    const float k = std::floor((sx - ph - 0.5f * P[P_PERF_W]) / pitch + 0.5f);
    const bool top = sy < 0.5f * W;
    if ((P[P_PERF_ROWS] > 0.5f && P[P_PERF_ROWS] < 1.5f && !top) || (P[P_PERF_ROWS] > 1.5f && top)) {
        hole = 0u;
        return 1.0e3f;
    }
    const uint32_t seed = uint32_t(P[P_PERF_SEED]);
    const float jit = P[P_PERF_JIT] > 0.0f ? P[P_PERF_JIT] : 1.0f;
    const float rmin = P[P_PERF_RMIN] > 0.0f ? P[P_PERF_RMIN] : 0.3f;
    const float rmax = P[P_PERF_RMAX] > 0.0f ? P[P_PERF_RMAX] : 0.6f;
    hole = hash_u(uint32_t(int(k) * 2 + (top ? 0 : 1)) * 0x9E3779B9u ^ seed);
    const int hh = int(hole & 0xFFFFu);
    const float j0 = hash_f(hh, seed ^ 0x1u) - 0.5f, j1 = hash_f(hh, seed ^ 0x2u) - 0.5f;
    const float j2 = hash_f(hh, seed ^ 0x3u) - 0.5f, j3 = hash_f(hh, seed ^ 0x4u) - 0.5f;
    const float j4 = hash_f(hh, seed ^ 0x5u) - 0.5f;
    const float wa = P[P_PERF_W] + 0.016f * jit * j2, hc = P[P_PERF_H] + 0.016f * jit * j3;
    const float r = clampf(P[P_PERF_R] + 0.08f * jit * j4, rmin, rmax);
    const float sc = ph + k * pitch + 0.5f * P[P_PERF_W] + 0.020f * jit * j0;
    const float tc = (top ? P[P_PERF_EDGE] + 0.5f * P[P_PERF_H] : W - P[P_PERF_EDGE] - 0.5f * P[P_PERF_H]) +
                     0.024f * jit * j1 + P[P_PERF_DT];
    float d;
    if (P[P_PERF_SHAPE] > 0.5f) {
        const float pdx = sx - sc, pdy = sy - tc;
        d = maxf(lengthf(pdx, pdy) - (0.5f * hc - r), std::fabs(pdx) - (0.5f * wa - r)) - r;
    } else {
        const float qx = std::fabs(sx - sc) - (0.5f * wa - r), qy = std::fabs(sy - tc) - (0.5f * hc - r);
        d = lengthf(maxf(qx, 0.0f), maxf(qy, 0.0f)) + minf(maxf(qx, qy), 0.0f) - r;
    }
    const float rough = 0.001f + 0.003f * hash_f(hh, seed ^ 0x6u);
    d += rough * (value_noise(sx / 0.05f, seed ^ 0x77u) + value_noise(sy / 0.05f, seed ^ 0x99u) - 1.0f) * 2.0f;
    if (hash_f(hh, seed ^ 0x7u) < 0.25f) {
        const float ang = 6.2831853f * hash_f(hh, seed ^ 0x8u);
        const float pbx = sc + spk_cos(ang) * 0.5f * wa, pby = tc + spk_sin(ang) * 0.5f * hc;
        const float sig = 0.020f + 0.030f * hash_f(hh, seed ^ 0x9u);
        const float amp = (hash_f(hh, seed ^ 0xAu) < 0.5f ? -1.0f : 1.0f) *
                          (0.006f + 0.010f * hash_f(hh, seed ^ 0xBu));
        d += amp * std::exp(-((sx - pbx) * (sx - pbx) + (sy - pby) * (sy - pby)) / (sig * sig));
    }
    return d;
}

float erf_as(float x) {
    const float t = 1.0f / (1.0f + 0.3275911f * std::fabs(x));
    const float y = 1.0f - (((((1.061405429f * t - 1.453152027f) * t) + 1.421413741f) * t - 0.284496736f) * t +
                           0.254829592f) * t * std::exp(-x * x);
    return x < 0.0f ? -y : y;
}

float film_alpha(float sx, float sy, const float* P) {
    constexpr uint32_t P_FILM_W = 44u, P_PX = 2u, P_PERFORATED = 83u, P_CARRIER = 199u;
    constexpr float kHoleEdgeSigma = 0.017f;
    const float W = P[P_FILM_W], px = P[P_PX];
    float a = P[P_CARRIER] > 1.5f ? 1.0f : clampf(minf(sy, W - sy) / px + 0.5f, 0.0f, 1.0f);
    if (P[P_PERFORATED] > 0.5f) {
        uint32_t hole;
        const float sigma = std::sqrt(kHoleEdgeSigma * kHoleEdgeSigma + 0.0961f * px * px);
        a *= 0.5f + 0.5f * erf_as(perf_sdf(sx, sy, P, hole) / (1.41421356f * sigma));
    }
    return a;
}

namespace {

// P_* indexes the compositor reads; they are the OsP ABI offsets.
constexpr uint32_t P_CW = 0u, P_PX = 2u, P_FW = 3u, P_FH = 4u, P_GS0 = 14u, P_GT0 = 15u, P_GW = 16u, P_GH = 17u;
constexpr uint32_t P_PENUMBRA = 19u, P_FILM_W = 44u, P_FOG_AMP = 45u, P_FOG_WIDTH = 46u, P_FOG_SEED = 47u;
constexpr uint32_t P_FOG_PERIOD = 48u, P_FOG_R = 49u, P_N_LEAKS = 52u, P_PERFORATED = 83u;
constexpr uint32_t P_FLARE_AMP = 93u, P_FLARE_WIDTH = 94u, P_HOLES_LIGHT = 183u, P_LIGHT_R = 184u;
constexpr uint32_t P_PERF_SEED = 187u, P_WALL_VS = 191u, P_WALL_VT = 192u, P_BASE_R = 194u;
constexpr uint32_t P_WALL_GLOW = 197u, P_WALL_SCATTER = 198u, P_CARRIER = 199u, P_LEAKS = 200u;
constexpr uint32_t P_EDGE_S = 284u, P_EDGE_L = 286u, P_EDGE_U = 288u, P_EDGE_K = 290u, P_EDGE_PH = 292u;
constexpr uint32_t P_EDGE_JIT = 296u, P_EDGE_CORE = 297u, P_EDGE_P0 = 298u, P_EDGE_P1 = 299u, P_EDGE_PA = 300u;
constexpr uint32_t P_EDGE_SHIFT = 301u, P_EDGE_TAIL = 302u, P_EDGE_TLEN = 303u;
constexpr uint32_t P_EDGE_AMP = 311u;
constexpr uint32_t P_LEAK_KIND = 261u, P_LEAK_AMP = 262u, P_LEAK_SC = 263u, P_LEAK_ST = 264u;
constexpr uint32_t P_LEAK_EDGE = 265u, P_LEAK_SIG_A = 266u, P_LEAK_SIG_B = 267u, P_LEAK_DIR = 268u;
constexpr uint32_t P_LEAK_TILT = 269u, P_LEAK_FRONT = 270u, P_LEAK_LAMBDA = 271u, P_LEAK_LEN = 272u;
constexpr uint32_t P_LEAK_CORE = 273u, P_LEAK_REAR_R = 274u, P_LEAK_FRONT_R = 277u;
constexpr uint32_t P_VERTICAL = 13u, P_PERF_ROWS = 305u;
constexpr uint32_t P_NB_PREV = 309u, P_NB_NEXT = 310u;

Vec3 linear_rgb(const Vec3& c) {
    auto f = [](float v) { return v <= 0.04045f ? v / 12.92f : powf((v + 0.055f) / 1.055f, 2.4f); };
    return {f(c.x), f(c.y), f(c.z)};
}

Vec3 display_rgb(const Vec3& c) {
    const Vec3 k = clamp3(c);
    auto f = [](float v) { return v <= 0.0031308f ? 12.92f * v : 1.055f * powf(v, 1.0f / 2.4f) - 0.055f; };
    return {f(k.x), f(k.y), f(k.z)};
}

struct Frame {
    const float* P;
    const float* S;
    const float* mask;
    const uint32_t* photo;
    uint32_t proxy_pixels;

    Vec2 uv(float sx, float sy) const {
        return {sx * S[8] + sy * S[9] + S[10], sx * S[11] + sy * S[12] + S[13]};
    }
    Vec3 source_pixel(uint32_t x, uint32_t y, uint32_t w) const {
        const Vec4 rgba = unpackUnorm4x8(photo[size_t(y) * w + x]);
        return linear_rgb({rgba.x, rgba.y, rgba.z}) * rgba.w;
    }

    Vec4 export_pixel(uint32_t x, uint32_t y, uint32_t w, uint32_t offset) const {
        return unpackUnorm4x8(photo[size_t(offset) + size_t(y) * w + x]);
    }

    Vec4 sample_export(float sx, float sy) const {
        const Vec2 t = uv(sx, sy);
        if (t.x < 0.0f || t.y < 0.0f || t.x > 1.0f || t.y > 1.0f) return {};
        const uint32_t sw = uint32_t(S[14]), sh = uint32_t(S[15]);
        const uint32_t offset = proxy_pixels;
        const float xx = clampf(t.x * float(sw) - 0.5f, 0.0f, float(sw - 1u));
        const float yy = clampf(t.y * float(sh) - 0.5f, 0.0f, float(sh - 1u));
        const uint32_t px = uint32_t(xx), py = uint32_t(yy);
        const uint32_t qx = std::min(px + 1u, sw - 1u), qy = std::min(py + 1u, sh - 1u);
        const float fx = xx - float(px), fy = yy - float(py);
        auto mix4 = [](const Vec4& a, const Vec4& b, float t) -> Vec4 {
            return {mixf3(a.x, b.x, t), mixf3(a.y, b.y, t), mixf3(a.z, b.z, t), mixf3(a.w, b.w, t)};
        };
        const Vec4 top = mix4(export_pixel(px, py, sw, offset), export_pixel(qx, py, sw, offset), fx);
        const Vec4 bottom = mix4(export_pixel(px, qy, sw, offset), export_pixel(qx, qy, sw, offset), fx);
        return mix4(top, bottom, fy);
    }

    Vec3 sample_frame(float fx, float fy, uint32_t w, uint32_t h) const {
        if (w == 0u || h == 0u) return {};
        const float sx = (fx + 0.5f) * P[P_PX] + P[P_GS0];
        const float sy = (fy + 0.5f) * P[P_PX] + P[P_GT0];
        const Vec2 t = uv(sx, sy);
        const float xx = clampf(t.x * float(w) - 0.5f, 0.0f, float(w - 1u));
        const float yy = clampf(t.y * float(h) - 0.5f, 0.0f, float(h - 1u));
        const uint32_t px = uint32_t(xx), py = uint32_t(yy);
        const uint32_t qx = std::min(px + 1u, w - 1u), qy = std::min(py + 1u, h - 1u);
        const float ax = xx - float(px), ay = yy - float(py);
        const Vec3 a = source_pixel(px, py, w), b = source_pixel(qx, py, w);
        const Vec3 c = source_pixel(px, qy, w), d = source_pixel(qx, qy, w);
        return mix3(mix3(a, b, ax), mix3(c, d, ax), ay);
    }

    float neighbour_shift(float x) const {
        if (P[P_NB_NEXT] <= 0.0f) return 0.0f;
        const float mid = P[P_GS0] + 0.5f * P[P_GW];
        if (x > mid + 0.5f * P[P_NB_NEXT]) return P[P_NB_NEXT];
        if (x < mid - 0.5f * P[P_NB_PREV]) return -P[P_NB_PREV];
        return 0.0f;
    }

    Vec3 edge_exposure(float sx, float sy) const {
        Vec3 e;
        const float W = P[P_FILM_W];
        const float shift = neighbour_shift(sx);
        const bool nb = P[P_NB_NEXT] > 0.0f;
        const float sgx = sx - shift, sgy = sy;
        // gate_flare_and_fog.glsl, verbatim.
        const float d_gate = gate_sdf(sgx, sgy, P);
        if (P[P_FLARE_AMP] > 0.0f && d_gate > -0.02f && d_gate < 6.0f * P[P_FLARE_WIDTH]) {
            const float px = P[P_PX];
            const float in_s = clampf(sgx, P[P_GS0] + 0.12f, P[P_GS0] + P[P_GW] - 0.12f) + (nb ? 0.0f : shift);
            const float in_t = clampf(sy, P[P_GT0] + 0.12f, P[P_GT0] + P[P_GH] - 0.12f);
            float fx, fy;
            if (P[P_VERTICAL] < 0.5f) { fx = (in_s - P[P_GS0]) / px - 0.5f; fy = (in_t - P[P_GT0]) / px - 0.5f; }
            else                      { fx = (P[P_GT0] + P[P_GH] - in_t) / px - 0.5f; fy = (in_s - P[P_GS0]) / px - 0.5f; }
            const Vec3 edge_light = sample_frame(fx, fy, uint32_t(P[P_FW]), uint32_t(P[P_FH]));
            const float prof = std::exp(-maxf(d_gate, 0.0f) / P[P_FLARE_WIDTH]);
            e += edge_light * (P[P_FLARE_AMP] * prof);
        }
        const float d_top = maxf(sy, 0.0f), d_bot = maxf(W - sy, 0.0f);
        const uint32_t seed = uint32_t(P[P_FOG_SEED]);
        const float period = maxf(P[P_FOG_PERIOD], 0.1f);
        const float nz = 0.6f * value_noise(sx / period, seed) +
                         0.4f * value_noise(sx / (0.37f * period), seed ^ 0xA5A5A5A5u);
        float fog = P[P_FOG_AMP] * std::exp(-minf(d_top, d_bot) / maxf(P[P_FOG_WIDTH], 1e-3f)) * (0.3f + 0.7f * nz);
        const uint32_t nl = uint32_t(P[P_N_LEAKS]);
        for (uint32_t k = 0u; k < nl; ++k) {
            const uint32_t b = P_LEAKS + 5u * k;
            const float dd = P[b + 1u] < 0.5f ? d_top : d_bot;
            const float ds = sx - P[b];
            fog += P[b + 2u] * std::exp(-ds * ds / (2.0f * P[b + 3u] * P[b + 3u])) * std::exp(-dd / P[b + 4u]);
        }
        e += Vec3(P[P_FOG_R], P[P_FOG_R + 1u], P[P_FOG_R + 2u]) * fog;
        // The upstream light-leak field. MaterialParams leaves its parameters at
        // zero, so this is dead on the Film Edge path, but a mirror that dropped
        // it would silently diverge if a caller ever set them.
        if (P[P_LEAK_KIND] > 0.5f || P[P_EDGE_AMP] > 0.0f) e += leak_field(sx, sy);
        return e;
    }

    Vec3 leak_edge(float sx, float sy, const Vec3& rear, const Vec3& front, float amp, float f) const {
        const float W = P[P_FILM_W];
        if (sy < 0.0f || sy > W) return {};
        const float s = sx + P[P_EDGE_SHIFT];
        Vec3 e;
        for (uint32_t k = 0u; k < 2u; ++k) {
            const float d = maxf(k == 0u ? sy : W - sy, 0.0f);
            const float p1 = P[P_EDGE_PH + 2u * k], p2 = P[P_EDGE_PH + 2u * k + 1u];
            const float k1 = P[P_EDGE_K], k2 = P[P_EDGE_K + 1u];
            const float w = 0.55f * spk_sin(k1 * s + p1) + 0.33f * spk_sin(k2 * s + p2) +
                            0.12f * spk_sin(2.9f * k2 * s + p1 + p2);
            const float w2 = 0.6f * spk_sin(k1 * s + p2 + 2.1f) + 0.4f * spk_sin(k2 * s + p1 + 0.7f);
            const float len = maxf(P[P_EDGE_L + k] * std::exp2(P[P_EDGE_U + k] * w), 1e-3f);
            const float str = P[P_EDGE_S + k] * std::exp2(P[P_EDGE_JIT] * (0.6f * w + 0.4f * w2));
            const float tlen = len * maxf(P[P_EDGE_TLEN], 1.0f);
            float p = std::exp(-d / len) + P[P_EDGE_TAIL] * std::exp(-d / tlen);
            const float rows = P[P_PERF_ROWS];
            const bool row_here = rows < 0.5f || (rows < 1.5f ? k == 0u : k == 1u);
            if (P[P_EDGE_PA] > 0.0f && row_here) {
                const float dh = maxf(maxf(P[P_EDGE_P0] - d, d - P[P_EDGE_P1]), 0.0f);
                p += P[P_EDGE_PA] * std::exp(-dh / tlen);
            }
            const float core = std::exp(-d / (len * maxf(P[P_EDGE_CORE], 1e-3f)));
            e += (rear * ((1.0f - f) * p) + front * (f * core)) * str;
        }
        return e * amp;
    }

    Vec3 leak_kind_field(float sx, float sy, float kind, const Vec3& rear, const Vec3& front) const {
        const float W = P[P_FILM_W], amp = P[P_LEAK_AMP], f = P[P_LEAK_FRONT];
        const float d_edge = maxf(P[P_LEAK_EDGE] < 0.5f ? sy : W - sy, 0.0f);
        const float across = std::exp(-d_edge / maxf(P[P_LEAK_LAMBDA], 1e-3f));
        float p, core;
        if (kind < 1.5f) {
            const float d = sx - P[P_LEAK_SC] + P[P_LEAK_TILT] * (sy - 0.5f * W);
            const float sig = d * P[P_LEAK_DIR] > 0.0f ? P[P_LEAK_SIG_A] : P[P_LEAK_SIG_B];
            p = std::exp(-0.5f * d * d / maxf(sig * sig, 1e-6f));
            const float c = P[P_LEAK_CORE];
            core = std::exp(-0.5f * d * d / maxf(c * c, 1e-6f));
        } else if (kind < 2.5f) {
            const float x = (sx - P[P_LEAK_SC]) * P[P_LEAK_DIR] + P[P_LEAK_TILT] * (sy - 0.5f * W);
            const float len = maxf(P[P_LEAK_LEN], 1e-3f);
            p = std::exp(-maxf(x, -0.5f * len) / len);
            core = p;
        } else {
            const float ddx = sx - P[P_LEAK_SC], ddy = sy - P[P_LEAK_ST];
            const float ca = spk_cos(P[P_LEAK_TILT]), sa = spk_sin(P[P_LEAK_TILT]);
            const float qx = ca * ddx + sa * ddy, qy = (ca * ddy - sa * ddx) / maxf(P[P_LEAK_SIG_B], 0.1f);
            const float rho = lengthf(qx, qy), th = rho > 0.0f ? spk_atan2(qy, qx) : 0.0f;
            const float ph = 6.2831853f * P[P_LEAK_DIR];
            const float edge = 0.55f * spk_cos(2.0f * th + ph) + 0.30f * spk_cos(3.0f * th + 2.7f * ph + 1.3f) +
                               0.15f * spk_cos(5.0f * th + 4.1f * ph + 2.1f);
            const float r = maxf(P[P_LEAK_LEN], 1e-3f) * (1.0f + P[P_LEAK_CORE] * edge);
            const float u = rho / r;
            const float window = std::exp(-u * u * u * u);
            const float scatter = std::exp(-maxf(rho - r, 0.0f) / maxf(P[P_LEAK_SIG_A], 1e-3f));
            p = 8.0f * window + 0.125f * scatter;
            return (rear * ((1.0f - f) * p) + front * (f * p)) * amp;
        }
        return (rear * ((1.0f - f) * p) + front * (f * core)) * (amp * across);
    }

    Vec3 leak_field(float sx, float sy) const {
        const float kind = P[P_LEAK_KIND];
        const Vec3 rear(P[P_LEAK_REAR_R], P[P_LEAK_REAR_R + 1u], P[P_LEAK_REAR_R + 2u]);
        const Vec3 front(P[P_LEAK_FRONT_R], P[P_LEAK_FRONT_R + 1u], P[P_LEAK_FRONT_R + 2u]);
        Vec3 e;
        if (kind > 0.5f) e = leak_kind_field(sx, sy, kind, rear, front);
        if (P[P_EDGE_AMP] > 0.0f) e += leak_edge(sx, sy, rear, front, P[P_EDGE_AMP], P[P_LEAK_FRONT]);
        return e;
    }

    void hole_light(float sx, float sy, Vec3& c, Vec3& light) const {
        // hole_light.glsl, verbatim.
        const bool white = P[P_HOLES_LIGHT] > 0.5f;
        if (P[P_PERFORATED] > 0.5f) {
            uint32_t hole;
            const float d = perf_sdf(sx, sy, P, hole);
            const uint32_t seed = uint32_t(P[P_PERF_SEED]);
            const int h = int(hole & 0xFFFFu);
            if (d > -0.03f && d < 0.15f) {
                const float e = 0.003f;
                uint32_t hh;
                const float gx = perf_sdf(sx + e, sy, P, hh) - perf_sdf(sx - e, sy, P, hh);
                const float gy = perf_sdf(sx, sy + e, P, hh) - perf_sdf(sx, sy - e, P, hh);
                const float gl = maxf(lengthf(gx, gy), 1e-6f);
                const float nx = gx / gl, ny = gy / gl;
                const float per_hole = 0.4f + 0.6f * hash_f(h, seed ^ 0xE1u);
                const float patch_k = smoothstepf(0.25f, 0.75f, 0.5f * (value_noise(sx / 0.35f, seed ^ uint32_t(h)) +
                                                                       value_noise(sy / 0.35f, seed ^ uint32_t(h) ^ 0x3Cu)));
                const float side = 0.6f + 0.8f * maxf(0.0f, nx * P[P_WALL_VS] + ny * P[P_WALL_VT]);
                const float k = per_hole * patch_k * side;
                const Vec3 tint = mix3(Vec3(1.0f, 1.0f, 1.0f), Vec3(P[P_BASE_R], P[P_BASE_R + 1u], P[P_BASE_R + 2u]), 0.3f);
                const float lam = P[P_WALL_SCATTER];
                if (d >= 0.0f) {
                    const float lift = P[P_WALL_GLOW] * k * std::exp(-d / lam);
                    // `c += lift * tint * (white ? light : vec3(1.0))`
                    const Vec3 src = white ? light : Vec3(1.0f, 1.0f, 1.0f);
                    c += tint * src * lift;
                } else if (white && hash_f(h, seed ^ 0xE4u) < 0.5f) {
                    // `light *= 1.0 - 0.12 * k * (1.0 - tint) * exp(d / 0.012)`
                    const float damp = 0.12f * k * std::exp(d / 0.012f);
                    light.x *= 1.0f - damp * (1.0f - tint.x);
                    light.y *= 1.0f - damp * (1.0f - tint.y);
                    light.z *= 1.0f - damp * (1.0f - tint.z);
                }
            }
            if (white && d >= 0.0f) {
                const float fl = 0.012f * hash_f(h, seed ^ 0xC4u) * (hash_f(h, seed ^ 0xC5u) >= 0.5f ? 1.0f : 0.0f);
                c += light * (fl * std::exp(-d / 0.025f));
            }
        }
    }

    Vec4 leak_layer(float sx, float sy) const {
        if (S[16] <= 0.0f) return {};
        const float u = (sx - S[17]) / maxf(S[18] - S[17], 1e-4f);
        const float v = sy / maxf(P[P_FILM_W], 1e-4f);
        if (u < 0.0f || u > 1.0f || v < 0.0f || v > 1.0f) return {};
        const float r = clampf(lengthf(u, v - 0.35f) / 0.85f, 0.0f, 1.0f);
        const Vec3 c0(1.0f, 0.7725490196f, 0.5411764706f);
        const Vec3 c1(0.9294117647f, 0.3725490196f, 0.1450980392f);
        const Vec3 c2(0.6274509804f, 0.0f, 0.0f);
        Vec3 rgb;
        float alpha;
        if (r <= 0.15f) {
            const float t = r / 0.15f;
            rgb = mix3(c0, c1, t);
            alpha = mixf(0.90f, 0.62f, t);
        } else {
            const float t = (r - 0.15f) / 0.85f;
            rgb = mix3(c1, c2, t);
            alpha = mixf(0.62f, 0.0f, t);
        }
        return {rgb.x, rgb.y, rgb.z, alpha * minf(0.85f, S[16] * 0.22f)};
    }

    uint32_t shade(uint32_t i, uint32_t cw) const {
        const uint32_t pixel = S_tile_start + i;
        const float sx = canvas_to_film_x(float(pixel % cw), float(pixel / cw));
        const float sy = canvas_to_film_y(float(pixel % cw), float(pixel / cw));
        const float sgx = sx - neighbour_shift(sx), sgy = sy;
        const float d = gate_sdf(sgx, sgy, P);
        const float gate = penumbra(d, P[P_PENUMBRA]);
        const float body = film_alpha(sx, sy, P);
        const bool holeBacking = P[P_PERFORATED] > 0.5f && S[0] <= 0.5f;
        const Vec3 base(S[3], S[4], S[5]);
        const Vec4 mark{mask[size_t(i) * 4u], mask[size_t(i) * 4u + 1u], mask[size_t(i) * 4u + 2u], mask[size_t(i) * 4u + 3u]};

        if (S[16] <= 0.0f && S[7] > 0.5f && d < -maxf(0.25f, 2.0f * P[P_PX]) && gate >= 1.0f && body >= 1.0f && mark.w == 0.0f) {
            const Vec4 src = sample_export(sgx, sgy);
            const Vec3 dbg = display_rgb(base);
            return packUnorm4x8(src.x + (1.0f - src.w) * dbg.x, src.y + (1.0f - src.w) * dbg.y,
                                src.z + (1.0f - src.w) * dbg.z, 1.0f);
        }

        const uint32_t seed = uint32_t(P[P_FOG_SEED]);
        const float grain = (hash_f(int(std::floor(sx / 0.006f)) + 7919 * int(std::floor(sy / 0.006f)), seed) - 0.5f) *
                            minf(1.0f, 0.024f / P[P_PX]);
        const float mottle = value_noise(sx / 0.47f, seed ^ 0x19u) * value_noise(sy / 0.39f, seed ^ 0x43u) - 0.25f;
        const Vec3 rebate = base * (1.0f + grain * 0.34f + mottle * 0.10f);
        Vec3 exposure = (edge_exposure(sx, sy) + Vec3(mark.x, mark.y, mark.z) * S[1]) * (1.0f + grain * 0.15f + mottle * 0.08f);
        auto pow3 = [](float v, float e) { return powf(maxf(v, 0.0f), e); };
        Vec3 c;
        c.x = rebate.x + (1.0f - rebate.x) * (1.0f - std::exp(-pow3(exposure.x, S[6])));
        c.y = rebate.y + (1.0f - rebate.y) * (1.0f - std::exp(-pow3(exposure.y, S[6])));
        c.z = rebate.z + (1.0f - rebate.z) * (1.0f - std::exp(-pow3(exposure.z, S[6])));
        Vec3 light(P[P_LIGHT_R], P[P_LIGHT_R + 1u], P[P_LIGHT_R + 2u]);
        hole_light(sx, sy, c, light);
        const Vec3 cdisp = display_rgb(c);
        const uint32_t background = packUnorm4x8(cdisp.x, cdisp.y, cdisp.z, 1.0f);

        float alpha = 1.0f - std::exp(-3.0f * mark.w * S[2]);
        Vec3 foreground = Vec3(1.0f, 0.40f, 0.13f) * std::sqrt(maxf(0.05f, S[2]));
        foreground = Vec3(minf(1.0f, foreground.x), minf(1.0f, foreground.y), minf(1.0f, foreground.z));
        if (holeBacking) {
            const float holeAlpha = 1.0f - body, combined = holeAlpha + alpha * body;
            if (combined > 0.0f) {
                const Vec3 dl = display_rgb(light);
                foreground = Vec3((dl.x * holeAlpha + foreground.x * alpha * body) / combined,
                                  (dl.y * holeAlpha + foreground.y * alpha * body) / combined,
                                  (dl.z * holeAlpha + foreground.z * alpha * body) / combined);
            } else {
                foreground = Vec3(0.0f, 0.0f, 0.0f);
            }
            alpha = combined;
        }
        const uint32_t overlay = packUnorm4x8(foreground.x, foreground.y, foreground.z, alpha);

        const uint32_t coverage = packUnorm4x8(gate, body, 0.0f, 0.0f);
        const Vec4 cov = unpackUnorm4x8(coverage);
        Vec4 src{};
        if (cov.x > 0.0f) {
            const Vec4 src0 = sample_export(sgx, sgy);
            src = {src0.x * cov.x, src0.y * cov.x, src0.z * cov.x, src0.w * cov.x};
        }
        const Vec3 bg = {unpackUnorm4x8(background).x, unpackUnorm4x8(background).y, unpackUnorm4x8(background).z};
        const Vec3 photoOverBase(src.x + (1.0f - src.w) * bg.x, src.y + (1.0f - src.w) * bg.y, src.z + (1.0f - src.w) * bg.z);
        const Vec4 leak = leak_layer(sx, sy);
        const Vec3 withLeak = mix3(photoOverBase, Vec3(leak.x, leak.y, leak.z), leak.w);
        const Vec4 front = unpackUnorm4x8(overlay);
        const float opacity = P[P_PERFORATED] > 0.5f && S[0] > 0.5f ? cov.y : 1.0f;
        const Vec3 result = mix3(withLeak, Vec3(front.x, front.y, front.z), front.w);
        if (S[19] > 0.5f) {
            return packUnorm4x8(result.x * opacity, result.y * opacity, result.z * opacity, opacity);
        }
        if (opacity == 0.0f) return packUnorm4x8(0.0f, 0.0f, 0.0f, 0.0f);
        return packUnorm4x8(result.x, result.y, result.z, opacity);
    }

    // canvas_to_film, split so shade() reads like the shader.
    float canvas_to_film_x(float x, float y) const {
        const float u = (x + 0.5f) * P[P_PX] - P[11];
        const float v = (y + 0.5f) * P[P_PX] - P[12];
        return P[5] * u + P[6] * v + P[9];
    }
    float canvas_to_film_y(float x, float y) const {
        const float u = (x + 0.5f) * P[P_PX] - P[11];
        const float v = (y + 0.5f) * P[P_PX] - P[12];
        return P[7] * u + P[8] * v + P[10];
    }

    uint32_t S_tile_start = 0;
};

}  // namespace

}  // namespace cpu

unsigned defaultThreadCount() {
    const unsigned hw = std::thread::hardware_concurrency();
    return std::min(8u, std::max(1u, hw == 0u ? 1u : hw));
}

void renderTile(const CpuSurfaceInputs& inputs, uint32_t* out, unsigned threads) {
    if (inputs.tile_count == 0) return;
    cpu::Frame frame;
    frame.P = inputs.params;
    frame.S = inputs.surface;
    frame.mask = inputs.mask;
    frame.photo = inputs.photo;
    frame.proxy_pixels = uint32_t(inputs.params[cpu::P_FW]) * uint32_t(inputs.params[cpu::P_FH]);
    frame.S_tile_start = inputs.tile_start;
    const uint32_t cw = inputs.canvas_width;

    const unsigned workers = std::min(std::max(1u, threads), inputs.tile_count);
    if (workers <= 1) {
        for (uint32_t i = 0; i < inputs.tile_count; ++i) out[i] = frame.shade(i, cw);
        return;
    }
    std::vector<std::thread> pool;
    pool.reserve(workers);
    const uint32_t chunk = (inputs.tile_count + workers - 1u) / workers;
    for (unsigned w = 0; w < workers; ++w) {
        const uint32_t first = uint32_t(w) * chunk;
        if (first >= inputs.tile_count) break;
        const uint32_t last = std::min(inputs.tile_count, first + chunk);
        pool.emplace_back([&frame, out, cw, first, last] {
            for (uint32_t i = first; i < last; ++i) out[i] = frame.shade(i, cw);
        });
    }
    for (auto& thread : pool) thread.join();
}

}  // namespace filmedge
