# Film Edge 开发指南

[返回 README](../README.md)

## 从源码启动

在仓库根目录使用 Node.js 22.12 或更新版本，从锁文件安装依赖并运行共享测试。

```sh
npm ci --include=optional
npm test
npm start
```

## macOS

在 Apple 芯片 Mac 上构建。需要 Xcode Command Line Tools 和带 `pip` 的 Python 3。打包时会自动编译并嵌入 Metal / CoreText 模块。

```sh
node scripts/install-dmg-tools.cjs
npm run build:mac -- --release
npm run build:dmg
node scripts/verify-installation.cjs arm64 --release
```

发布镜像位于 `dist/Film-Edge-0.4.1-macOS-arm64.dmg`。`--release` 生成可独立安装的应用。安装自检会挂载 DMG，验证 Finder 布局和签名，并将应用复制到源码目录外的临时目录实际运行。自检使用独立的用户目录，检查 Metal 及 JPEG、PNG、LZW TIFF 导出。

使用 `npm run build:mac` 可构建绑定外置工作区的自用版，读取该工作区原有的设置和配方。使用 `npm run build:native` 可为开发版单独生成原生模块，再用 `node scripts/test-native.cjs` 验证图像导出。早期版本的窗口操作和外置盘验证详见 [macOS 0.3.1 验证记录](VALIDATION.md)。

### macOS 实测

0.4.1 在 **macOS 27.2.1（26B131）Apple M1（arm64）** 上通过 47 项共享单元测试与 10 项原生 Metal 图像测试。`Film-Edge-0.4.1-macOS-arm64.dmg` 通过 `hdiutil verify` 和 `node scripts/verify-installation.cjs arm64 --release` 自检（验证 Finder 布局、ad-hoc 签名、复制到源码目录外独立目录运行、加载 `@img/sharp-darwin-arm64` 0.35.5 / libvips 8.18.7，以及 `spektralab-metal` 渲染 JPEG、PNG 和 LZW TIFF 导出）。

## Windows

