// Film Edge's Android renderer: Vulkan compute when the device offers it, a
// threaded CPU mirror of the same shader otherwise. GPL-3.0-or-later.
#include "AndroidRenderer.h"

#include "CpuSurfaceRenderer.h"
#include "edge_raster.hpp"
#include "gpu.hpp"
#include "json.hpp"

#include <algorithm>
#include <array>
#include <chrono>
#include <cmath>
#include <cstdlib>
#include <cstring>
#include <stdexcept>
#include <string>
#include <vector>

// The generated kernel table drops the upstream probes, so these two queries
// live in vulkan_gpu_android.cpp rather than in gpu.hpp. They are defined in
// the global spk::gpu, so the declaration goes before this file's namespace.
namespace spk::gpu {
class Gpu;
uint32_t film_edge_kernel_bindings(const char* name);
uint64_t film_edge_max_storage_buffer_range(const Gpu* gpu);
}  // namespace spk::gpu

namespace filmedge {

namespace {

using spk::Json;
using spk::gpu::Arg;
using spk::gpu::BufferRef;
using spk::gpu::Gpu;

#include "imprint_types.inc"
#include "date_blur.inc"

struct OverscanLayout {
    spk::edge_raster::Affine transform;
    double px;
    int canvas_w, canvas_h;
};

void film_to_canvas_px(const OverscanLayout& layout, double s, double t, double& x, double& y) {
    layout.transform.apply(s, t, x, y);
}

#include "rasterise.inc"

template <size_t N, typename Number = float>
std::array<Number, N> numbers(const Json& json) {
    if (json.items().size() != N) throw std::runtime_error("Invalid material parameter block");
    std::array<Number, N> result;
    for (size_t i = 0; i < N; ++i) result[i] = static_cast<Number>(json.items()[i].as_double());
    return result;
}

Op mark_op(const Json& mark) {
    Op op;
    const auto& kind = mark.at("type").as_string();
    op.s = mark.at("s").as_double();
    op.t = mark.at("t").as_double();
    op.gain = mark.at("gain").as_double(1.0);
    if (kind == "poly") {
        op.kind = Op::Poly;
        for (const auto& point : mark.at("points").items()) op.pts.push_back(point.as_double());
        if (op.pts.size() < 6 || op.pts.size() % 2) throw std::runtime_error("Invalid imprint polygon");
    } else if (kind == "circle") {
        op.kind = Op::Circle;
        op.pts = {op.s, op.t};
        op.size_mm = mark.at("r").as_double();
    } else {
        op.text = mark.at("text").as_string();
        const auto& family = mark.at("nativeFont").as_string();
        const auto& weight = mark.at("weight").as_string();
        if (family == "Menlo-Bold") op.font = "Menlo-Bold";
        else if (weight == "regular") op.font = "HelveticaNeue";
        else if (weight == "medium") op.font = "HelveticaNeue-Medium";
        op.size_mm = mark.at("nativeSizeMM").as_double(mark.at("sizeMM").as_double(1.0));
        op.hscale = mark.at("nativeHscale").as_double(mark.at("hscale").as_double(1.0));
        op.tracking_mm = mark.at("trackingMM").as_double();
        op.scale_advances = mark.at("scaleAdvances").as_bool();
    }
    return op;
}

std::vector<Group> edge_groups(const Json& request) {
    std::vector<Group> groups;
    for (const auto& mark : request.at("edge").items()) {
        const auto colour = numbers<3, double>(mark.at("rgb"));
        auto group = std::find_if(groups.begin(), groups.end(), [&](const Group& g) {
            return std::equal(colour.begin(), colour.end(), g.exposure);
        });
        if (group == groups.end()) {
            group = groups.insert(groups.end(), Group{});
            std::copy(colour.begin(), colour.end(), group->exposure);
            group->blur_mm = request.at("blurMM").as_double(0.022);
        }
        group->ops.push_back(mark_op(mark));
    }
    return groups;
}

void add_coverage(const OverscanLayout& layout, const Group& group, int first, int rows,
                  std::vector<std::array<float, 4>>& mask) {
    if (group.ops.empty()) return;
    int x, y, width, height;
    std::vector<float> coverage;
    if (!rasterise(layout, group, coverage, x, y, width, height)) return;
    for (int yy = std::max(first, y); yy < std::min(first + rows, y + height); ++yy) {
        for (int xx = 0; xx < width; ++xx) {
            const float alpha = coverage[size_t(yy - y) * width + xx];
            auto& pixel = mask[size_t(yy - first) * layout.canvas_w + x + xx];
            if (group.factory) {
                for (int c = 0; c < 3; ++c) pixel[c] += alpha * float(group.exposure[c]);
            } else pixel[3] = alpha;
        }
    }
}

/// RAII over AndroidBitmap_lockPixels: the lock is released on every path,
/// including an exception thrown while the pixels are in use.
class BitmapPixels {
public:
    BitmapPixels(JNIEnv* env, jobject bitmap) : env_(env), bitmap_(bitmap) {
        if (AndroidBitmap_getInfo(env, bitmap, &info_) != ANDROID_BITMAP_RESULT_SUCCESS) {
            throw std::runtime_error("AndroidBitmap_getInfo failed");
        }
        if (info_.format != ANDROID_BITMAP_FORMAT_RGBA_8888) {
            throw std::runtime_error("Bitmap must be ANDROID_BITMAP_FORMAT_RGBA_8888");
        }
        if (AndroidBitmap_lockPixels(env, bitmap, &pixels_) != ANDROID_BITMAP_RESULT_SUCCESS || !pixels_) {
            throw std::runtime_error("AndroidBitmap_lockPixels failed");
        }
    }
    ~BitmapPixels() { AndroidBitmap_unlockPixels(env_, bitmap_); }
    BitmapPixels(const BitmapPixels&) = delete;
    BitmapPixels& operator=(const BitmapPixels&) = delete;

