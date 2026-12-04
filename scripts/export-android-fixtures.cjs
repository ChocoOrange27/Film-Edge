// Exports the deterministic desktop baseline that the Android port must reproduce.
// Reads the desktop sources without modifying them and writes a single JSON
// document to android/app/src/test/resources/desktop-parity-fixtures.json.
const fs = require('node:fs');
const path = require('node:path');
const { SplitMix64 } = require('../src/random.cjs');
const { settings: normalize, catalog } = require('../src/settings.cjs');
const { filmMaterial, imprintBlurMM, stripeExposure, PRINT_POWER, MARK_GAIN } = require('../src/film-material.cjs');
const { materialParams } = require('../src/material-params.cjs');
const { renderSvg, pictureRect } = require('../src/render.cjs');
const Crop = require('../app/crop.js');

const root = path.resolve(__dirname, '..');
const output = path.join(root, 'android/app/src/test/resources/desktop-parity-fixtures.json');

// The preview size the Android renderer is compared at; renderSvg derives
// renderWidth/renderHeight from it exactly as src/images.cjs preview() does.
const MAX_LONG = 1600;
const PARAMETER_COUNT = 313;

const SEEDS = [0, 1, 42, 2147483647];
const STREAMS = [[42, 2, 1], [42, 2, 2], [1, 3, 1], [2147483647, 3, 7]];

// Every core field the Android layout port has to reproduce, in the order the
// desktop layout builds them. A missing field fails the export instead of
// silently producing an incomplete baseline.
const LAYOUT_FIELDS = [
  'px', 'turn', 'filmW', 'gateAlong', 'gateAcross', 'gateS0', 'gateT0', 'gateR', 'gateFamily', 'topRecess',
  'perforated', 'holed', 'perf', 'perfPhase', 'perfDT', 'perfShape', 'perfRows', 'neighbourPrev', 'neighbourNext',
  'wobbleA', 'wobblePhase', 'penumbra', 'quads', 'roughAmp', 'roughPeriod', 'roughSeed',
  'canvas', 'out', 'sLo', 'sHi', 'tLo', 'tHi', 'cu', 'cv', 'cs', 'ct', 'scanRot', 'matrix', 'widthMM', 'heightMM',
  'fogAmp', 'fogWidth', 'fogSeed', 'fogPeriod', 'flareAmp', 'flareWidth',
  'perfSeed', 'wallTilt', 'wallGlow', 'wallScatter',
  'holes', 'dxNumber', 'dxCodes', 'edge', 'stripes', 'date',
];

const LANDSCAPE = { width: 6000, height: 4000 };
const PORTRAIT = { width: 4000, height: 6000 };
const SQUARE = { width: 4000, height: 4000 };

const DATE_FORMATS = ['135', '135_half', '120_645'];
const DATE_STYLES = ['lcd', 'dots', 'data'];
const DATE_PLACEMENTS = ['frame', 'between'];
const DATE_CORNERS = ['br', 'bl', 'tr', 'tl'];

function splitMix64Fixtures() {
  const seeds = SEEDS.map(seed => {
    // Each group starts from a fresh SplitMix64(seed) so every group is
    // independently reproducible from the seed alone.
    const next = new SplitMix64(seed);
    const uni = new SplitMix64(seed);
    const uniRange = new SplitMix64(seed);
    const normal = new SplitMix64(seed);
    return {
      seed,
      next: Array.from({ length: 8 }, () => next.next().toString()),
      uni: Array.from({ length: 6 }, () => uni.uni()),
      uniRange: Array.from({ length: 6 }, () => uniRange.uni(-1.5, 2.5)),
      normal: Array.from({ length: 6 }, () => normal.normal()),
    };
  });
  const streams = STREAMS.map(([seed, level, purpose]) => ({
    seed, level, purpose, value: SplitMix64.stream(seed, level, purpose).toString(),
  }));
  return {
    note: 'Unsigned 64-bit values are decimal strings. next, uni, uniRange and normal each draw from a fresh SplitMix64(seed).',
    seeds,
    streams,
  };
}

// `dxNumber` is only assigned by imprints() for perforated formats, so the
// desktop layout leaves it undefined everywhere else. It is recorded as null
// there; every other field must exist or the export fails.
const OPTIONAL_LAYOUT_FIELDS = new Set(['dxNumber']);

