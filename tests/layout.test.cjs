const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const path=require('node:path');
const {layout}=require('../src/layout.cjs');
const {catalog,settings}=require('../src/settings.cjs');
const {SplitMix64}=require('../src/random.cjs');
const {dxBits,dxTracks}=require('../src/glyphs.cjs');
function near(a,b,context){assert.ok(Math.abs(a-b)<1e-9,`${context}: ${a} != ${b}`);}
test('SplitMix64 matches the reference vectors (unsigned 64-bit wrapping)',()=>{
  const r=new SplitMix64(0);assert.equal(r.next(),0xe220a8397b1dcdafn);assert.equal(r.next(),0x6e789e6aa1b965f4n);assert.equal(r.next(),0x06c45d188009454fn);
});
test('DX code encodes film, frame, half-frame and parity; clock is 31 modules',()=>{
  const bits=dxBits(1277,38,true);assert.equal(parseInt(bits.slice(1,8).join(''),2),1277>>4);assert.equal(parseInt(bits.slice(9,13).join(''),2),1277&15);assert.equal(parseInt(bits.slice(13,19).join(''),2),38);assert.equal(bits[19],1);assert.equal(bits.slice(0,22).reduce((a,b)=>a+b,0)%2,0);
  const tracks=dxTracks(bits);assert.equal(tracks.clock.length,31);assert.equal(tracks.data.length,31);assert.deepEqual(tracks.data.slice(5,28),bits);
});
test('ported layout agrees with the original Swift across 66 format/seed/view cases',()=>{
  const file=path.join(__dirname,'fixtures/upstream-layout.json');assert.ok(fs.existsSync(file),'Run python3 scripts/upstream-oracle.py once to generate golden fixtures.');
  const cases=JSON.parse(fs.readFileSync(file));assert.equal(cases.length,66);
  for(const row of cases){
    const L=layout({...row,stockId:'fujifilm_velvia_100',edgeText:'RVP100',frameNumber:8},row.image),ctx=`${row.format}/${row.cameraSeed}/${row.view}`;
    assert.deepEqual([L.canvas.width,L.canvas.height],row.canvas,ctx+' canvas');
    assert.deepEqual([L.out.width,L.out.height],row.out,ctx+' output');
    for(const k of ['px','filmW','gateT0','gateAlong','gateAcross','perfPhase','scanRot'])near(L[k],row[k],ctx+' '+k);
    L.gateR.forEach((v,i)=>near(v,row.gateR[i],ctx+' radius'));L.matrix.forEach((v,i)=>near(v,row.matrix[i],ctx+' matrix'));
    assert.equal(L.holes.length,row.holes.length,ctx+' hole count');L.holes.forEach((h,i)=>[h.s,h.t,h.w,h.h].forEach((v,j)=>near(v,row.holes[i][j],ctx+' hole')));
    assert.equal(L.edge.length,row.edgeCount,ctx+' original glyph count');
  }
});
test('all offered formats remain deterministic and rotate without reflections',()=>{
  for(const fmt of catalog.formats)for(const rotation of [0,1,2,3]) {
    const s={format:fmt.id,rotation,cameraSeed:345,frameSeed:876,dateEnabled:true},image={width:6000,height:4000};
    const a=layout(s,image),b=layout(s,image);assert.deepEqual(a,b,fmt.id+' deterministic');assert.ok(a.out.width>0&&a.out.height>0);
    near(a.matrix[0]*a.matrix[3]-a.matrix[1]*a.matrix[2],1,fmt.id+' determinant');
    if(fmt.group==='cine'){assert.ok(a.holed);assert.equal(a.edge.length,0);assert.equal(a.date.length,0);}
  }
});
test('independent camera and frame streams preserve the camera gate when advancing film',()=>{
  const a=layout({cameraSeed:42,frameSeed:1}),b=layout({cameraSeed:42,frameSeed:230});
  assert.deepEqual(a.gateR,b.gateR);assert.notEqual(a.perfPhase,b.perfPhase);
  assert.notEqual(a.scanRot,b.scanRot);
});
test('input settings are validated, bounded and never mutated',()=>{
  const input={format:'bad',cameraSeed:Infinity,frameNumber:10000,zoom:0,edgeText:'<script>你好</script>',exportSuffix:'../../photo:bad'};
  const original=structuredClone(input);const s=settings(input);assert.deepEqual(input,original);assert.equal(s.format,'135');assert.equal(s.frameNumber,99);assert.equal(s.zoom,1);assert.ok(!s.exportSuffix.includes('/'));assert.ok(!s.exportSuffix.includes(':'));
});