    void* pixels() const { return pixels_; }
    const AndroidBitmapInfo& info() const { return info_; }

private:
    JNIEnv* env_;
    jobject bitmap_;
    void* pixels_ = nullptr;
    AndroidBitmapInfo info_{};
};

/// Copies a bitmap's rows into a tightly packed RGBA8 buffer, premultiplying
/// when the source is not already premultiplied.
void readRows(const BitmapPixels& bitmap, uint32_t* out, bool premultiply) {
    const auto& info = bitmap.info();
    const uint8_t* base = static_cast<const uint8_t*>(bitmap.pixels());
    const size_t row_bytes = size_t(info.width) * 4u;
    for (uint32_t y = 0; y < info.height; ++y) {
        const uint8_t* src = base + size_t(y) * info.stride;
        uint32_t* dst = out + size_t(y) * info.width;
        if (!premultiply) {
            std::memcpy(dst, src, row_bytes);
            continue;
        }
        for (uint32_t x = 0; x < info.width; ++x) {
            const uint8_t* p = src + size_t(x) * 4u;
            const uint32_t a = p[3];
            if (a == 255u) {
                dst[x] = uint32_t(p[0]) | (uint32_t(p[1]) << 8) | (uint32_t(p[2]) << 16) | (uint32_t(a) << 24);
            } else if (a == 0u) {
                dst[x] = 0u;
            } else {
                // Round to nearest, matching the premultiplied form the shader expects.
                const uint32_t r = (uint32_t(p[0]) * a + 127u) / 255u;
                const uint32_t g = (uint32_t(p[1]) * a + 127u) / 255u;
                const uint32_t b = (uint32_t(p[2]) * a + 127u) / 255u;
                dst[x] = r | (g << 8) | (b << 16) | (a << 24);
            }
        }
    }
}

/// Computes the target dimensions of the box-filtered scatter proxy.
void proxyDimensions(uint32_t width, uint32_t height, uint32_t max_side,
                     uint32_t& out_width, uint32_t& out_height) {
    const double scale = std::min(1.0, double(max_side) / double(std::max(width, height)));
    out_width = std::max(1u, uint32_t(std::lround(width * scale)));
    out_height = std::max(1u, uint32_t(std::lround(height * scale)));
}

/// Writes a box-filtered straight-alpha scatter proxy directly into `proxy`.
void buildProxyInto(const uint32_t* premultiplied, uint32_t width, uint32_t height,
                    uint32_t* proxy, uint32_t out_width, uint32_t out_height) {
    for (uint32_t y = 0; y < out_height; ++y) {
        const uint32_t y0 = uint32_t(uint64_t(y) * height / out_height);
        const uint32_t y1 = std::max(y0 + 1u, uint32_t(uint64_t(y + 1u) * height / out_height));
        for (uint32_t x = 0; x < out_width; ++x) {
            const uint32_t x0 = uint32_t(uint64_t(x) * width / out_width);
            const uint32_t x1 = std::max(x0 + 1u, uint32_t(uint64_t(x + 1u) * width / out_width));
            uint64_t sr = 0, sg = 0, sb = 0, sa = 0, n = 0;
            for (uint32_t yy = y0; yy < y1 && yy < height; ++yy) {
                for (uint32_t xx = x0; xx < x1 && xx < width; ++xx) {
                    const uint32_t p = premultiplied[size_t(yy) * width + xx];
                    sr += p & 0xFFu;
                    sg += (p >> 8) & 0xFFu;
                    sb += (p >> 16) & 0xFFu;
                    sa += (p >> 24) & 0xFFu;
                    ++n;
                }
            }
            if (n == 0) {
                proxy[size_t(y) * out_width + x] = 0u;
                continue;
            }
            const uint32_t a = uint32_t((sa + n / 2u) / n);
            // Undo the source's premultiplication so the proxy is straight alpha.
            const uint32_t r = sa ? uint32_t(std::min<uint64_t>(255u, (sr * 255u + sa / 2u) / sa)) : 0u;
            const uint32_t g = sa ? uint32_t(std::min<uint64_t>(255u, (sg * 255u + sa / 2u) / sa)) : 0u;
            const uint32_t b = sa ? uint32_t(std::min<uint64_t>(255u, (sb * 255u + sa / 2u) / sa)) : 0u;
            proxy[size_t(y) * out_width + x] = r | (g << 8) | (b << 16) | (a << 24);
        }
    }
}

}  // namespace

struct AndroidRenderer::Impl {
    std::unique_ptr<Gpu> gpu;
    std::string shader_dir;
    std::string font_dir;
    std::string gpu_name;
    std::string vulkan_error;
    uint64_t storage_range = 0;
};

AndroidRenderer::AndroidRenderer() = default;
AndroidRenderer::~AndroidRenderer() { dispose(); }

std::string AndroidRenderer::init(const std::string& shader_dir, const std::string& font_dir) {
    std::lock_guard<std::mutex> lock(mutex_);
    impl_ = std::make_unique<Impl>();
    impl_->shader_dir = shader_dir;
    impl_->font_dir = font_dir;
    // edge_raster caches its font directory on first use, so this must be set
    // before the first imprint is rasterised.
    setenv("SPEKTRALAB_FONT_DIR", font_dir.c_str(), 1);
    std::string error;
    Gpu* created = Gpu::create_vulkan(shader_dir, error);
    if (created) {
        impl_->gpu.reset(created);
        impl_->gpu_name = created->device_name();
        impl_->storage_range = spk::gpu::film_edge_max_storage_buffer_range(created);
    } else {
        impl_->vulkan_error = error;
    }
    Json reply = Json::object();
    reply.set("backend", Json(std::string(created ? "spektralab-vulkan" : "spektralab-cpu")));
    reply.set("gpu", Json(impl_->gpu_name));
    reply.set("maxStorageBufferRange", Json(double(impl_->storage_range)));
    reply.set("vulkanError", Json(impl_->vulkan_error));
    return reply.dump();
}

void AndroidRenderer::dispose() {
    std::lock_guard<std::mutex> lock(mutex_);
    impl_.reset();
}

std::string AndroidRenderer::renderBitmap(JNIEnv* env, const std::string& payload_json,
                                          const std::vector<uint8_t>& proxy_rgba, int proxy_width,
                                          int proxy_height, jobject source_bitmap, jobject out_bitmap,
                                          bool force_cpu) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (!impl_) throw std::runtime_error("Renderer is not initialised");
    const auto started = std::chrono::steady_clock::now();

