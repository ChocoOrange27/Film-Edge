# Film Edge 0.3.1 — validation

Date: 2026-11-17. Host: macOS 27.2.1, Apple M1 (arm64).
Scope: macOS personal-use application. Windows development is paused at
the user's request; no Windows application is included.

## Source and layout agreement

Reference: JamesQiu2005/SpektraLab revision
`f61769b6779632497cb9c457945326c8de45436e`.

`scripts/upstream-oracle.py` compiles the original Swift layout, random,
imprint and glyph functions with minimal application-state scaffolding.
The upstream files in `third_party/` remain byte-identical to their Git
blobs; compiler products and caches are directed into this workspace.

The JavaScript port agrees with 66 original-Swift cases: 11 still formats ×
3 camera seeds × 2 scan views. Assertions cover canvas dimensions, pixel
pitch, film width, gate geometry and radii, perforation phase and rectangles,
scan rotation, transforms and Fuji glyph counts, with 1e-9 millimetre
tolerance. All 16 offered formats also have deterministic-layout checks
through four quarter-turns. This establishes geometry agreement, not full
spectral-rendering pixel parity.

## Automated checks

`npm test` (`node scripts/test.cjs`): **26 passed, 0 failed, 0 skipped**.

- Reference SplitMix64 vectors, unsigned wrapping, DX encoding and parity.
- Original-Swift geometry cases, independent random streams and immutable,
  bounded settings.
- JPEG EXIF orientation, real JPEG/PNG/LZW TIFF import and export, sRGB
  profiles, transparency, dimensions and crop effects on output pixels.
- Batch snapshots, cancellation after the current frame, continuation after
  a failed frame, duplicate-name handling and concurrent-batch rejection.
- Screen-pixel crop panning, inverse scan rotation, boundary clamping,
  cursor-anchored zoom and animation-frame coalescing with final flush.
- Interactive photo placement matching export geometry across five formats
  and four rotations.
- Migration of existing preferences, Chinese/space-containing export paths,
  serialized concurrent recipe/path saves, restart restoration and recovery
  after a failed preference write.
- Installation inside the external workspace, a moved `/Applications` app
  retaining external data paths, and refusal to create internal fallback
  data when the linked external workspace is disconnected.

The default sandbox cannot access Metal. A separate required-native run,
`node scripts/test-native.cjs`, passed **6 image checks, 0 failures,
0 skips**, using the real Apple M1 GPU. Native-required runs fail rather
than silently using the SVG compatibility renderer.

## Native material and visual checks

`node scripts/check-native.cjs` compiled the original unmodified
`overscan.metal` at runtime and produced real Kodak Portra 400, Fuji Velvia
100 and 120 Kodak Gold 200 samples. Report:
`test-output/native/report.json`; images are in the same directory.

Visually inspected the resulting images and magnified edge detail. The
render uses original gate/perforation distance fields, punch variation,
edge roughness and 0.017 mm hole-edge softness, plus adapted original
hole-shoulder illumination. CoreText provides native font outlines with
physical-scale diffusion and per-mark exposure variation.

After priming, a backend preview took 18.67 ms and a cached preview 0.86 ms
in this sample run. These exclude IPC, display decoding and screen drawing;
they are not measured frame rates. Crop dragging changes cached SVG image
geometry locally and does not request a new material render for each event.

## Actual desktop interaction

Used the real desktop application in an isolated QA workspace and observed
screenshots and accessibility state after these interactions:

- Switched to “原图”: exactly one centered original photo was visible, with
  the framed SVG hidden. Rechecked after applying a crop.
- Opened “裁切与构图”: a separate page displayed a fixed crop frame, thirds
  guides and dimmed surroundings, without the film-border controls.
- Zoomed to 2× and dragged the photo underneath the fixed crop frame.
- Cancelled, reopened and confirmed the original committed framing returned.
- Zoomed and applied: returned to the main preview with the crop committed.
- Exported the current photo and observed “1 张照片已保存到 exports”.

The QA application's runtime data and exported photo remain inside
`.tmp/qa-workspace/`; the user's photo list was not modified by this test.

## Packaged application

The 0.3.0 application integration check,
`node scripts/check-output-directory.cjs`, launched the real desktop window
twice in an isolated workspace. Only the folder-picker return value and
Finder launch were substituted; the renderer, preload, IPC, preferences and
image exporter were real. Verified cancelled selection, persisted paths,
single and two-file batch export into two selected directories, refusal to
change destination during an active batch, correct current/last-export
folder actions, and restoration after an application restart. Both batch
outputs used `spektralab-metal`. Report and screenshot:
`test-output/output-directory/report.json` and `preview.png`.

Build: `node scripts/package.cjs darwin arm64`. The package contains its
own production dependencies and native material worker. macOS signing is
local ad-hoc signing; no Developer ID or notarization is used.

Checks: `codesign --verify --deep --strict`, ZIP integrity, bundled source
hashes, and `node scripts/verify-build.cjs darwin arm64`. The latter runs
the packaged binary with native rendering required, renders actual JPEG,
PNG and TIFF files and writes `test-output/packaged-verification/report.json`.
The report records the app version, bundled material engine, GPU and runtime
directories. All runtime paths, including the native worker's Foundation
home and caches, resolve inside this workspace.

DMG: `node scripts/dmg.cjs arm64` creates a compressed read-only UDZO image
with the signed app and a real `/Applications` folder link, as selected by
the user. The Finder `.DS_Store` selects icon view, a 720 × 440 window,
96-point icons and explicit left/right positions; a multi-resolution TIFF
provides the Retina installation background. The layout and destination
link are read back and asserted on the mounted image. Staging and build
dependencies stay inside the workspace; staging is removed afterwards.
`hdiutil verify` checks the resulting image. The personal installation
record keeps application data on the original external workspace after the
app is copied to `/Applications`. The installation verification report is
in `test-output/installation/`. `node scripts/measure-size.cjs arm64` records
the app's apparent bytes and filesystem allocation, compressed DMG size,
runtime-data size and runtime-framework breakdown in
`dist/Film-Edge-0.3.1-sizes.json`. Exported photos and development dependencies
are not part of the installed app size; filesystem allocation can vary by
destination disk.

## Limits

Output is 8-bit sRGB, including TIFF. No RAW decoding or spectral film/print
development is included. Background density, fine grain and leak colour
response remain approximations applied to an already developed photo.
Metal-unavailable hosts retain an SVG compatibility path with less detailed
edge material. Large libraries and long-running batches have not been
stress-tested. Source attribution is in `LICENSE` and `NOTICE.md`.