function layoutFixture(name, L) {
  const out = {};
  for (const key of LAYOUT_FIELDS) {
    const value = L[key];
    if (value === undefined && !OPTIONAL_LAYOUT_FIELDS.has(key)) {
      throw new Error(`${name}: layout.${key} is missing from the desktop layout`);
    }
    out[key] = value === undefined ? null : value;
  }
  // The three inputs the Android port branches on but cannot re-derive from a
  // field above: the catalogue ids and whether a cine table entry applies.
  out.format = L.fmt.id;
  out.formatGroup = L.fmt.group;
  out.stock = L.stock.id;
  out.cine = L.cine || null;
  return out;
}

function exportCase(definition) {
  const { name, input, image } = definition;
  const normalizedSettings = normalize(input);
  // renderSvg is the only exported entry that returns sceneFor(L, image); it
  // also yields the maxLong-scaled render size, so one call covers both.
  const rendered = renderSvg(input, image, { maxLong: MAX_LONG });
  const L = rendered.layout;
  const renderWidth = rendered.width, renderHeight = rendered.height;

  const colour = filmMaterial(L);
  const rect = pictureRect(L, image);
  // src/images.cjs placeScatterPhoto(), reproduced without pulling in sharp.
  const angle = L.turn * Math.PI / 2, c = Math.cos(angle), s = Math.sin(angle);
  const cx = L.gateAlong / 2, cy = L.gateT0 + L.gateAcross / 2;
  const scatterTransform = [
    c / rect.iw, -s / rect.iw, (-c * cx + s * cy - rect.ix) / rect.iw,
    s / rect.ih, c / rect.ih, (-s * cx - c * cy - rect.iy) / rect.ih,
  ];

  const params = materialParams(L, renderWidth, renderHeight, colour);
  if (params.length !== PARAMETER_COUNT) throw new Error(`${name}: expected ${PARAMETER_COUNT} parameters, got ${params.length}`);

  return {
    name,
    input,
    image: { width: image.width, height: image.height },
    renderWidth,
    renderHeight,
    normalizedSettings,
    layout: layoutFixture(name, L),
    material: {
      rebate: colour.rebate,
      ink: colour.ink,
      fog: colour.fog,
      wall: colour.wall,
      imprintBlurMM: imprintBlurMM(L),
      stripeExposures: L.stripes.map(mark => ({ color: mark.color, exposure: stripeExposure(colour.rebate, mark.color) })),
    },
    params,
    pictureRect: rect,
    scatterTransform,
    scene: rendered.scene,
  };
}

function cropCase(name, options = {}) {
  const {
    format = '135', stockId = 'kodak_portra_400', rotation = 0, image = LANDSCAPE,
    boxSettings = { zoom: 1.5, cropX: 0.25, cropY: -0.4 },
    panStart = { zoom: 2, cropX: 0, cropY: 0 }, panDelta = [60, -30],
    zoomStart = { zoom: 1.5, cropX: 0.15, cropY: -0.2 },
    zoomCenterValue = 2.2, zoomFocusValue = 1.8, focusOffset = [3.5, -2.25],
  } = options;
  const input = { format, stockId, rotation, cameraSeed: 42, frameSeed: 1 };
  const rendered = renderSvg(input, image, { maxLong: MAX_LONG });
  const L = rendered.layout, plan = rendered.scene;
  // The on-screen density the pan gesture is expressed in.
  const pixelsPerMM = rendered.width / L.widthMM;
  const point = [plan.photoCenter[0] + focusOffset[0], plan.photoCenter[1] + focusOffset[1]];
  return {
    name,
    format,
    rotation,
    image: { width: image.width, height: image.height },
    input,
    plan,
    pixelsPerMM,
    box: { settings: boxSettings, expected: Crop.box(plan, boxSettings) },
    pan: {
      start: panStart, dx: panDelta[0], dy: panDelta[1], pixelsPerMM,
      expected: Crop.pan(plan, panStart, panDelta[0], panDelta[1], pixelsPerMM),
    },
    zoomCenter: { settings: zoomStart, value: zoomCenterValue, expected: Crop.zoom(plan, zoomStart, zoomCenterValue) },
    zoomFocus: {
      settings: zoomStart, value: zoomFocusValue, point,
      expected: Crop.zoom(plan, zoomStart, zoomFocusValue, point),
    },
    retained: { settings: boxSettings, expected: Crop.retained(plan, boxSettings) },
  };
}

