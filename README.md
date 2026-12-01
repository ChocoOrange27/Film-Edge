# Film Edge

Film Edge 是一款离线胶片边框工具，使用 SpektraLab 的片边布局、字模和渲染代码。导入已调色的照片，即可添加胶卷印字、齿孔和帧号，调整每张照片的构图，再单张或批量导出。照片在本机处理，原文件只读。

## 下载与安装

| 平台 | 安装包 | 系统与验证环境 |
| --- | --- | --- |
| macOS · Apple 芯片 | [0.3.4 DMG](https://github.com/ChocoOrange27/Film-Edge/releases/tag/v0.3.4-macos-arm64) | 要求 macOS 13 或更新版本。在 macOS 27.2.1 arm64 上验证。 |
| Windows · x64 | [0.3.4 便携 ZIP](https://github.com/ChocoOrange27/Film-Edge/releases/tag/v0.3.4-windows-x64) | 在 Windows 11 25H2 x64 上验证。 |

- **macOS** 打开 DMG，将 `Film Edge.app` 拖入「应用程序」，再从该文件夹打开。预览包使用 ad-hoc 签名。如果系统提示无法验证开发者，可先核对 Release 中的 SHA-256，再按 Apple 的说明操作。[Apple 安装说明](https://support.apple.com/zh-cn/102445)
- **Windows** 将 ZIP 完整解压到可写的文件夹，再双击 `Film Edge.exe`。移动时一起复制 EXE 所在的完整文件夹。GPU 渲染需要显卡驱动支持 Vulkan，应用也提供 SVG 兼容渲染。

## 使用

1. 导入 JPEG、PNG、TIFF 照片，或直接拖入照片和文件夹。
2. 在主界面选择胶卷、画幅、片门和齿孔底色。按住空格或点击「原图」查看完整照片。
3. 点击「裁切与构图」。拖动照片调整取景，使用滚轮、触控板或右侧滑块缩放。点击「应用构图」确认，或点击「取消」放弃本次调整。
4. 通过「保存位置 → 更改…」选择导出文件夹，支持外置磁盘。程序会记住选择，点击路径可打开文件夹。
5. 点击「导出当前照片」，或将当前样式应用到全部照片后批量导出。

当前源码构建版在右侧「边框设置」顶部提供「快速调参预览」，默认关闭。手动勾选后，拖动文字亮度、片基雾化或漏光强度等滑块时，边框先用最长边上限 800 px 的分辨率预览，停止调整后恢复常规清晰度。程序会记住开关状态，导出分辨率由导出设置决定。

导出默认在工作区 `exports/`，也可自选保存位置。单张和批量导出均使用当前保存位置。原照片只读，遇到同名文件会按顺序另存。批量导出按列表顺序递增帧号，每张照片保留独立构图。Windows 资源充足时最多同时导出两张，大图逐张处理。点击取消会完成已经开始的导出，并跳过尚未开始的照片。

## 当前范围

- 原项目的 16 种画幅：135、半格、XPan、135 全片宽、120 6×4.5 至 6×17，以及 Super 8 / Super 16 / 35 mm / 65 mm 电影规格。
- 29 种胶卷选项；Kodak、Fuji、Ilford、Eastman 等片边布局，DX 条码、帧号、原厂文字、Fuji 点阵字模和工厂色条。
- 完整 / 窄片边、自动或手选片门、相机与过片种子、白 / 黑 / 透明齿孔，以及 120 的 65 mm 裁切齿孔。
- 日期后背适用原项目支持的 135、半格、6×4.5。LCD、点阵及拍摄数据字模可选。
- 输出 JPEG、PNG、LZW TIFF，**sRGB、8 bit**。PNG/TIFF 可保留透明齿孔；JPEG 会把透明齿孔填为暖白。原始 TIFF 的 16 位精度不在当前导出范围内。
- 固定画幅需要裁切。独立裁切页面显示画面保留比例；拖动和缩放按本地动画帧更新，不重新解码整张图。没有 RAW 解码和胶片调色功能。

Windows 原生渲染使用 SpektraLab 的 Vulkan 后端、片门与齿孔着色器、字形覆盖率栅格和印字扩散代码。片门的散射光会采样当前构图的照片边缘。Windows 使用上游支持的 Nimbus 字体及原项目的 Fuji、Ilford 点阵字模。macOS 使用原版 `overscan.metal` 和系统 CoreText 字体。两个平台共享片边布局、色相校准和导出的图层合成。

Film Edge 给已调好色的照片加框。Windows 默认由 Vulkan 合成照片和片边，再由 Sharp 编码。带漏光或相邻电影帧的构图、超出 GPU 合成预算的图片，以及原生渲染不可用的情况，会使用写入独立图层文件的 SVG 合成路径。两种路径完成后均清理临时文件。片边显影采用校准过的色彩响应。参见 [来源与修改说明](NOTICE.md)。

## 文件与磁盘

应用本体、源码、开发依赖、构建临时文件及应用管理的数据可随工作区放在外置盘。照片导出默认在工作区，可通过界面另选目录。系统管理的图形缓存、宿主临时文件及诊断日志可能位于系统盘。

| 目录 | 内容 |
| --- | --- |
| `app/`、`src/` | 桌面界面、系统接口、共享边框核心 |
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

## 开发与构建

在仓库根目录使用 Node.js 22.12 或更新版本，从锁文件安装依赖并运行共享测试。

```sh
npm ci --include=optional
npm test
npm start
```

### macOS

在 Apple 芯片 Mac 上构建。需要 Xcode Command Line Tools 和带 `pip` 的 Python 3。打包时会自动编译并嵌入 Metal / CoreText 模块。

```sh
node scripts/install-dmg-tools.cjs
npm run build:mac -- --release
npm run build:dmg
node scripts/verify-installation.cjs arm64 --release
```

发布镜像位于 `dist/Film-Edge-0.3.4-macOS-arm64.dmg`。`--release` 生成可独立安装的应用。安装自检会挂载 DMG，验证 Finder 布局和签名，并将应用复制到源码目录外的临时目录实际运行。自检使用独立的用户目录，检查 Metal 及 JPEG、PNG、LZW TIFF 导出。

使用 `npm run build:mac` 可构建绑定外置工作区的自用版，读取该工作区原有的设置和配方。使用 `npm run build:native` 可为开发版单独生成原生模块，再用 `node scripts/test-native.cjs` 验证图像导出。早期版本的窗口操作和外置盘验证详见 [macOS 0.3.1 验证记录](docs/VALIDATION.md)。

### Windows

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

构建产物位于 `dist/Film Edge-win32-x64/Film Edge.exe` 和 `dist/Film-Edge-0.3.4-Windows-x64.zip`。便携包自带 Electron、Sharp、原生渲染器和字库。

把完整应用目录移走后，可以把新目录作为 `node scripts/verify-build.cjs win32 x64` 的最后一个参数，再运行一次包内自检。

#### Windows 实测

验证环境为 **Windows 11 25H2 x64，内部版本 26200.9974**，配备 NVIDIA GeForce RTX 5070 Ti Laptop GPU。开发工具为 Node.js 22.12.0、npm 10.9.0 和 Python 3.12.10。包内自检要求加载 `@img/sharp-win32-x64`，确认 JPEG、PNG、TIFF 实际使用 Vulkan 合成，并记录便携数据路径。

0.3.4 通过 36 项测试，覆盖导出尺寸、EXIF 方向、透明源图、透明齿孔、并行同名保存和取消。

包含快速调参预览的源码构建版通过 42 项测试。Windows 便携构建实测了预览分辨率切换、重启后恢复开关状态，以及 JPEG、PNG 和 LZW TIFF 导出。

0.3.3 通过 32 项共享测试。开发版和解压到源码外的便携版均加载了 Vulkan 与 Sharp 0.35.5（libvips 8.18.7）。包内实测 JPEG、PNG 和 LZW TIFF 都带 sRGB 配置且为 8 bit。PNG/TIFF 的齿孔透明，JPEG 使用暖白。以 6000 × 4000 的合成图导出了 6227 × 5761 的全尺寸 JPEG，另验证了两张照片批量导出、原图哈希与临时图层清理。

0.3.2 的便携版验收覆盖资源管理器拖放、原图切换、裁切取消与应用、单张和批量导出、自选保存位置重启恢复，以及完整应用从 D 盘复制到 C 盘。

#### 导出计时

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

#### 片边印字与散射

CineStill 120 采用原版 Film Edge 页面的加宽厂名、独立 `800T`、帧号和对侧三角。按 Vision 2383 样图校准了浅粉白印字和近黑片基。Portra 的 SVG 字形坐标避免了早期版会破坏 `0` 内孔的数值格式错误。

实测了 CineStill 120 的横幅与竖幅、Portra 400 的 120 印字和 135 齿孔、Velvia 100 的 `RVP100` 点阵及 Ilford HP5 Plus 400 的银灰方点字和 DX 条码。以同构图的亮色与黑色输入检查片门散射，亮色在片门外产生对应色相，画面中心保留原色。

macOS 原生路径通过 CoreText 使用 Helvetica Neue、Menlo 和 Arial Narrow。Windows 使用原版非 Apple 路径的自由字体映射，Helvetica Neue Medium 由 Nimbus Sans Bold 绘出。两个平台的字形与抗锯齿细节会有差异。本次视觉检查使用 Windows 成品及 SpektraLab 的样图。macOS 实机结果见 [既有 macOS 验收记录](docs/VALIDATION.md)。

## 反馈

报告问题时请附上 Film Edge 版本、操作系统、芯片架构和复现步骤。[GitHub Issues](https://github.com/ChocoOrange27/Film-Edge/issues)

## 许可证与来源

Film Edge 是基于 SpektraLab 制作的独立派生工具，采用 GPL-3.0-or-later。上游版本、随附字体的许可和本项目修改记录随源码提供。[许可证](LICENSE) · [来源与修改说明](NOTICE.md) · [SpektraLab](https://github.com/JamesQiu2005/SpektraLab)
