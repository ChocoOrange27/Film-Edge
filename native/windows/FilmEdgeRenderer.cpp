// Film Edge's Windows material worker, GPL-3.0-or-later.
#define WIN32_LEAN_AND_MEAN
#define NOMINMAX
#include <windows.h>
#include <wincodec.h>
#include <wrl/client.h>

#include "edge_raster.hpp"
#include "file_path.hpp"
#include "gpu.hpp"
#include "json.hpp"

#include <algorithm>
#include <array>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <fstream>
#include <iostream>
#include <memory>
#include <stdexcept>

namespace {

using Microsoft::WRL::ComPtr;
using spk::Json;
using spk::file_path;
using spk::gpu::Arg;
using spk::gpu::Gpu;
using spk::gpu::BufferRef;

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

void check(HRESULT result, const char* action) {
    if (FAILED(result)) throw std::runtime_error(std::string(action) + " (HRESULT " + std::to_string(uint32_t(result)) + ")");
}

class ComApartment {
public:
    ComApartment() { check(CoInitializeEx(nullptr, COINIT_MULTITHREADED), "COM initialisation failed"); }
    ~ComApartment() { CoUninitialize(); }
};

class PngLayer {
public:
    PngLayer(IWICImagingFactory& wic, const std::filesystem::path& path, int width, int height, bool gray)
        : stride_(width * (gray ? 1 : 4)) {
        check(wic.CreateStream(stream_.GetAddressOf()), "Create PNG stream");
        check(stream_->InitializeFromFilename(path.c_str(), GENERIC_WRITE), "Open PNG file");
        check(wic.CreateEncoder(GUID_ContainerFormatPng, nullptr, encoder_.GetAddressOf()), "Create PNG encoder");
        check(encoder_->Initialize(stream_.Get(), WICBitmapEncoderNoCache), "Initialise PNG encoder");
        check(encoder_->CreateNewFrame(frame_.GetAddressOf(), nullptr), "Create PNG frame");
        check(frame_->Initialize(nullptr), "Initialise PNG frame");
        check(frame_->SetSize(width, height), "Set PNG size");
        const auto expected = gray ? GUID_WICPixelFormat8bppGray : GUID_WICPixelFormat32bppBGRA;
        auto chosen = expected;
        check(frame_->SetPixelFormat(&chosen), "Set PNG pixel format");
        if (!IsEqualGUID(chosen, expected)) throw std::runtime_error("PNG codec changed the layer pixel format");
    }

    void write(int rows, void* pixels) {
        check(frame_->WritePixels(rows, stride_, rows * stride_, static_cast<BYTE*>(pixels)), "Write PNG rows");
    }

    void finish() {
        check(frame_->Commit(), "Commit PNG frame");
        check(encoder_->Commit(), "Commit PNG file");
    }

private:
    UINT stride_;
    ComPtr<IWICStream> stream_;
    ComPtr<IWICBitmapEncoder> encoder_;
    ComPtr<IWICBitmapFrameEncode> frame_;
};

template<size_t N, typename Number = float>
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

std::vector<uint32_t> source_proxy(const Json& photo, std::array<float, 313>& params) {
    if (photo.is_null()) return {0};
    const int width = photo.at("width").as_int(), height = photo.at("height").as_int();
    if (width < 1 || height < 1 || width > 512 || height > 512) throw std::runtime_error("Invalid source proxy size");
    std::vector<uint32_t> rgba(size_t(width) * height);
    std::ifstream src(file_path(photo.at("file").as_string()), std::ios::binary);
    if (!src.read(reinterpret_cast<char*>(rgba.data()), rgba.size() * sizeof(uint32_t))) {
        throw std::runtime_error("Could not read source proxy");
    }
    params[3] = float(width);
    params[4] = float(height);
    return rgba;
}

void append_full_photo(const Json& photo, std::array<float, 16>& settings, std::vector<uint32_t>& pixels) {
    // Vulkan guarantees a storage-buffer range of at least 128 MiB.
    constexpr size_t max_pixels = 128 * 1024 * 1024 / sizeof(uint32_t);
    const int width = photo.at("width").as_int(), height = photo.at("height").as_int();
    if (width < 1 || height < 1 || size_t(width) * height > max_pixels - pixels.size()) {
        throw std::runtime_error("Full photo exceeds the Vulkan source buffer");
    }
    const size_t offset = pixels.size(), count = size_t(width) * height;
    pixels.resize(offset + count);
    std::ifstream input(file_path(photo.at("file").as_string()), std::ios::binary);
    if (!input.read(reinterpret_cast<char*>(pixels.data() + offset), count * sizeof(uint32_t))) {
        throw std::runtime_error("Could not read the full export photo");
    }
    settings[14] = float(width);
    settings[15] = float(height);
}

class Renderer {
public:
    explicit Renderer(const std::string& shader_dir) {
        std::string error;
        gpu_.reset(Gpu::create_vulkan(shader_dir, error));
        if (!gpu_) throw std::runtime_error(error);
        check(CoCreateInstance(CLSID_WICImagingFactory, nullptr, CLSCTX_INPROC_SERVER,
                               IID_PPV_ARGS(wic_.GetAddressOf())), "Create Windows Imaging Component factory");
    }

