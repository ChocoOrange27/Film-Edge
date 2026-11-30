# Film Edge

Film Edge 是一个完全本地运行的胶片边框工具，基于 SpektraLab 的片边数据、点阵字模与布局代码制作。**0.3.2** 提供 Windows x64 便携版，以及 Apple 芯片 Mac 的原生材质版本。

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

原生渲染直接编译原项目未经修改的 `overscan.metal`，复用片门距离场、微小边缘起伏、齿孔冲切误差、毛边和柔边参数。macOS 字迹使用 CoreText 的 Helvetica Neue、Menlo 与 Arial Narrow 字形，并按原项目的扩散尺度与印字密度变化绘制。片边印字和雾化在曝光空间相加，再通过按原项目实拍色相校准的显影响应得到画面颜色。孔缘沿用原项目的散射光公式。

共享 SVG 合成器给已经调好色的照片加框。全尺寸导出使用独立图层文件进行无损合成，完成后清理临时图层。片边显影是原项目光谱引擎的近似实现。Metal 不可用时采用 SVG 兼容绘制，普通文字使用开源 Arimo。参见 `NOTICE.md`。

## 文件与磁盘

应用本体、源码、开发依赖、构建临时文件及应用管理的数据可随工作区放在外置盘。照片导出默认在工作区，可通过界面另选目录。系统管理的图形缓存、宿主临时文件及诊断日志可能位于系统盘。

| 目录 | 内容 |
| --- | --- |
| `app/`、`src/` | 桌面界面、系统接口、共享边框核心 |
| `native/` | macOS Metal / CoreText 原生材质模块源码 |
| `third_party/` | 固定版本的原项目参考代码 |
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

在原生 Windows x64 上，从仓库根目录运行以下命令。PATH 上需要 Windows x64 版 Node.js 22.12 或更新版本、随附的 `npm.cmd` 和用于生成 ZIP 的 Python 3。关闭开发版窗口后再继续打包。

```powershell
npm.cmd ci --include=optional
npm.cmd test
npm.cmd start
node scripts/package.cjs win32 x64
node scripts/verify-build.cjs win32 x64
```

构建产物位于 `dist/Film Edge-win32-x64/Film Edge.exe` 和 `dist/Film-Edge-0.3.2-Windows-x64.zip`。本次本机交付路径相对于源码目录如下。

- `../Windows 便携版/Film Edge-win32-x64/Film Edge.exe`
- `../Windows 便携版/Film-Edge-0.3.2-Windows-x64.zip`

把完整应用目录移走后，可以把新目录作为 `node scripts/verify-build.cjs win32 x64` 的最后一个参数，再运行一次包内自检。

#### Windows 实测

验证环境为 **Windows 11 25H2 x64，内部版本 26200.9974**。使用 Node.js 22.12.0、npm 10.9.0 和 Python 3.12.10。29 项共享测试通过。开发版 Electron 和包内 Electron 均加载了 `@img/sharp-win32-x64`，Sharp 为 0.35.5，libvips 为 8.18.7。包内自检覆盖 JPEG、PNG 和 TIFF，并记录实际加载的原生模块和数据路径。

在含中文与空格的路径中完成构建、资源管理器拖放、原图切换、裁切取消／应用和单张 JPEG 导出。完整目录先移出源码目录，再带着设置从 D 盘复制到 C 盘测试，确认设置、缓存、临时目录和默认导出随 EXE 定位。使用原生文件夹选择器指定保存位置，向该位置批量导出三张 JPEG，重启后确认保存位置恢复。输入包含 TIFF 和带方向标记的 JPEG，竖幅 JPEG 按 EXIF 方向显示。

通过界面的“保留可用分辨率”选项，将 6000 × 4000 的合成照片导出为 6227 × 5761 的 8-bit sRGB JPEG。导出沿用 0.3.2 的独立 PNG 图层合成，完成后清理图层，原照片哈希一致。包内自检成品的像素和元数据确认 JPEG、PNG、LZW TIFF 均为 8-bit sRGB。PNG 和 TIFF 保留透明齿孔，JPEG 齿孔为暖白。

#### Windows SVG 片边对照

使用同一张演示照片和 135 画幅检查了三款 Windows 导出。Portra 400 的片基呈深暖棕，金棕色 `KODAK PORTRA 400` 印字轮廓清楚。Velvia 100 的 `RVP100` 印字呈偏黄的金色，圆点间隔可辨。Ilford HP5 Plus 400 的片基呈中性深灰，`ILFORD HP5 PLUS` 方点字和 DX 条码为银灰色。三款的齿孔均为轮廓规整的圆角矩形。

Windows 和 macOS 共享片边布局、点阵字模和校准色相。Windows SVG 中，普通字使用 Arimo 轮廓，文字和孔缘更利落。Mac 原生路径使用 CoreText 字形与印字扩散，Metal 还会表现冲切微扰、孔缘柔化和孔肩高光。Mac 侧的描述依据渲染实现和既有验收记录，同参数的 0.3.2 Mac 图像逐图比对待补。参见 [macOS 验收记录](docs/VALIDATION.md)。

## 来源

[SpektraLab](https://github.com/JamesQiu2005/SpektraLab) · GPL-3.0-or-later。
本项目为独立派生工具，许可证及修改说明见 `LICENSE` 与 `NOTICE.md`。
