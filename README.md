<p align="center">
  <img src="assets/icon.png" width="76" height="76" alt="">
</p>

<h1 align="center">Film Edge</h1>

<p align="center">为已调色的照片添加胶片片边、齿孔与胶卷印字。</p>

<p align="center">
  <a href="#下载与安装">下载与安装</a> ·
  <a href="#快速开始">快速开始</a> ·
  <a href="#片边与画幅">片边与画幅</a> ·
  <a href="#开发与构建">开发与构建</a>
</p>

![路灯与月亮的原图与 Kodak Portra 400 的 135 胶片边框成片](docs/images/film-edge-cover.webp)

<p align="center"><sub>左为原图，右为 Kodak Portra 400 · 135 全画幅成片。</sub></p>

Film Edge 是一款离线胶片边框工具，支持 Apple 芯片 Mac、Windows x64 和 Android 10+。你可以为每张照片独立取景，把常用边框存为配方，再单张或批量导出。照片在本机处理，原文件只读。

## 下载与安装

| 平台 | 下载预览版 | 系统与验证环境 |
| --- | --- | --- |
| macOS · Apple 芯片 | [DMG 安装镜像（0.3.4）](https://github.com/ChocoOrange27/Film-Edge/releases/download/v0.3.4-macos-arm64/Film-Edge-0.3.4-macOS-arm64.dmg) · [发布说明](https://github.com/ChocoOrange27/Film-Edge/releases/tag/v0.3.4-macos-arm64) | macOS 13 或更新版本。在 macOS 27.2.1 arm64 上验证。 |
| Windows · x64 | [便携 ZIP（0.4.1）](https://github.com/ChocoOrange27/Film-Edge/releases/download/v0.4.1/Film-Edge-0.4.1-Windows-x64.zip) · [发布说明](https://github.com/ChocoOrange27/Film-Edge/releases/tag/v0.4.1) | 在 Windows 11 25H2 x64 上验证。 |
| Android · arm64 / x86_64 | [APK 安装包（0.4.1）](https://github.com/ChocoOrange27/Film-Edge/releases/download/v0.4.1/Film-Edge-0.4.1-android.apk) · [发布说明](https://github.com/ChocoOrange27/Film-Edge/releases/tag/v0.4.1) | Android 10（API 29）或更新版本。0.4.0 在 Redmi K20 Pro（Android 11 / Adreno 640）上实机验证，0.4.1 通过 133 项 JVM 测试与 R8 Release 构建。 |

macOS 0.3.4 发布包基于提交 `9c0cf4d` 构建。 [下载 0.3.4 源码 ZIP](https://github.com/ChocoOrange27/Film-Edge/archive/9c0cf4d61b34711c133ea608ab896d1a6ced9472.zip)

<details>
<summary>SHA-256 校验值</summary>

```text
Film-Edge-0.3.4-macOS-arm64.dmg
c7d0a96e60a3c709b7b5b4bb2f53f22e3ad2d0bdc4eb458f00a7e0ed22bc9551

Film-Edge-0.4.1-Windows-x64.zip
5050d53cced64e84f959155287ac51ed547405e25d17a256e6e7ba99f696a97f

Film-Edge-0.4.1-android.apk
a54590d9bfb4f4b25b500ee2f80f16339e0e7400637d44a1ab6a302a33a9a237
```

</details>

- **macOS** 打开 DMG，把 `Film Edge.app` 拖入「应用程序」，再从该文件夹打开。发布包采用 ad-hoc 签名。如系统提示无法验证开发者，先用上面的 SHA-256 校验 DMG，再按 Apple 的说明操作。 [Apple 安装说明](https://support.apple.com/zh-cn/102445)
- **Windows** 将 ZIP 完整解压到可写文件夹，再双击 `Film Edge.exe`。移动时请一起复制 EXE 所在的完整文件夹。GPU 渲染需要支持 Vulkan 的显卡驱动，应用也提供 SVG 兼容渲染。
- **Android** 下载 `Film-Edge-0.4.1-android.apk` 后在手机上直接安装（不含任何网络权限，全部在本机离线渲染）。默认启用 Vulkan 计算着色器加速，不支持的设备会自动回退至多线程 C++ CPU 渲染。支持系统相册多选、文件夹导入和系统分享传入；导出默认写入系统相册 `Pictures/Film Edge`，也可在「导出」页指定自定义文件夹（SAF）。

## 快速开始

![Film Edge 在 Windows 上的工作区，左侧是照片列表，中间是 Portra 400 边框预览，右侧是边框设置和导出按钮](docs/images/film-edge-workspace.webp)

1. 拖入 JPEG、PNG 或 TIFF 文件，也可以拖入整个文件夹。如果扫描回来的整卷照片顺序颠倒，可在照片列表顶部（Android 端在「照片队列」内）点击「一键倒序」，或直接拖动照片卡片 / 手柄手动微调顺序，批量导出帧号自动递增会严格跟随当前列表顺序。
2. 在右侧选择胶卷、画幅、片门和齿孔底色。按住空格或点击「原图」查看完整照片。
3. 打开「裁切与构图」，拖动照片定位，使用滚轮、触控板或滑块缩放。查看画面保留比例后，点击「应用构图」确认。
4. 把常用组合存入「我的配方」，通过「保存位置 → 更改…」选择文件夹。可以单张导出，也可以把当前样式应用到全部照片后批量导出。

可以在「边框设置」顶部（Android 端在「细节」页）手动开启「快速调参预览」。默认关闭，开启后拖动片边滑块时先显示最长边上限为 800 px 的边框预览，停止调整后恢复常规清晰度。开关状态会在重启后保留。

## 片边与画幅

![三种导出样例，从左到右为 Fujifilm Velvia 100 的 120 6×6、CineStill 800T 的 120 6×7 和 Ilford HP5 Plus 400 的 135 半格](docs/images/film-edge-formats.webp)

<p align="center"><sub>同一张演示照片选用三种胶卷与画幅，呈现不同的取景、印字和齿孔。</sub></p>

- **16 种画幅**覆盖 135、半格、XPan、135 全片宽、120 的 6×4.5 至 6×17，以及 Super 8、Super 16、35 mm 和 65 mm 电影胶片规格。
- **29 款胶卷**包含 Kodak、Fujifilm、Ilford 和 Eastman 等片边布局，可显示原厂印字、帧号、DX 条码和工厂色条。
- **片门与齿孔**支持完整和窄片边、自动和手选片门，以及相机和过片种子。齿孔底色可以选暖白、黑色或透明，120 画幅还可选 65 mm 裁切齿孔。
- **日期后背**提供 LCD、点阵和拍摄数据字模，适用于支持的 135、半格与 6×4.5 画幅。

## 导出与工作区

导出为 8 bit sRGB。可以保留可用分辨率，也可以在导出设置中限制最长边。

| 文件格式 | 齿孔底色 |
| --- | --- |
| JPEG | 暖白或黑色。选择透明时以暖白导出。 |
| PNG | 暖白、黑色或透明。 |
| TIFF · LZW | 暖白、黑色或透明。 |

导出默认写入工作区的 `exports/`，支持选择外置磁盘上的文件夹。遇到同名文件会按顺序另存。批量导出可以递增帧号，每张照片保留独立取景。取消时会完成已经开始的导出，并跳过其余照片。Android 端支持导出 JPEG 与 PNG，默认写入系统相册 `Pictures/Film Edge` 并支持 SAF 自定义文件夹。 [工作区与数据位置](docs/DEVELOPMENT.md#文件与磁盘)

## 开发与构建

### 桌面端（macOS / Windows）

在仓库根目录使用 Node.js 22.12 或更新版本。

```sh
npm ci --include=optional
npm test
npm start
```

### Android 端

在 `android/` 目录使用 JDK 17、Android SDK 35、NDK `27.2.12479018` 与 CMake `3.31.1`（Windows 上需保证 NDK 路径为纯 ASCII）：

```sh
cd android
./gradlew testDebugUnitTest assembleRelease
```

macOS 使用 Metal 和 CoreText，Windows x64 使用 Vulkan，Android 使用原生 Vulkan 计算着色器（自动回退多线程 CPU）。完整的打包命令、驱动要求、平台验收和导出计时见开发指南。 [开发指南](docs/DEVELOPMENT.md) · [macOS 验收记录](docs/VALIDATION.md)

## 反馈

报告问题时请附上 Film Edge 版本、操作系统、芯片架构和复现步骤。 [GitHub Issues](https://github.com/ChocoOrange27/Film-Edge/issues)

## 许可证与来源

Film Edge 基于 SpektraLab 的片边布局、字模和渲染代码制作，采用 GPL-3.0-or-later。上游版本、字体许可、演示照片来源和修改记录随源码提供。 [许可证](LICENSE) · [来源与修改说明](NOTICE.md) · [SpektraLab](https://github.com/JamesQiu2005/SpektraLab)