function caseDefinitions() {
  const cases = [
    // Every format, each with the k135 / k120 imprint style it exercises.
    { name: '135-kodak-portra-400', input: { format: '135', stockId: 'kodak_portra_400' }, image: LANDSCAPE },
    { name: '135-half-kodak-portra-400-filed-rot1', input: { format: '135_half', stockId: 'kodak_portra_400', view: 'filed', rotation: 1 }, image: LANDSCAPE },
    { name: '135-xpan-kodak-ektar-100-landscape-rot2', input: { format: '135_xpan', stockId: 'kodak_ektar_100', orientation: 'landscape', rotation: 2 }, image: LANDSCAPE },
    { name: '135-sprocket-kodak-gold-200-portrait-rot3-transparent', input: { format: '135_sprocket', stockId: 'kodak_gold_200', orientation: 'portrait', rotation: 3, holes: 'transparent' }, image: PORTRAIT },
    { name: '120-645-fujifilm-velvia-100-eared', input: { format: '120_645', stockId: 'fujifilm_velvia_100', gate: 'eared' }, image: LANDSCAPE },
    { name: '120-645-kodak-portra-400-rounded', input: { format: '120_645', stockId: 'kodak_portra_400', gate: 'rounded' }, image: LANDSCAPE },
    { name: '120-6x6-kodak-tmax-100-kicked-black', input: { format: '120_6x6', stockId: 'kodak_tmax_100', gate: 'kicked', holes: 'black' }, image: LANDSCAPE },
    { name: '120-6x6-kodak-tri-x-400-filed', input: { format: '120_6x6', stockId: 'kodak_tri_x_400', view: 'filed' }, image: LANDSCAPE },
    { name: '120-6x7-kodak-gold-200-square', input: { format: '120_6x7', stockId: 'kodak_gold_200', gate: 'square' }, image: LANDSCAPE },
    { name: '120-6x8-kodak-portra-400-shouldered', input: { format: '120_6x8', stockId: 'kodak_portra_400', gate: 'shouldered' }, image: LANDSCAPE },
    { name: '120-6x9-kodak-ultramax-400', input: { format: '120_6x9', stockId: 'kodak_ultramax_400' }, image: LANDSCAPE },
    { name: '120-6x12-kodak-ektar-100', input: { format: '120_6x12', stockId: 'kodak_ektar_100' }, image: LANDSCAPE },
    { name: '120-6x17-kodak-portra-160', input: { format: '120_6x17', stockId: 'kodak_portra_160' }, image: LANDSCAPE },
    { name: '120-6x7-kodak-portra-800-shouldered-forced', input: { format: '120_6x7', stockId: 'kodak_portra_800', gate: 'shouldered' }, image: LANDSCAPE },
    // Perforation modes.
    { name: '120-6x6-perforation-none', input: { format: '120_6x6', stockId: 'kodak_portra_400', perforation: 'none' }, image: LANDSCAPE },
    { name: '120-6x6-perforation-ks65', input: { format: '120_6x6', stockId: 'kodak_portra_400', perforation: 'ks65' }, image: LANDSCAPE },
    // Stock-specific calibration.
    { name: 'cinestill-800t-135', input: { format: '135', stockId: 'cinestill_800t' }, image: LANDSCAPE },
    { name: 'cinestill-800t-120', input: { format: '120_6x6', stockId: 'cinestill_800t' }, image: LANDSCAPE },
    { name: 'fujifilm-c200-135-light-numbers', input: { format: '135', stockId: 'fujifilm_c200' }, image: LANDSCAPE },
    { name: 'kodak-portra-400nc-135-name-blocks', input: { format: '135', stockId: 'kodak_portra_400nc' }, image: LANDSCAPE },
    { name: 'fujifilm-provia-100f-135-rdp-iii', input: { format: '135', stockId: 'fujifilm_provia_100f' }, image: LANDSCAPE },
    { name: 'fujifilm-neopan-acros-100-ii-135-acros-ii', input: { format: '135', stockId: 'fujifilm_neopan_acros_100_ii' }, image: LANDSCAPE },
    { name: 'fujifilm-pro-400h-135-stripes', input: { format: '135', stockId: 'fujifilm_pro_400h' }, image: LANDSCAPE },
    { name: 'fujifilm-pro-400h-120-code', input: { format: '120_6x6', stockId: 'fujifilm_pro_400h' }, image: LANDSCAPE },
    // Ilford's marks are drawn rotated 180 degrees in the film plane.
    { name: 'ilford-hp5-plus-400-135-rotated-marks', input: { format: '135', stockId: 'ilford_hp5_plus_400' }, image: LANDSCAPE },
    { name: 'kodak-vision3-500t-135-cine', input: { format: '135', stockId: 'kodak_vision3_500t' }, image: LANDSCAPE },
    { name: 'kodak-vision3-500t-120-auto-ks65', input: { format: '120_6x6', stockId: 'kodak_vision3_500t' }, image: LANDSCAPE },
    // Cine formats.
    { name: 'cine-8-super', input: { format: '8_super', stockId: 'kodak_vision3_50d' }, image: LANDSCAPE },
    { name: 'cine-16-super', input: { format: '16_super', stockId: 'kodak_vision3_200t' }, image: LANDSCAPE },
    { name: 'cine-35-4perf', input: { format: '35_4perf', stockId: 'kodak_vision3_250d' }, image: LANDSCAPE },
    { name: 'cine-65-5perf', input: { format: '65_5perf', stockId: 'kodak_vision3_500t' }, image: LANDSCAPE },
    { name: 'cine-65-15perf', input: { format: '65_15perf', stockId: 'kodak_vision3_500t' }, image: LANDSCAPE },
    // Edge text, leaks, fog and crop.
    { name: '135-custom-edge-text', input: { format: '135', stockId: 'kodak_portra_400', edgeText: 'my roll 42' }, image: LANDSCAPE },
    { name: '135-show-text-false', input: { format: '135', stockId: 'kodak_portra_400', showText: false }, image: LANDSCAPE },
    { name: '135-leaks-fog-zero', input: { format: '135', stockId: 'kodak_portra_400', leaks: 2.5, fog: 0 }, image: LANDSCAPE },
    { name: '135-crop-zoom-pan', input: { format: '135', stockId: 'kodak_portra_400', cropX: 0.4, cropY: -0.6, zoom: 1.8 }, image: LANDSCAPE },
  ];
  // The full date-back cross product, including the combinations the desktop
  // deliberately ignores (data always draws between frames, 120_645 always
  // draws under the gate), so the port can prove it ignores them too.
  for (const format of DATE_FORMATS) {
    for (const dateStyle of DATE_STYLES) {
      for (const datePlacement of DATE_PLACEMENTS) {
        for (const dateCorner of DATE_CORNERS) {
          cases.push({
            name: `date-${format}-${dateStyle}-${datePlacement}-${dateCorner}`,
            input: {
              format, stockId: 'kodak_portra_400', dateEnabled: true,
              dateStyle, datePlacement, dateCorner,
            },
            image: LANDSCAPE,
          });
        }
      }
    }
  }
  return cases;
}

