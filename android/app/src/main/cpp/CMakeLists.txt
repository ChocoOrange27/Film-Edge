# Film Edge Android native core. The engine sources are read in place from
# third_party/ and the generated directory; neither is written by this build.
cmake_minimum_required(VERSION 3.31.1)

project(filmedge_native LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

if(NOT DEFINED FILMEDGE_GENERATED_NATIVE_DIR)
    message(FATAL_ERROR "FILMEDGE_GENERATED_NATIVE_DIR is not set; build through the Gradle project.")
endif()
if(NOT DEFINED SPEKTRA_ENGINE_DIR)
    message(FATAL_ERROR "SPEKTRA_ENGINE_DIR is not set; build through the Gradle project.")
endif()
if(NOT EXISTS "${FILMEDGE_GENERATED_NATIVE_DIR}/vulkan_gpu_android.cpp")
    message(FATAL_ERROR "Run the prepareSpektraNative Gradle task before configuring CMake.")
endif()

add_library(filmedge_native SHARED
    FilmEdgeJni.cpp
    "${FILMEDGE_GENERATED_NATIVE_DIR}/vulkan_gpu_android.cpp"
    "${SPEKTRA_ENGINE_DIR}/src/core/json.cpp"
    "${SPEKTRA_ENGINE_DIR}/src/pipeline/edge_raster.cpp"
    "${SPEKTRA_ENGINE_DIR}/third_party/volk/volk.c"
)

target_include_directories(filmedge_native PRIVATE
    "${FILMEDGE_GENERATED_NATIVE_DIR}"
    "${SPEKTRA_ENGINE_DIR}/src/core"
    "${SPEKTRA_ENGINE_DIR}/src/gpu"
    "${SPEKTRA_ENGINE_DIR}/src/pipeline"
    "${SPEKTRA_ENGINE_DIR}/third_party/stb"
    "${SPEKTRA_ENGINE_DIR}/third_party/volk"
)

target_compile_definitions(filmedge_native PRIVATE _USE_MATH_DEFINES)
target_link_libraries(filmedge_native PRIVATE android jnigraphics log dl)