    Json request;
    std::string parse_error;
    if (!Json::parse(payload_json, request, parse_error)) throw std::runtime_error(parse_error);

    const int width = request.at("width").as_int(), height = request.at("height").as_int();
    const double width_mm = request.at("widthMM").as_double(), height_mm = request.at("heightMM").as_double();
    if (width < 1 || height < 1 || int64_t(width) * height > 180000000 || width_mm <= 0 || height_mm <= 0) {
        throw std::runtime_error("Invalid surface dimensions");
    }
    const double px = width_mm / width, py = height_mm / height;
    auto params = numbers<313>(request.at("params"));
    auto surface = numbers<20>(request.at("surface"));

    BitmapPixels source(env, source_bitmap);
    BitmapPixels output(env, out_bitmap);
    if (source.info().width < 1 || source.info().height < 1) throw std::runtime_error("Empty source bitmap");
    if (output.info().width != uint32_t(width) || output.info().height != uint32_t(height)) {
        throw std::runtime_error("Output bitmap does not match the requested surface");
    }
    // Both ALPHA_OPAQUE (0) and ALPHA_PREMUL (1) are already valid premultiplied
    // RGBA8 for export_pixel; only explicit ALPHA_UNPREMUL (2) needs conversion.
    const uint32_t alpha_flags = source.info().flags & ANDROID_BITMAP_FLAGS_ALPHA_MASK;
    const bool need_premul = alpha_flags == ANDROID_BITMAP_FLAGS_ALPHA_UNPREMUL;
    const uint32_t full_width = source.info().width, full_height = source.info().height;
    surface[14] = float(full_width);
    surface[15] = float(full_height);