    std::string device() const { return gpu_->device_name(); }

    Json render(const Json& request) {
        const auto started = std::chrono::steady_clock::now();
        const int width = request.at("width").as_int(), height = request.at("height").as_int();
        const double width_mm = request.at("widthMM").as_double(), height_mm = request.at("heightMM").as_double();
        if (width < 1 || height < 1 || int64_t(width) * height > 180000000 || width_mm <= 0 || height_mm <= 0) {
            throw std::runtime_error("Invalid surface dimensions");
        }
        const double px = width_mm / width, py = height_mm / height;
        auto params = numbers<313>(request.at("params"));
        auto surface = numbers<8>(request.at("surface"));
        std::array<float, 16> settings{};
        std::copy(surface.begin(), surface.end(), settings.begin());
        const auto& photo = request.at("photo");
        auto source = source_proxy(photo, params);
        if (!photo.is_null()) {
            const auto transform = numbers<6>(photo.at("transform"));
            std::copy(transform.begin(), transform.end(), settings.begin() + 8);
        }
        const auto& full_photo = request.at("fullPhoto");
        const bool composite = !full_photo.is_null();
        if (composite) {
            if (photo.is_null()) throw std::runtime_error("Full export requires a source proxy");
            append_full_photo(full_photo, settings, source);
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
        const auto dir = file_path(request.at("directory").as_string());
        std::filesystem::create_directories(dir);
        Json reply = Json::object();
        reply.set("gpu", Json(device()));
        const auto output_path = [&](const char* name, const char* extension) {
            const auto output = dir / (std::string(name) + extension);
            const auto utf8 = output.u8string();
            const std::string file(utf8.begin(), utf8.end());
            reply.set(name, Json(file));
            return output;
        };
        const auto make_layer = [&](const char* name, bool gray) {
            return std::make_unique<PngLayer>(*wic_.Get(), output_path(name, ".png"), width, height, gray);
        };
        const bool holed = params[83] > 0.5f, transparent = surface[0] > 0.5f;
        std::ofstream rgba;
        if (composite) {
            rgba.open(output_path("composite", ".rgba"), std::ios::binary);
            if (!rgba) throw std::runtime_error("Could not create the composed frame");
        }
        auto background = composite ? nullptr : make_layer("background", false);
        auto picture = composite ? nullptr : make_layer("picture", true);
        auto foreground = !composite && ((holed && !transparent) || !date.ops.empty()) ? make_layer("foreground", false) : nullptr;
        auto film = !composite && holed && transparent ? make_layer("film", true) : nullptr;

        constexpr int tile_pixels = 1024 * 1024;
        const int tile_rows = std::max(1, std::min(height, tile_pixels / width));
        const size_t tile_capacity = size_t(width) * tile_rows;
        const size_t words_per_pixel = composite ? 1 : 3;
        std::string error;
        auto param_buffer = gpu_->upload(params.data(), sizeof params, error);
        auto settings_buffer = gpu_->upload(settings.data(), sizeof settings, error);
        auto source_buffer = gpu_->upload(source.data(), source.size() * sizeof(uint32_t), error);
        auto output_buffer = gpu_->alloc(tile_capacity * words_per_pixel * sizeof(uint32_t), error);
        if (!param_buffer || !settings_buffer || !source_buffer || !output_buffer) throw std::runtime_error(error);

        std::vector<uint32_t> output(tile_capacity * words_per_pixel), rgb(background ? tile_capacity : 0);
        std::vector<uint32_t> overlay(foreground ? tile_capacity : 0);
        std::vector<uint8_t> gate(picture ? tile_capacity : 0), alpha(film ? tile_capacity : 0);
        for (int y = 0; y < height; y += tile_rows) {
            const int rows = std::min(height - y, tile_rows), top = std::max(0, y - pad), bottom = std::min(height, y + rows + pad);
            const size_t count = size_t(width) * rows;
            const size_t bytes = count * words_per_pixel * sizeof(uint32_t);
            auto tile_transform = transform;
            tile_transform.f -= top;
            const OverscanLayout layout{tile_transform, px, width, bottom - top};
            std::vector<std::array<float, 4>> mask(count);
            for (const auto& group : groups) add_coverage(layout, group, y - top, rows, mask);
            add_coverage(layout, date, y - top, rows, mask);
            auto mask_buffer = gpu_->upload(mask.data(), count * sizeof(mask[0]), error);
            const uint32_t tile[] = {uint32_t(y * width), uint32_t(count)};
            if (!mask_buffer ||
                !gpu_->dispatch("fe_surface", {Arg::buf(param_buffer), Arg::buf(settings_buffer), Arg::buf(mask_buffer),
                    Arg::buf(source_buffer), Arg::inline_bytes(tile, 2), Arg::buf(output_buffer)}, count, error) ||
                !gpu_->read(output_buffer.get(), 0, output.data(), bytes, error)) {
                throw std::runtime_error(error);
            }
            if (composite) {
                if (!rgba.write(reinterpret_cast<const char*>(output.data()), bytes)) {
                    throw std::runtime_error("Could not write the composed frame");
                }
                continue;
            }
            for (size_t i = 0; i < count; ++i) {
                rgb[i] = output[i * 3];
                gate[i] = uint8_t(output[i * 3 + 2]);
                if (foreground) overlay[i] = output[i * 3 + 1];
                if (film) alpha[i] = uint8_t(output[i * 3 + 2] >> 8);
            }
            background->write(rows, rgb.data());
            picture->write(rows, gate.data());
            if (foreground) foreground->write(rows, overlay.data());
            if (film) film->write(rows, alpha.data());
        }
        if (composite) {
            rgba.close();
            if (!rgba) throw std::runtime_error("Could not finish the composed frame");
        }
        if (background) background->finish();
        if (picture) picture->finish();
        if (foreground) foreground->finish();
        if (film) film->finish();
        reply.set("seconds", Json(std::chrono::duration<double>(std::chrono::steady_clock::now() - started).count()));
        return reply;
    }

private:
    ComApartment com_;
    ComPtr<IWICImagingFactory> wic_;
    std::unique_ptr<Gpu> gpu_;
};

void send(const Json& message) { std::cout << message.dump() << std::endl; }

} // namespace

int main(int argc, char** argv) {
    try {
        if (argc != 2) throw std::runtime_error("Expected the shader directory");
        Renderer renderer(argv[1]);
        Json ready = Json::object();
        ready.set("event", Json(std::string("ready")));
        ready.set("backend", Json(std::string("spektralab-vulkan")));
        ready.set("composite", Json(true));
        ready.set("gpu", Json(renderer.device()));
        send(ready);
        std::string line;
        while (std::getline(std::cin, line)) {
            Json request, reply = Json::object();
            std::string error;
            try {
                if (!Json::parse(line, request, error)) throw std::runtime_error(error);
                reply = renderer.render(request);
            } catch (const std::exception& failure) {
                reply.set("error", Json(std::string(failure.what())));
            }
            reply.set("id", request.at("id"));
            send(reply);
        }
    } catch (const std::exception& failure) {
        Json error = Json::object();
        error.set("event", Json(std::string("error")));
        error.set("error", Json(std::string(failure.what())));
        send(error);
        return 1;
    }
}
