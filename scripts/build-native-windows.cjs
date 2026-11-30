const fs = require('node:fs');
const path = require('node:path');
const { spawnSync } = require('node:child_process');
const { root, workspaceEnv } = require('./workspace-env.cjs');

function buildWindows(arch) {
  if (process.platform !== 'win32' || arch !== 'x64') throw new Error('The Vulkan worker is built on Windows for x64.');

  const env = workspaceEnv();
  const engine = path.join(root, 'third_party/SpektraLab-Windows/engine');
  const work = path.join(root, '.tmp/build-native-win32-x64');
  const source = path.join(root, 'native/windows');
  const bin = path.join(root, 'assets/bin/win32-x64');
  const shaders = path.join(root, 'assets/shaders/win32-x64');
  const vulkanShaders = path.join(engine, 'src/shaders/vulkan');
  const vulkan = env.FILM_EDGE_VULKAN_INCLUDE || (env.VULKAN_SDK && path.join(env.VULKAN_SDK, 'Include'));
  if (!vulkan || !fs.existsSync(path.join(vulkan, 'vulkan/vulkan.h'))) {
    throw new Error('Set VULKAN_SDK or FILM_EDGE_VULKAN_INCLUDE to locate the Vulkan headers.');
  }
  const clang = env.FILM_EDGE_CLANG || 'x86_64-w64-mingw32-clang++.exe';
  const glslang = env.FILM_EDGE_GLSLANG || (env.VULKAN_SDK && path.join(env.VULKAN_SDK, 'Bin/glslangValidator.exe')) || 'glslang.exe';
  for (const dir of [work, bin, shaders]) fs.mkdirSync(dir, { recursive: true });

  const read = file => fs.readFileSync(file, 'utf8').replace(/\r\n/g, '\n');
  function extract(text, opening, closing) {
    const start = text.indexOf(opening);
    const end = text.indexOf(closing, start + opening.length);
    if (start < 0 || end < 0) throw new Error(`The pinned SpektraLab source no longer contains "${opening.trim()}".`);
    return text.slice(start, end) + '\n';
  }
  const overscan = read(path.join(engine, 'src/pipeline/overscan.cpp'));
  fs.writeFileSync(path.join(work, 'imprint_types.inc'), extract(overscan, 'struct Op {', '\n// Seven segments,'));
  fs.writeFileSync(path.join(work, 'rasterise.inc'), extract(
    overscan, '// Off Apple: the same group drawn through edge_raster', '\n#endif  // __APPLE__',
  ));
  fs.writeFileSync(path.join(work, 'date_blur.inc'), extract(overscan, 'constexpr double kDateCoreMM', ';') + ';\n');
  const canvas = read(path.join(vulkanShaders, 'spk_overscan_canvas.comp'));
  fs.writeFileSync(path.join(work, 'gate_flare_and_fog.glsl'), extract(
    canvas, '        const float d_gate = gate_sdf(sg);', '\n    }\n    dst[3u * i] = e.x;',
  ));
  const light = read(path.join(vulkanShaders, 'spk_overscan_light.comp'));
  fs.writeFileSync(path.join(work, 'hole_light.glsl'), extract(
    light, '    if (P[P_PERFORATED] > 0.5) {', '\n    const float W = P[P_FILM_W]',
  ));

  const gpu = read(path.join(engine, 'src/gpu/vulkan_gpu.cpp'));
  const kernelTable = 'constexpr KernelSpec kKernels[] = {';
  if (!gpu.includes(kernelTable)) throw new Error('The pinned SpektraLab Vulkan kernel table could not be located.');
  fs.writeFileSync(path.join(work, 'vulkan_gpu.cpp'), gpu.replace(kernelTable, `${kernelTable}\n    {"fe_surface", 6, kWorkgroup},`));

  function run(command, args) {
    const result = spawnSync(command, args, { cwd: root, env, stdio: 'inherit', windowsHide: true });
    if (result.error) throw result.error;
    if (result.status !== 0) throw new Error(`${path.basename(command)} failed (${result.signal ?? result.status}).`);
  }
  const spirv = path.join(work, 'fe_surface.spv'), volk = path.join(work, 'volk.o');
  const renderer = path.join(work, 'FilmEdgeRenderer.exe');
  run(glslang, ['-V', '--target-env', 'vulkan1.0', `-I${work}`, `-I${vulkanShaders}`, '-o', spirv, path.join(source, 'surface.comp')]);
  run(clang, ['-x', 'c', '-std=c11', '-O2', '-I', vulkan, '-c', path.join(engine, 'third_party/volk/volk.c'), '-o', volk]);
  const includes = [work, vulkan, ...['src/core', 'src/gpu', 'src/pipeline', 'third_party/stb', 'third_party/volk']
    .map(dir => path.join(engine, dir))];
  run(clang, ['-std=c++20', '-O2', '-static', '-D_USE_MATH_DEFINES', ...includes.flatMap(dir => ['-I', dir]),
    path.join(source, 'FilmEdgeRenderer.cpp'), path.join(work, 'vulkan_gpu.cpp'),
    path.join(engine, 'src/core/json.cpp'), path.join(engine, 'src/pipeline/edge_raster.cpp'), volk,
    '-lole32', '-lwindowscodecs', '-o', renderer]);
  fs.copyFileSync(spirv, path.join(shaders, 'fe_surface.spv'));
  fs.copyFileSync(renderer, path.join(bin, 'FilmEdgeRenderer.exe'));
  console.log('Built the Windows x64 SpektraLab Vulkan material worker.');
}

module.exports = { buildWindows };
