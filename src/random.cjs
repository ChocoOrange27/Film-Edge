// SplitMix64, ported from SpektraLab FilmGeometry.swift (GPL-3.0-or-later).
// BigInt preserves the upstream UInt64 sequence on every supported platform.
const MASK = (1n << 64n) - 1n;
class SplitMix64 {
  constructor(seed) { this.s = BigInt(seed) & MASK; }
  next() {
    this.s = (this.s + 0x9E3779B97F4A7C15n) & MASK;
    let z = this.s;
    z = ((z ^ (z >> 30n)) * 0xBF58476D1CE4E5B9n) & MASK;
    z = ((z ^ (z >> 27n)) * 0x94D049BB133111EBn) & MASK;
    return (z ^ (z >> 31n)) & MASK;
  }
  uni(a = 0, b = 1) { return a + (b - a) * Number(this.next() >> 11n) / 9007199254740992; }
  normal() { return Math.sqrt(-2 * Math.log(Math.max(this.uni(), 1e-12))) * Math.cos(2 * Math.PI * this.uni()); }
  static stream(seed, level, purpose) {
    return ((BigInt(seed) * 0x9E3779B97F4A7C15n) ^ (BigInt(level) << 40n) ^ (BigInt(purpose) << 20n) ^ 0xD1B54A32D192ED03n) & MASK;
  }
}
module.exports = { SplitMix64 };
