# Film Edge 开发指引

Film Edge 是离线的胶片边框工具。当前基线为 0.3.2，Apple 芯片 macOS 已验证。Windows x64 移植从本仓库的共享实现开始。用户侧使用和构建命令见 [README.md](README.md)。

## 代码入口

- `app/` 是 Electron 主进程、预加载脚本、界面和裁切交互。保留现有 IPC 校验、沙盒和本地运行方式。
- `src/layout.cjs`、`src/marks.cjs` 和 `src/render.cjs` 共用胶卷数据、片门几何、字模和 SVG 合成。`src/film-material.cjs` 提供与原版色相对照的印字和片基颜色响应。
- `src/images.cjs` 负责 EXIF 方向、sRGB 转换和导出。预览使用小尺寸内嵌图。全尺寸导出通过临时目录中的相对路径引用独立图层，避免 SVG/XML 的长属性限制。`src/batch.cjs` 负责队列和取消。
- `src/workspace.cjs` 和 `src/preferences.cjs` 负责工作区定位、配方和保存位置。`native/` 和 `src/native-material.cjs` 提供 macOS Metal / CoreText、Windows x64 Vulkan 渲染及 SVG 兼容入口。
- `third_party/SpektraLab/` 和 `third_party/SpektraLab-Windows/` 固定布局、Metal 及 Vulkan 等原版源码的版本。保留许可证、归属说明与 `UPSTREAM.json`，派生逻辑放在本项目源码中。

## 开发与验证

在仓库根目录使用 Node.js 22.12 或更新版本。运行 `npm ci --include=optional` 安装锁定依赖，`npm test` 跑共享测试，`npm start` 启动开发版。Sharp 的可选依赖提供目标架构的原生图像库，检查本机和包内的加载情况。

- 为平台适配修改共享入口，维持 macOS 的原生构建、外置工作区定位和已有偏好兼容性。导入原照片保持只读，批量导出保留每张图的独立构图。
- 源码提交包含运行资源、锁文件、测试和文档。将 `node_modules/`、`dist/`、`exports/`、`.cache/`、`.tmp/`、`.film-edge-data/`、`test-output/` 和生成的 Mac 原生模块留在本地。
- 测试使用演示图或合成图。涉及文件路径和配方时，用独立测试目录，覆盖带中文和空格的路径。

## Windows 移植验收

1. 在原生 Windows 上用该机架构的 Node.js 启动 Electron，跑完共享测试，修复文件选择、拖放、路径和图像库加载问题。
2. 从 `node scripts/package.cjs win32 x64` 完成可搬移包。检查 `scripts/package.cjs` 生成的 `film-edge.install.json` 和 `src/workspace.cjs` 的优先级。Windows 包应能在源码目录以外运行，移动到另一盘符后仍可定位设置、缓存、临时文件和默认导出目录。macOS 的安装记录仍服务于原有迁移方式。
3. 从打包的 `Film Edge.exe` 启动实际窗口，验证原图切换、裁切应用与取消、导出目录重启恢复、单张及批量导出。用 `node scripts/verify-build.cjs win32 x64` 补充包内导出自检，再把完整包移出源码目录做一次启动和导出。
4. 验证 JPEG、PNG、LZW TIFF 为 8-bit sRGB。PNG/TIFF 的透明齿孔应保留透明，JPEG 使用暖白底。检查 EXIF 方向、大图全尺寸输出、同名另存和取消后剩余任务的状态。
5. 比较 Kodak Portra 400、富士反转片和黑白胶卷的片边，检查印字色相、片基和齿孔边缘。记录 SVG 与 Mac 原生渲染的可见差异，并以实测结果报告兼容范围。

交付包括可直接双击的 `Film Edge.exe` 所在目录、Windows ZIP、复现命令和实际通过的检查。只有在对应架构或环境完成测试后，才记录该环境为已验证。
