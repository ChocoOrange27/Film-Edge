# Film Edge — attribution and modification notice

Film Edge is an independent desktop application derived from the film-edge
components of **SpektraLab** by JamesQiu2005 and contributors:
https://github.com/JamesQiu2005/SpektraLab

Upstream revision: `f61769b6779632497cb9c457945326c8de45436e`.
Original application and engine: GPL-3.0-or-later. Film Edge and its derived
layout, glyph and stock data use the same licence; see `LICENSE`.

Changes made on 2026-11-16:

- Extracted the film-edge format, stock, edge-word and dot-glyph tables.
- Ported SplitMix64, gate layout and shapes, perforations, DX encoding, edge
  imprint placement and date-back geometry from Swift/C++ to JavaScript.
- Added a shared SVG compositor and a local desktop interface, initially
  delivered on macOS with a cross-platform structure,
  photo import, crop positioning, recipes and sequential batch export.
- Replaced system Helvetica with bundled Arimo outline paths for consistent
  cross-platform output. Arimo is under the SIL Open Font License 1.1; see
  `assets/fonts/OFL.txt`.
- Applied a lightweight border texture and optional light leak to already
  developed photos. The original spectral film/print engine is not included.
  Film Edge does not reproduce its negative-exposure/grain/halation process.

Changes made on 2026-11-17 (0.2.0):

- Added an independent crop page with uncommitted draft state, apply/cancel,
  thirds guides, cursor-anchored zoom and animation-frame panning. Photo
  motion reuses the already-decoded image and material layers.
- Fixed original-photo comparison visibility after the preview moved from
  an HTML image to an inline SVG element.
- Added a native macOS worker that compiles the unmodified upstream
  `engine/src/shaders/overscan.metal` and calls `gate_sdf`, `penumbra`,
  `perf_sdf` and `film_alpha` from an additional compositor kernel. It uses
  the upstream roughness, punch tolerance and 17-micrometre hole-edge model.
- Ported the remaining layout material parameters and imprint-gain draws;
  adapted the upstream hole-shoulder illumination for the photo compositor.
- Added original-style CoreText glyph drawing and physical-scale ink/date
  diffusion. Platform fonts are resolved by the OS and are not redistributed.
- Background density, fine grain and final colour response remain a separate
  approximation; the spectral film/print development engine is still omitted.

Changes made on 2026-11-17 (0.3.0):

- Added a native folder picker for export destinations, persistent across
  restarts and recipe saves. Single and batch exports share the selected
  destination; a running batch keeps its original destination.
- Added serialized atomic preference writes, existing-preference migration,
  and destination-aware folder actions and export messages.
- Added a read-only DMG distribution and separate application/archive/data
  disk-usage measurements. Build and staging files stay in the workspace.

Changes made on 2026-11-17 (0.3.1):

- Rebuilt the DMG as a Finder icon-view installer with a Retina background,
  fixed app/folder positions and a real `/Applications` destination link.
- Added a personal-use workspace install record so a drag-installed app
  retains external-workspace data paths and existing preferences.
- Added explicit missing-workspace handling and moved-installation checks.
- DMG build-only tooling uses ds_store and mac_alias in the workspace cache;
  these Python libraries are not required by the installed application.

Changes made on 2026-11-29 (0.3.2):

- Export now composites locally staged PNG layers by relative filename to
  support full-resolution images within the existing pixel limit.
- Added a shared print response calibrated from the original developed rebate
  and measured edge-print hues. The Metal compositor develops edge fog and
  ink together and uses the upstream highlight tint at the edge of a hole.
- This release runs directly from the external workspace.

Changes made on 2026-11-30 (0.3.3):

- Added a Windows x64 worker using the original Vulkan compute backend, film
  geometry helpers, and off-Apple imprint rasteriser from SpektraLab revision
  `e6fdcdb79c9b1e114e38f2ab12a505152d6e632f`. Files and upstream licences are
  pinned in `third_party/SpektraLab-Windows/UPSTREAM.json` and the adjacent
  directories.
- The build registers a Film Edge kernel in a generated copy of the Vulkan
  backend. It compiles the original shader helpers and extracts the unmodified
  portions for hole light, gate flare, edge fog and imprint diffusion.
- The worker streams PNG layers through Windows Imaging Component. Film Edge
  supplies the existing layout, samples the developed photo for gate flare,
  and composites the layers with the existing sRGB photo.
- Fixed invalid coordinates in SVG glyph paths and selected the Film Edge page's
  Kodak-style 120 layout for CineStill. Calibrated the CineStill 120 print and
  rebate colours using Vision 2383 references.
- Windows font assets are unmodified Nimbus Sans and Nimbus Mono PS, distributed
  under AGPL-3.0 with its font exception. See `assets/fonts/spektra/LICENSE`
  and `assets/fonts/spektra/COPYING`. [Artifex URW Base35 sources](https://github.com/ArtifexSoftware/urw-base35-fonts/tree/3c0ba3b5687632dfc66526544a4e811fe0ec0cd9).

Changes made on 2026-11-30 (0.3.4):

- Added a Windows Vulkan export mode that composites oriented sRGB source pixels
  with the existing film, gate, and imprint shader in one pass. Sharp encodes the
  resulting frame using the existing JPEG, PNG, and TIFF settings.
- Added bounded parallel batch exports on Windows, ordered output reservations,
  and cancellation that drains exports already in progress.
- Added a standalone macOS distribution that stores its data in the user's
  Application Support directory and can be installed from a DMG.

Selected unmodified upstream files are in `third_party/SpektraLab/`, with
their original comments and notice. `scripts/extract-upstream.py` produces
`src/upstream-data.json` directly from them.

The bundled demo and README illustrations use `DSC_2390.jpg` (streetlight and
moon), supplied for Film Edge. Earlier builds used the SpektraLab sample
`app/SpektraLab/SampleSources/overscan/plain_street.jpg` at the revision above.

SpektraLab's spectral profiles and print LUTs are not used or bundled.
SpektraLab's name and icon are not used as the application's identity.
Film and manufacturer names describe the simulated edge markings and remain
the property of their owners. Film Edge is not an official SpektraLab build.

Electron, sharp/libvips and opentype.js keep their respective licences in
their installed distribution directories. Chromium notices are included by
the Electron packaging tools.
