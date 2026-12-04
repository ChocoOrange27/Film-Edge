// Film Edge's Android renderer: Vulkan compute when the device offers it, a
// threaded CPU mirror of the same shader otherwise. GPL-3.0-or-later.
#pragma once

#include <jni.h>
#include <android/bitmap.h>

#include <memory>
#include <mutex>
#include <string>
#include <vector>

namespace filmedge {

class AndroidRenderer {
public:
    AndroidRenderer();
    ~AndroidRenderer();
    AndroidRenderer(const AndroidRenderer&) = delete;
    AndroidRenderer& operator=(const AndroidRenderer&) = delete;

    /// Prepares the engine. Never throws: a device without a usable Vulkan
    /// compute queue reports `spektralab-cpu` and still renders.
    std::string init(const std::string& shader_dir, const std::string& font_dir);

    /// Renders one frame into `out_bitmap`. `proxy_rgba` may be empty, in which
    /// case the proxy is box-downsampled from the source bitmap here.
    std::string renderBitmap(JNIEnv* env, const std::string& payload_json,
                             const std::vector<uint8_t>& proxy_rgba, int proxy_width, int proxy_height,
                             jobject source_bitmap, jobject out_bitmap, bool force_cpu);

    void dispose();

private:
    std::mutex mutex_;
    struct Impl;
    std::unique_ptr<Impl> impl_;
};

}  // namespace filmedge