在 Windows x64 上构建。将 x64 版 Node.js 22.12 或更新版本及 Python 3 加入 PATH。原生模块使用 LLVM-MinGW、glslang 和 Vulkan-Headers。以下示例使用实测版本 LLVM-MinGW 20261117（UCRT x86_64）、glslang 16.6.0 和 Vulkan-Headers v1.4.330。也可使用已安装的 Vulkan SDK 提供头文件和 glslang。安装 SDK 时可使用其 `VULKAN_SDK` 环境变量代替下方对应的两项路径。 [LLVM-MinGW 20261117](https://github.com/mstorsjo/llvm-mingw/releases/tag/20261117) · [glslang 16.6.0](https://github.com/KhronosGroup/glslang/releases/tag/16.6.0) · [Vulkan-Headers v1.4.330](https://github.com/KhronosGroup/Vulkan-Headers/tree/v1.4.330)

```powershell
$env:FILM_EDGE_CLANG = 'C:\tools\llvm-mingw-20261117-ucrt-x86_64\bin\x86_64-w64-mingw32-clang++.exe'
$env:FILM_EDGE_GLSLANG = 'C:\tools\glslang\bin\glslang.exe'
$env:FILM_EDGE_VULKAN_INCLUDE = 'C:\tools\Vulkan-Headers-1.4.330\include'
npm.cmd ci --include=optional
npm.cmd run build:native
npm.cmd test
npm.cmd start
# 关闭开发版窗口后继续
node scripts/package.cjs win32 x64
node scripts/verify-build.cjs win32 x64
```

构建产物位于 `dist/Film Edge-win32-x64/Film Edge.exe` 和 `dist/Film-Edge-0.4.1-Windows-x64.zip`。便携包自带 Electron、Sharp、原生渲染器和字库。

把完整应用目录移走后，可以把新目录作为 `node scripts/verify-build.cjs win32 x64` 的最后一个参数，再运行一次包内自检。

### Windows 实测

验证环境为 **Windows 11 25H2 x64，内部版本 26200.9974**，配备 NVIDIA GeForce RTX 5070 Ti Laptop GPU。开发工具为 Node.js 22.12.0、npm 10.9.0 和 Python 3.12.10。包内自检要求加载 `@img/sharp-win32-x64`，确认 JPEG、PNG、TIFF 实际使用 Vulkan 合成，并记录便携数据路径。

0.3.4 通过 36 项测试，覆盖导出尺寸、EXIF 方向、透明源图、透明齿孔、并行同名保存和取消。

0.4.1 通过 47 项桌面测试（含列表一键倒序与拖拽调序逻辑），Windows x64 便携包通过 `verify-build.cjs` 自检（加载 `@img/sharp-win32-x64`、JPEG/PNG/LZW TIFF 均经 `spektralab-vulkan` 合成）。

包含快速调参预览的源码构建版通过 42 项测试。Windows 便携构建实测了预览分辨率切换、重启后恢复开关状态，以及 JPEG、PNG 和 LZW TIFF 导出。

0.3.3 通过 32 项共享测试。开发版和解压到源码外的便携版均加载了 Vulkan 与 Sharp 0.35.5（libvips 8.18.7）。包内实测 JPEG、PNG 和 LZW TIFF 都带 sRGB 配置且为 8 bit。PNG/TIFF 的齿孔透明，JPEG 使用暖白。以 6000 × 4000 的合成图导出了 6227 × 5761 的全尺寸 JPEG，另验证了两张照片批量导出、原图哈希与临时图层清理。

0.3.2 的便携版验收覆盖资源管理器拖放、原图切换、裁切取消与应用、单张和批量导出、自选保存位置重启恢复，以及完整应用从 D 盘复制到 C 盘。

### 导出计时

用演示图生成 6000 × 4000 的输入，输出全尺寸 135 片边为 6227 × 5761。两版在同一台机器上预热后使用相同输入、构图和编码设置。单张采用两次中较短的耗时。0.3.4 的批量耗时取两次平均。

| 任务 | 0.3.3 | 0.3.4 |
| --- | ---: | ---: |
| 单张 JPEG 全尺寸 | 8.36 秒 | 1.25 秒 |
| 单张 PNG 全尺寸 | 13.12 秒 | 2.54 秒 |
| 单张 LZW TIFF 全尺寸 | 12.71 秒 | 2.19 秒 |
| 单张 JPEG 最长边 2048 | 1.41 秒 | 0.27 秒 |
| 四张 JPEG 全尺寸 | 35.94 秒 | 3.96 秒 |
| 四张 PNG 全尺寸 | 53.07 秒 | 6.26 秒 |

在 0.3.4 上，四张 JPEG 从逐张处理的 5.63 秒缩短到并行时的 3.96 秒，PNG 从 9.93 秒缩短到 6.26 秒。单张全尺寸 PNG 和 TIFF 与原版对比时，透明通道逐像素一致，完全不透明区域的颜色通道平均相差约 0.20 / 255。

### 片边印字与散射

CineStill 120 采用原版 Film Edge 页面的加宽厂名、独立 `800T`、帧号和对侧三角。按 Vision 2383 样图校准了浅粉白印字和近黑片基。Portra 的 SVG 字形坐标避免了早期版会破坏 `0` 内孔的数值格式错误。

实测了 CineStill 120 的横幅与竖幅、Portra 400 的 120 印字和 135 齿孔、Velvia 100 的 `RVP100` 点阵及 Ilford HP5 Plus 400 的银灰方点字和 DX 条码。以同构图的亮色与黑色输入检查片门散射，亮色在片门外产生对应色相，画面中心保留原色。

macOS 原生路径通过 CoreText 使用 Helvetica Neue、Menlo 和 Arial Narrow。Windows 使用原版非 Apple 路径的自由字体映射，Helvetica Neue Medium 由 Nimbus Sans Bold 绘出。两个平台的字形与抗锯齿细节会有差异。本次视觉检查使用 Windows 成品及 SpektraLab 的样图。macOS 实机结果见 [既有 macOS 验收记录](VALIDATION.md)。

## Android

Android 原生客户端位于 `android/`，基于 Kotlin + Jetpack Compose + NDK C++20（`minSdk = 29`，`targetSdk = 35`，支持 `arm64-v8a` 与 `x86_64`）。构建时自动从 `third_party/SpektraLab-Windows/engine` 只读抽取片边着色器、字形光栅化代码与精简后的 Vulkan 后端，并用 NDK 自带 `glslc` 编译为 `fe_surface.spv`，不修改任何桌面或上游文件。

需要 JDK 17、Android SDK `platforms;android-35`、`build-tools;35.0.0`、NDK `27.2.12479018` 和 CMake `3.31.1`。Windows 上请将 Android SDK / NDK 安装在纯 ASCII 路径下（本机便携环境见 `scripts/android-env.ps1`）。

```sh
cd android
./gradlew testDebugUnitTest assembleRelease
# 若已连接 Android 10+ 真机或模拟器，可运行 Vulkan vs CPU 一致性测试：
./gradlew connectedDebugAndroidTest
```

Release 构建默认开启 R8 代码与资源瘦身（产物 `android/app/build/outputs/apk/release/app-release.apk`，约 5.7 MB）。如需使用正式签名证书，可设置环境变量 `FILMEDGE_KEYSTORE_PATH`、`FILMEDGE_KEYSTORE_PASSWORD`、`FILMEDGE_KEY_ALIAS`、`FILMEDGE_KEY_PASSWORD`；未设置时自动使用本地调试证书签名以保持预览包可直接安装。

### Android 实测

- **JVM 单元测试**：0.4.1 通过 133 项测试（覆盖 108 组 313 参数与 25,643 个印字对象的桌面 `<= 1e-9` 一致性测试、12 组裁切数学、OTF GPOS 字距解析、偏好存储、预览防抖、队列倒序与拖拽交换计算等状态逻辑）。
- **真机实测**：在 Redmi K20 Pro（Android 11 / Snapdragon 855 Plus / Adreno 640）上实测导入、裁切与导出；将手机导出的 `Kodak Gold 200 · 135 XPan`（`969 × 1844`）与 Windows 桌面 Vulkan 同参数导出做逐像素比对，平均绝对色差仅 `0.303 / 255`（0.00% 像素差值超过 20）。

## 渲染路径

Windows 原生渲染使用 SpektraLab 的 Vulkan 后端、片门与齿孔着色器、字形覆盖率栅格和印字扩散代码。片门的散射光会采样当前构图的照片边缘。Windows 使用上游支持的 Nimbus 字体及原项目的 Fuji、Ilford 点阵字模。macOS 使用原版 `overscan.metal` 和系统 CoreText 字体。两个平台共享片边布局、色相校准和导出的图层合成。

Film Edge 给已调好色的照片加框。Windows 默认由 Vulkan 合成照片和片边，再由 Sharp 编码。带漏光或相邻电影帧的构图、超出 GPU 合成预算的图片，以及原生渲染不可用的情况，会使用写入独立图层文件的 SVG 合成路径。两种路径完成后均清理临时文件。片边显影采用校准过的色彩响应。参见 [来源与修改说明](../NOTICE.md)。

固定画幅的取景器会显示画面保留比例。拖动和缩放按本地动画帧更新，复用已解码的照片和边框图层。

## 文件与磁盘

应用本体、源码、开发依赖、构建临时文件及应用管理的数据可随工作区放在外置盘。照片导出默认在工作区，可通过界面另选目录。系统管理的图形缓存、宿主临时文件及诊断日志可能位于系统盘。

| 目录 | 内容 |
| --- | --- |
| `app/`、`src/` | 桌面界面、系统接口、共享边框核心 |
| `android/` | Android 原生客户端源码（Kotlin + Jetpack Compose + NDK Vulkan/CPU 渲染器） |
| `native/` | Windows Vulkan 和 macOS Metal / CoreText 原生渲染模块源码 |
| `third_party/` | 来自 SpektraLab 的固定版本源码 |
| `assets/` | 演示图、应用图标、字模和轻量颗粒 |
| `node_modules/` | 开发依赖 |
| `.cache/` | npm 和 Electron 下载缓存 |
| `.tmp/` | 构建暂存、工具临时文件 |
| `.film-edge-data/` | 偏好、配方与应用缓存 |
| `dist/` | Windows 便携目录和 ZIP，以及 macOS 应用、ZIP、DMG 与体积测量报告 |
| `exports/` | 默认导出目录（可更改） |
| `test-output/` | 自检图片、界面截图和报告 |

| 版本 | 工作区 |
| --- | --- |
| macOS 下载版 | `~/Library/Application Support/Film Edge/` |
| Windows 便携版 | `Film Edge.exe` 所在的文件夹 |
| 开发版和自建的 macOS 外置盘版 | 源码所在的工作区，由 `film-edge.workspace.json` 标识。自建的外置盘版复制到「应用程序」后通过安装记录读取原工作区。 |

设置、配方和应用缓存位于工作区的 `.film-edge-data/`，运行临时文件位于 `.tmp/runtime/`，默认导出到 `exports/`。自选保存位置按绝对路径记忆。使用外置磁盘保存照片时，请在导出前连接所选磁盘。