    uint32_t proxy_w = 0, proxy_h = 0;
    const bool has_external_proxy = !proxy_rgba.empty() && proxy_width > 0 && proxy_height > 0;
    if (has_external_proxy) {
        if (size_t(proxy_width) * proxy_height * 4u != proxy_rgba.size()) {
            throw std::runtime_error("Scatter proxy buffer does not match its dimensions");
        }
        proxy_w = uint32_t(proxy_width);
        proxy_h = uint32_t(proxy_height);
    } else {
        proxyDimensions(full_width, full_height, 512u, proxy_w, proxy_h);
    }
    if (proxy_w > 512u || proxy_h > 512u) throw std::runtime_error("Scatter proxy exceeds 512 pixels");
    params[3] = float(proxy_w);
    params[4] = float(proxy_h);

    // One buffer: the proxy, then the full source, as surface_android.comp reads
    // them. Writing both sections in place avoids duplicating the full-res frame.
    const size_t proxy_pixels = size_t(proxy_w) * proxy_h;
    const size_t full_pixels = size_t(full_width) * full_height;
    std::vector<uint32_t> photo(proxy_pixels + full_pixels);
    readRows(source, photo.data() + proxy_pixels, need_premul);
    if (has_external_proxy) {
        std::memcpy(photo.data(), proxy_rgba.data(), proxy_rgba.size());
    } else {
        buildProxyInto(photo.data() + proxy_pixels, full_width, full_height, photo.data(), proxy_w, proxy_h);
    }

    const auto groups = edge_groups(request);
    Group date;
    date.factory = false;
    date.blur_mm = kDateCoreMM;
    date.tail_mm = kDateTailMM;
    date.tail_w = kDateTailW;
    for (const auto& mark : request.at("date").items()) date.ops.push_back(mark_op(mark));

    const auto m = numbers<6, double>(request.at("matrix"));
    const spk::edge_raster::Affine transform{m[0] / px, m[1] / py, m[2] / px, m[3] / py, m[4] / px, m[5] / py};
    const double blur = std::max(request.at("blurMM").as_double(0.022), date.ops.empty() ? 0.0 : kDateTailMM);
    const int pad = std::min(height, int(std::ceil(3.0 * blur / px)) + 3);

    constexpr int tile_pixels = 512 * 1024;
    const int tile_rows = std::max(1, std::min(height, tile_pixels / width));
    const size_t tile_capacity = size_t(width) * tile_rows;

    std::string backend = "spektralab-cpu";
    std::string fallback_reason;
    Gpu* gpu = impl_->gpu.get();
    const uint64_t photo_bytes = uint64_t(photo.size()) * sizeof(uint32_t);
    const uint64_t mask_bytes = uint64_t(tile_capacity) * sizeof(std::array<float, 4>);
    const uint64_t output_bytes = uint64_t(tile_capacity) * sizeof(uint32_t);
    if (force_cpu) {
        fallback_reason = "forced";
    } else if (!gpu) {
        fallback_reason = impl_->vulkan_error.empty() ? "no Vulkan device" : impl_->vulkan_error;
    } else if (impl_->storage_range != 0 &&
               (photo_bytes > impl_->storage_range || mask_bytes > impl_->storage_range ||
                output_bytes > impl_->storage_range)) {
        fallback_reason = "frame exceeds the device storage-buffer range";
    } else {
        backend = "spektralab-vulkan";
    }

