const test = require('node:test');
const assert = require('node:assert/strict');
const { layout } = require('../src/layout.cjs');
const { renderSvg } = require('../src/render.cjs');
const { textPath, textWidth } = require('../src/type.cjs');
const { cssRgb, develop, filmMaterial } = require('../src/film-material.cjs');

const portrait = { width: 4000, height: 6000 };
const options = { format: '120_6x9', frameSeed: 23, view: 'strip' };

test('an SVG coordinate close to an integer keeps the final Portra zero intact', () => {
  const path = textPath({
    text: '0', s: 0.14153005643382344, t: 1.6, sizeMM: 1.13 / .714,
    hscale: 1.05, trackingMM: .08, weight: 'medium', scaleAdvances: true
  });
  assert.match(path, /^M-?\d+\.\d{5} /);
  assert.doesNotMatch(path, /NaN|Infinity/);
  assert.equal(path.match(/M/g).length, 2, 'keep the outer contour and the counter');

  const { svg } = renderSvg({ ...options, stockId: 'kodak_portra_400' }, portrait, { maxLong: 944 });
  assert.doesNotMatch(svg, /NaN|Infinity/);
});

test('the 120 CineStill name and speed sit between frame numbers on the same side', () => {
  const { edge } = layout({ ...options, stockId: 'cinestill_800t' }, portrait);
  const nameIndex = edge.findIndex(m => m.text === 'CINESTILL');
  assert.ok(nameIndex > 0);
  const [before, maker, speed, after] = edge.slice(nameIndex - 1, nameIndex + 3);
  assert.match(before.text, /^\d+$/);
  assert.match(after.text, /^\d+$/);
  assert.equal(speed.text, '800T');
  assert.equal(speed.t, maker.t);
  assert.equal(maker.weight, 'bold');
  assert.equal(speed.weight, 'bold');
  assert.equal(maker.hscale, 1.3);
  assert.ok(Math.abs(speed.s - maker.s - textWidth(maker.text, maker) - 2.5) < 1e-9);
  assert.ok(edge.every(m => m.text !== '4727' && m.text !== '4789'));
});

test('the CineStill 120 print target uses the sampled pink-white colour', () => {
  const { rebate, ink } = filmMaterial(layout({ ...options, stockId: 'cinestill_800t' }, portrait));
  assert.equal(cssRgb(develop(rebate, ink)), 'rgb(200 187 201)');
});
