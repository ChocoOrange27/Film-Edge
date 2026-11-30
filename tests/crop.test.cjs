const test=require('node:test');
const assert=require('node:assert/strict');
const Crop=require('../app/crop.js');
const plan={sourceWidth:6000,sourceHeight:4000,gateWidth:36,gateHeight:24,widthMM:38,heightMM:35,photoLinear:[1,0,0,1],photoCenter:[19,17.5]};
test('crop panning follows screen pixels without the previous fixed sensitivity multiplier',()=>{
  const start={zoom:2,cropX:0,cropY:0},b=Crop.box(plan,start),p=Crop.pan(plan,start,60,-30,10),after=Crop.box(plan,{...start,...p});
  assert.ok(Math.abs(after.x-b.x-6)<1e-10);assert.ok(Math.abs(after.y-b.y+3)<1e-10);
});
test('crop panning respects scan rotation and prevents blank edges',()=>{
  const rotated={...plan,photoLinear:[0,1,-1,0]},start={zoom:2,cropX:0,cropY:0};
  const p=Crop.pan(rotated,start,10000,-10000,10);assert.ok(p.cropX>=-1&&p.cropX<=1&&p.cropY>=-1&&p.cropY<=1);
  const b=Crop.box(rotated,{...start,...p});assert.ok(b.x<=-plan.gateWidth/2&&b.x+b.width>=plan.gateWidth/2);assert.ok(b.y<=-plan.gateHeight/2&&b.y+b.height>=plan.gateHeight/2);
});
test('zoom preserves the photo point under the cursor',()=>{
  const start={zoom:1.5,cropX:.15,cropY:-.2},point=[22,19],before=Crop.box(plan,start),afterSettings=Crop.zoom(plan,start,2,point),after=Crop.box(plan,afterSettings),local=[point[0]-19,point[1]-17.5];
  assert.ok(Math.abs((local[0]-before.x)/before.width-(local[0]-after.x)/after.width)<1e-10);assert.ok(Math.abs((local[1]-before.y)/before.height-(local[1]-after.y)/after.height)<1e-10);
});
test('continuous pointer input is drawn once each frame, including the final pointer sample',()=>{
  let next=0;const scheduled=new Map(),drawn=[];
  const c=Crop.frameCoalescer(v=>drawn.push(v),fn=>{scheduled.set(++next,fn);return next;},id=>scheduled.delete(id));
  for(let i=0;i<200;i++)c.push(i);assert.equal(scheduled.size,1);const fn=scheduled.values().next().value;scheduled.clear();fn();assert.deepEqual(drawn,[199]);
  c.push(200);c.push(201);c.flush();assert.deepEqual(drawn,[199,201]);assert.equal(scheduled.size,0);
  c.push(300);c.cancel();assert.equal(scheduled.size,0);assert.deepEqual(drawn,[199,201]);
});
test('interactive crop positions agree with export photo placement across film orientations',()=>{
  const {renderSvg}=require('../src/render.cjs');
  for(const format of ['135','135_half','120_645','120_6x6','8_super'])for(const rotation of [0,1,2,3]){
    const image={width:4000,height:6000},settings={format,rotation,zoom:1,cropX:0,cropY:0};
    const first=renderSvg(settings,image,{imageUri:'data:image/png;base64,AA=='});
    Object.assign(settings,Crop.zoom(first.scene,settings,1.7));Object.assign(settings,Crop.pan(first.scene,settings,30,-20,20));
    const expected=Crop.box(first.scene,settings),exported=renderSvg(settings,image,{imageUri:'data:image/png;base64,AA=='}),m=exported.svg.match(/<image data-fe-photo="true"[^>]* x="([^"]+)" y="([^"]+)" width="([^"]+)" height="([^"]+)"/);
    assert.ok(m,format+' exported photo missing');['x','y','width','height'].forEach((key,i)=>assert.ok(Math.abs(Number(m[i+1])-expected[key])<1e-5,`${format}/${rotation}/${key}`));
  }
});
