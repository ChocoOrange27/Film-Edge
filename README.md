# Film Edge

Film Edge 是一个完全本地运行的胶片边框工具，使用 SpektraLab 的片边布局、字模与渲染代码。**0.3.3** 为 Windows x64 增加 Vulkan 片边渲染。Apple 芯片 Mac 使用 Metal 和 CoreText。

## 使用

1. Windows 下将 ZIP 完整解压到可写的文件夹，双击 `Film Edge.exe`。macOS 下在访达中打开构建出的 `dist/Film Edge-darwin-arm64/Film Edge.app`。
2. 导入 JPEG、PNG、TIFF 照片，或直接拖入照片和文件夹。
3. 在主界面选择胶卷、画幅、片门和齿孔底色；按住空格或点击“原图”查看完整原始照片。
4. 点击“裁切与构图”进入独立页面。拖动照片调整取景，滚轮／触控板或右侧滑块缩放；三分线辅助构图。点击“应用构图”确认，或“取消”放弃本次构图调整。
5. 在导出按钮下方的“保存位置 → 更改…”中选择保存文件夹，支持外置磁盘；程序会记住选择，下次打开继续使用。点击路径可打开该文件夹。
6. 回到主界面后，单击“导出当前照片”，或“应用当前样式到全部”后批量导出。

macOS 包要求 macOS 13 或更新版本，应用管理的数据和默认导出位于外置工作区。Windows 便携版以 EXE 所在目录为工作区，运行时自带 Electron 和 Sharp，可移动整个目录后直接打开。

导出默认在工作区 `exports/`，也可自选保存位置。更改目录不会搬动已有照片；单张和批量导出均使用当前保存位置，批量进行中暂不能更改。原照片只读；遇到同名文件自动另存。批量导出默认按列表顺序递增帧号，支持取消剩余任务。每张照片保留独立构图；保存配方可重复使用胶卷与片边参数。

## 当前范围

- 原项目的 16 种画幅：135、半格、XPan、135 全片宽、120 6×4.5 至 6×17，以及 Super 8 / Super 16 / 35 mm / 65 mm 电影规格。
- 29 种胶卷选项；Kodak、Fuji、Ilford、Eastman 等片边布局，DX 条码、帧号、原厂文字、Fuji 点阵字模和工厂色条。
- 完整 / 窄片边、自动或手选片门、相机与过片种子、白 / 黑 / 透明齿孔，以及 120 的 65 mm 裁切齿孔。
- 日期后背适用原项目支持的 135、半格、6×4.5。LCD、点阵及拍摄数据字模可选。
- 输出 JPEG、PNG、LZW TIFF，**sRGB、8 bit**。PNG/TIFF 可保留透明齿孔；JPEG 会把透明齿孔填为暖白。原始 TIFF 的 16 位精度不在当前导出范围内。
- 固定画幅需要裁切。独立裁切页面显示画面保留比例；拖动和缩放按本地动画帧更新，不重新解码整张图。没有 RAW 解码和胶片调色功能。

Windows 原生渲染使用 SpektraLab 的 Vulkan 后端、片门与齿孔着色器、字形覆盖率栅格和印字扩散代码。片门的散射光会采样当前构图的照片边缘。Windows 使用上游支持的 Nimbus 字体及原项目的 Fuji、Ilford 点阵字模。macOS 使用原版 `overscan.metal` 和系统 CoreText 字体。两个平台共享片边布局、色相校准和导出的图层合成。

Film Edge 给已调好色的照片加框。全尺寸导出将照片、片门遮罩、片基和前景写入独立图层文件，完成后清理临时图层。片边显影采用校准过的色彩响应。Vulkan 或 Metal 不可用时，应用使用共享 SVG 兼容路径。参见 [来源与修改说明](NOTICE.md)。

## 文件与磁盘

应用本体、源码、开发依赖、构建临时文件及应用管理的数据可随工作区放在外置盘。照片导出默认在工作区，可通过界面另选目录。系统管理的图形缓存、宿主临时文件及诊断日志可能位于系统盘。

| 目录 | 内容 |
| --- | --- |
| `app/`、`src/` | 桌面界面、系统接口、共享边框核心 |
| `native/` | Windows Vulkan 和 macOS Metal / CoreText 原生渲染模块源码 |
| `third_party/` | 来自 SpektraLab 的固定版本源码 |
| `assets/` | 演示图、自己的图标、字模和轻量颗粒 |
| `node_modules/` | 开发依赖 |
| `.cache/` | npm 和 Electron 下载缓存 |
| `.tmp/` | 构建暂存、工具临时文件 |
| `.film-edge-data/` | 偏好、配方与应用缓存 |
| `dist/` | Windows 便携目录和 ZIP，以及 macOS 应用、ZIP、DMG 与体积测量报告 |
| `exports/` | 默认导出目录（可更改） |
| `test-output/` | 自检图片、界面截图和报告 |