function cropDefinitions() {
  const cases = [];
  for (const image of [LANDSCAPE, PORTRAIT]) {
    for (const rotation of [0, 1, 2, 3]) {
      cases.push(cropCase(`crop-135-rot${rotation}-${image.width >= image.height ? 'landscape' : 'portrait'}`, { rotation, image }));
    }
  }
  // A square gate over a square photo leaves no pan range at zoom 1.
  cases.push(cropCase('crop-120-6x6-square-no-pan-range', {
    format: '120_6x6', image: SQUARE,
    boxSettings: { zoom: 1, cropX: 0, cropY: 0 },
    panStart: { zoom: 1, cropX: 0, cropY: 0 },
  }));
  // Zoom values outside the 1..3 range clamp; a huge pan clamps to the edges.
  cases.push(cropCase('crop-135-zoom-clamp-high', { zoomCenterValue: 5, zoomFocusValue: 4.5 }));
  cases.push(cropCase('crop-135-zoom-clamp-low', { zoomCenterValue: 0.2, zoomFocusValue: 0.4 }));
  cases.push(cropCase('crop-135-pan-clamp', { panDelta: [1e7, -1e7] }));
  return cases;
}

// Fails the export when a required axis is no longer covered, so a shrinking
// baseline cannot pass review unnoticed.
function verifyCoverage(cases, cropCases) {
  const problems = [];
  const require = (label, values, expected) => {
    const missing = expected.filter(value => !values.has(value));
    if (missing.length) problems.push(`${label} missing: ${missing.join(', ')}`);
  };
  require('format', new Set(cases.map(c => c.layout.format)), catalog.formats.map(f => f.id));
  require('gateFamily', new Set(cases.map(c => c.layout.gateFamily)), ['square', 'rounded', 'eared', 'kicked', 'shouldered']);
  require('view', new Set(cases.map(c => c.normalizedSettings.view)), ['strip', 'filed']);
  require('holes', new Set(cases.map(c => c.normalizedSettings.holes)), ['white', 'black', 'transparent']);
  require('rotation', new Set(cases.map(c => c.normalizedSettings.rotation)), [0, 1, 2, 3]);
  require('orientation', new Set(cases.map(c => c.normalizedSettings.orientation)), ['auto', 'landscape', 'portrait']);
  require('perforation', new Set(cases.map(c => c.normalizedSettings.perforation)), ['auto', 'none', 'ks65']);
  require('dateStyle', new Set(cases.map(c => c.normalizedSettings.dateStyle)), DATE_STYLES);
  require('datePlacement', new Set(cases.map(c => c.normalizedSettings.datePlacement)), DATE_PLACEMENTS);
  require('dateCorner', new Set(cases.map(c => c.normalizedSettings.dateCorner)), DATE_CORNERS);
  require('date format', new Set(cases.filter(c => c.normalizedSettings.dateEnabled).map(c => c.layout.format)), DATE_FORMATS);
  require('crop rotation', new Set(cropCases.map(c => c.rotation)), [0, 1, 2, 3]);
  require('crop image shape', new Set(cropCases.map(c => c.image.width >= c.image.height ? 'landscape' : 'portrait')), ['landscape', 'portrait']);

  const names = new Set(cases.map(c => c.name));
  for (const required of [
    'cinestill-800t-135', 'cinestill-800t-120', 'fujifilm-c200-135-light-numbers',
    'kodak-portra-400nc-135-name-blocks', 'fujifilm-provia-100f-135-rdp-iii',
    'fujifilm-neopan-acros-100-ii-135-acros-ii', 'fujifilm-pro-400h-135-stripes',
    'fujifilm-pro-400h-120-code', 'ilford-hp5-plus-400-135-rotated-marks',
    'kodak-vision3-500t-135-cine', 'kodak-vision3-500t-120-auto-ks65',
    'cine-8-super', 'cine-16-super', 'cine-35-4perf', 'cine-65-5perf', 'cine-65-15perf',
    '135-custom-edge-text', '135-show-text-false', '135-leaks-fog-zero', '135-crop-zoom-pan',
  ]) if (!names.has(required)) problems.push(`case missing: ${required}`);

  if (cases.length < 22) problems.push(`only ${cases.length} cases, at least 22 are required`);
  if (problems.length) throw new Error(`coverage regression:\n  ${problems.join('\n  ')}`);
}

