# Film Edge

Film Edge 是一个完全本地运行的胶片边框工具，基于 SpektraLab 的片边数据、点阵字模与布局代码制作。当前源码基线是 **0.3.2**，已在 Apple 芯片 Mac 上验证。Windows x64 是下一步的移植目标，构建入口和验收方法见下文。

## 使用

1. 在访达中打开构建出的 `dist/Film Edge-darwin-arm64/Film Edge.app`。工作区放在外置盘上时，可从该盘直接运行。
2. 导入 JPEG、PNG、TIFF 照片，或直接拖入照片和文件夹。
3. 在主界面选择胶卷、画幅、片门和齿孔底色；按住空格或点击“原图”查看完整原始照片。
4. 点击“裁切与构图”进入独立页面。拖动照片调整取景，滚轮／触控板或右侧滑块缩放；三分线辅助构图。点击“应用构图”确认，或“取消”放弃本次构图调整。
5. 在导出按钮下方的“保存位置 → 更改…”中选择保存文件夹，支持外置磁盘；程序会记住选择，下次打开继续使用。点击路径可打开该文件夹。
6. 回到主界面后，单击“导出当前照片”，或“应用当前样式到全部”后批量导出。

这个包的应用配置要求 macOS 13 或更新版本。应用本体、设置、应用管理的缓存和默认导出都在外置工作区。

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
| `dist/` | macOS 应用、ZIP、DMG 与体积测量报告 |
| `exports/` | 默认导出目录（可更改） |
| `test-output/` | 自检图片、界面截图和报告 |

从工作区打开时，程序通过父目录中的 `film-edge.workspace.json` 找到配方、设置和保存位置。构建和本机运行会生成缓存、测试报告和安装包。Git 仓库包含源码、运行资源、测试和上游许可。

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

Windows 移植从共享 Electron 界面、Sharp 导出和 SVG 兼容渲染开始。仓库已有以下构建和包内验证入口，需在原生 Windows 上完成适配与实测。当前 ZIP 归档脚本使用 Python 3。

```powershell
node scripts/package.cjs win32 x64
node scripts/verify-build.cjs win32 x64
```

首个交付目标是 `dist/Film Edge-win32-x64/Film Edge.exe` 所在的可搬移应用目录和配套 ZIP。开发约定、兼容性检查和验收方法见 [AGENTS.md](AGENTS.md)。

## 来源

[SpektraLab](https://github.com/JamesQiu2005/SpektraLab) · GPL-3.0-or-later。
本项目为独立派生工具，许可证及修改说明见 `LICENSE` 与 `NOTICE.md`。