开发版和 macOS 包可通过父目录中的 `film-edge.workspace.json` 定位工作区。macOS 包通过 `film-edge.install.json` 中的绝对路径支持从 Finder 复制出的应用。Windows 包以 EXE 所在目录定位，打包时省去这份安装记录。Windows 的设置、配方和应用缓存位于 `.film-edge-data/`，运行临时文件位于 `.tmp/runtime/`，默认导出位于 `exports/`。自选保存位置按所选的绝对路径记忆。

## 开发与构建

在仓库根目录使用 Node.js 22.12 或更新版本，从锁文件安装依赖并运行共享测试。

```sh
npm ci --include=optional
npm test
npm start
```

### macOS

使用 macOS Command Line Tools 中的 Swift 编译器构建 Metal / CoreText 模块。开发时可用 `npm run build:native` 单独生成模块，再用 `npm start` 查看原生渲染。打包时会自动编译并嵌入该模块。

```sh
npm run build:native
node scripts/test-native.cjs
npm run build:mac
node scripts/verify-build.cjs darwin arm64
```

使用 `node scripts/install-dmg-tools.cjs` 和 `npm run build:dmg` 可生成 DMG。DMG 的 Python 构建库安装在工作区 `.cache/dmg-python/`。macOS 包采用本地 ad-hoc 签名。原生模块的 Foundation 用户目录和缓存指向 `.film-edge-data/native-home/`。

macOS 已验证窗口操作、JPEG/PNG/TIFF 导出和外置盘启动。早期版本的验证细节见 [docs/VALIDATION.md](docs/VALIDATION.md)。保存位置的集成检查使用 `node scripts/check-output-directory.cjs`，体积测量使用 `npm run measure:size`。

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

构建产物位于 `dist/Film Edge-win32-x64/Film Edge.exe` 和 `dist/Film-Edge-0.3.3-Windows-x64.zip`。便携包自带渲染器和字库，原生片边需要 Vulkan 驱动。将 ZIP 完整解压后双击 EXE。源码位于 `windows-port` 分支。

- 本机 EXE 位于 `../Windows 便携版/Film Edge 0.3.3-win32-x64/Film Edge.exe`
- 本机 ZIP 位于 `../Windows 便携版/Film-Edge-0.3.3-Windows-x64.zip`

把完整应用目录移走后，可以把新目录作为 `node scripts/verify-build.cjs win32 x64` 的最后一个参数，再运行一次包内自检。

#### Windows 实测

验证环境为 **Windows 11 25H2 x64，内部版本 26200.9974**，配备 NVIDIA GeForce RTX 5070 Ti Laptop GPU。开发工具为 Node.js 22.12.0、npm 10.9.0 和 Python 3.12.10。包内自检要求加载 `@img/sharp-win32-x64` 和 Vulkan 渲染器，并记录 JPEG、PNG、TIFF 的导出结果与便携数据路径。

0.3.3 通过 32 项共享测试。开发版和解压到源码外的便携版均加载了 Vulkan 与 Sharp 0.35.5（libvips 8.18.7）。包内实测 JPEG、PNG 和 LZW TIFF 都带 sRGB 配置且为 8 bit。PNG/TIFF 的齿孔透明，JPEG 使用暖白。以 6000 × 4000 的合成图导出了 6227 × 5761 的全尺寸 JPEG，另验证了两张照片批量导出、原图哈希与临时图层清理。

0.3.2 的便携版验收覆盖资源管理器拖放、原图切换、裁切取消与应用、单张和批量导出、自选保存位置重启恢复，以及完整应用从 D 盘复制到 C 盘。0.3.3 沿用同一便携工作区和图层合成入口。

#### 片边印字与散射

CineStill 120 采用原版 Film Edge 页面的加宽厂名、独立 `800T`、帧号和对侧三角。按 Vision 2383 样图校准了浅粉白印字和近黑片基。Portra 的 SVG 字形坐标避免了早期版会破坏 `0` 内孔的数值格式错误。

实测了 CineStill 120 的横幅与竖幅、Portra 400 的 120 印字和 135 齿孔、Velvia 100 的 `RVP100` 点阵及 Ilford HP5 Plus 400 的银灰方点字和 DX 条码。以同构图的亮色与黑色输入检查片门散射，亮色在片门外产生对应色相，画面中心保留原色。

macOS 原生路径通过 CoreText 使用 Helvetica Neue、Menlo 和 Arial Narrow。Windows 使用原版非 Apple 路径的自由字体映射，Helvetica Neue Medium 由 Nimbus Sans Bold 绘出。两个平台的字形与抗锯齿细节会有差异。本次视觉检查使用 Windows 成品及 SpektraLab 的样图。macOS 实机结果见 [既有 macOS 验收记录](docs/VALIDATION.md)。

## 来源

[SpektraLab](https://github.com/JamesQiu2005/SpektraLab) · GPL-3.0-or-later。
本项目为独立派生工具，许可证及修改说明见 `LICENSE` 与 `NOTICE.md`。