// JSON.stringify turns a non-finite number into null, which would silently
// become an unverifiable baseline entry.
function assertFinite(value, where) {
  if (typeof value === 'number') {
    if (!Number.isFinite(value)) throw new Error(`${where} is not finite (${value})`);
  } else if (Array.isArray(value)) {
    value.forEach((item, index) => assertFinite(item, `${where}[${index}]`));
  } else if (value && typeof value === 'object') {
    for (const [key, item] of Object.entries(value)) assertFinite(item, `${where}.${key}`);
  }
}

function main() {
  const cases = caseDefinitions().map(exportCase);
  const cropCases = cropDefinitions();
  verifyCoverage(cases, cropCases);

  const document = {
    meta: {
      generator: 'scripts/export-android-fixtures.cjs',
      maxLong: MAX_LONG,
      parameterCount: PARAMETER_COUNT,
      constants: { printPower: PRINT_POWER, markGain: MARK_GAIN },
      upstream: { source: catalog.source, revision: catalog.revision, license: catalog.license },
    },
    splitMix64: splitMix64Fixtures(),
    cases,
    cropCases,
  };
  assertFinite(document, 'fixtures');

  fs.mkdirSync(path.dirname(output), { recursive: true });
  const json = JSON.stringify(document) + '\n';
  fs.writeFileSync(output, json);

  const marks = cases.reduce((total, item) => total + item.layout.edge.length + item.layout.stripes.length + item.layout.date.length, 0);
  console.log(`Wrote ${path.relative(root, output)}`);
  console.log(`  cases       ${cases.length}`);
  console.log(`  cropCases   ${cropCases.length}`);
  console.log(`  marks       ${marks}`);
  console.log(`  size        ${(Buffer.byteLength(json) / 1024 / 1024).toFixed(2)} MiB (${Buffer.byteLength(json)} bytes)`);
}

main();