    // Hoist frame-invariant GPU buffers outside the tile loop so multi-tile exports
    // upload params/surface/photo once rather than once per tile.
    BufferRef param_buffer;
    BufferRef surface_buffer;
    BufferRef photo_buffer;
    BufferRef output_buffer;
    if (backend == "spektralab-vulkan") {
        std::string upload_error;
        param_buffer = gpu->upload(params.data(), sizeof params, upload_error);
        if (param_buffer) surface_buffer = gpu->upload(surface.data(), sizeof surface, upload_error);
        if (surface_buffer) photo_buffer = gpu->upload(photo.data(), size_t(photo_bytes), upload_error);
        if (photo_buffer) output_buffer = gpu->alloc(size_t(output_bytes), upload_error);
        if (!param_buffer || !surface_buffer || !photo_buffer || !output_buffer) {
            fallback_reason = upload_error.empty() ? "Vulkan buffer allocation failed" : upload_error;
            backend = "spektralab-cpu";
            param_buffer.reset();
            surface_buffer.reset();
            photo_buffer.reset();
            output_buffer.reset();
        }
    }

    std::vector<uint32_t> tile_output(tile_capacity);
    std::vector<std::array<float, 4>> mask;
    uint8_t* out_base = static_cast<uint8_t*>(output.pixels());
    const unsigned threads = defaultThreadCount();

    for (int y = 0; y < height; y += tile_rows) {
        const int rows = std::min(height - y, tile_rows);
        const int top = std::max(0, y - pad), bottom = std::min(height, y + rows + pad);
        const size_t count = size_t(width) * rows;
        auto tile_transform = transform;
        tile_transform.f -= top;
        const OverscanLayout layout{tile_transform, px, width, bottom - top};
        mask.assign(count, std::array<float, 4>{0.0f, 0.0f, 0.0f, 0.0f});
        for (const auto& group : groups) add_coverage(layout, group, y - top, rows, mask);
        add_coverage(layout, date, y - top, rows, mask);

        bool rendered = false;
        if (backend == "spektralab-vulkan") {
            std::string error;
            try {
                auto mask_buffer = gpu->upload(mask.data(), count * sizeof(mask[0]), error);
                const uint32_t tile[] = {uint32_t(y * width), uint32_t(count)};
                if (!mask_buffer) throw std::runtime_error(error);
                if (!gpu->dispatch("fe_surface",
                                   {Arg::buf(param_buffer), Arg::buf(surface_buffer), Arg::buf(mask_buffer),
                                    Arg::buf(photo_buffer), Arg::inline_bytes(tile, 2), Arg::buf(output_buffer)},
                                   count, error) ||
                    !gpu->read(output_buffer.get(), 0, tile_output.data(), count * sizeof(uint32_t), error)) {
                    throw std::runtime_error(error);
                }
                rendered = true;
            } catch (const std::exception& failure) {
                // One failed tile falls back rather than failing the render.
                fallback_reason = failure.what();
                backend = "spektralab-cpu";
                param_buffer.reset();
                surface_buffer.reset();
                photo_buffer.reset();
                output_buffer.reset();
            }
        }
        if (!rendered) {
            CpuSurfaceInputs inputs;
            inputs.params = params.data();
            inputs.surface = surface.data();
            inputs.mask = mask.data()->data();
            inputs.photo = photo.data();
            inputs.canvas_width = uint32_t(width);
            inputs.canvas_height = uint32_t(height);
            inputs.tile_start = uint32_t(y * width);
            inputs.tile_count = uint32_t(count);
            renderTile(inputs, tile_output.data(), threads);
        }
        for (int row = 0; row < rows; ++row) {
            std::memcpy(out_base + size_t(y + row) * output.info().stride,
                        tile_output.data() + size_t(row) * width, size_t(width) * sizeof(uint32_t));
        }
    }

    Json reply = Json::object();
    reply.set("backend", Json(backend));
    reply.set("gpu", Json(impl_->gpu_name));
    reply.set("seconds", Json(std::chrono::duration<double>(std::chrono::steady_clock::now() - started).count()));
    reply.set("fallbackReason", Json(fallback_reason));
    return reply.dump();
}

}  // namespace filmedge
