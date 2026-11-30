const fs=require('node:fs');
const path=require('node:path');
const {layout}=require('./layout.cjs');
const {textPath}=require('./type.cjs');
const {cssRgb,filmMaterial,MARK_GAIN,stripeExposure,develop,imprintBlurMM}=require('./film-material.cjs');
const n=v=>Number(v.toFixed(6));
const esc=s=>String(s).replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&apos;'}[c]));
const poly=points=>points.reduce((s,v,i)=>s+(i%2?' ':i?' L':'M')+n(v), '')+' Z';
function mark(m) {
  if(m.type==='poly')return `<path d="${poly(m.points)}"/>`;
  if(m.type==='circle')return `<circle cx="${n(m.s)}" cy="${n(m.t)}" r="${n(m.r)}"/>`;
  return `<path d="${textPath(m)}"/>`;
}
function gatePath(L) {
  const x=0,y=L.gateT0,w=L.gateAlong,h=L.gateAcross,r=L.gateR.map(v=>Math.min(v,w/2,h/2));
  return `M${n(x+r[0])} ${n(y)} H${n(x+w-r[1])} A${n(r[1])} ${n(r[1])} 0 0 1 ${n(x+w)} ${n(y+r[1])} V${n(y+h-r[2])} A${n(r[2])} ${n(r[2])} 0 0 1 ${n(x+w-r[2])} ${n(y+h)} H${n(x+r[3])} A${n(r[3])} ${n(r[3])} 0 0 1 ${n(x)} ${n(y+h-r[3])} V${n(y+r[0])} A${n(r[0])} ${n(r[0])} 0 0 1 ${n(x+r[0])} ${n(y)} Z`;
}
function quad(q) {
  const fill=q.sign>0?'white':'black';
  if(q.sign<-1.5)return `<ellipse cx="${n(q.points[0])}" cy="${n(q.points[1])}" rx="${n(q.points[2])}" ry="${n(q.points[3])}" fill="${fill}"/>`;
  return `<path d="${poly(q.points)}" fill="${fill}" stroke="${fill}" stroke-width="${n(2*q.round)}" stroke-linejoin="round"/>`;
}
function hole(L,h) {
  if(L.perfShape===1) {
    const cy=h.t+h.h/2,cx=h.s+h.w/2,r=h.h/2,dx=h.w/2,dy=Math.sqrt(Math.max(0,r*r-dx*dx));
    return `<path d="M${n(h.s)} ${n(cy-dy)} A${n(r)} ${n(r)} 0 0 1 ${n(h.s+h.w)} ${n(cy-dy)} V${n(cy+dy)} A${n(r)} ${n(r)} 0 0 1 ${n(h.s)} ${n(cy+dy)} Z"/>`;
  }
  return `<rect x="${n(h.s)}" y="${n(h.t)}" width="${n(h.w)}" height="${n(h.h)}" rx="${n(Math.min(L.perf.radius,h.w/2,h.h/2))}"/>`;
}
let grain;
function grainUri(){if(grain===undefined){const p=path.join(__dirname,'../assets/grain.png');grain=fs.existsSync(p)?`data:image/png;base64,${fs.readFileSync(p).toString('base64')}`:'';}return grain;}
function sceneFor(L,image){
  const a=L.matrix,q=-L.turn*Math.PI/2,c=Math.cos(q),s=Math.sin(q),cx=L.gateAlong/2,cy=L.gateT0+L.gateAcross/2;
  return{sourceWidth:image.width,sourceHeight:image.height,gateWidth:L.turn%2?L.gateAcross:L.gateAlong,gateHeight:L.turn%2?L.gateAlong:L.gateAcross,widthMM:L.widthMM,heightMM:L.heightMM,nativeWidth:L.out.width,nativeHeight:L.out.height,photoLinear:[a[0]*c+a[2]*s,a[1]*c+a[3]*s,-a[0]*s+a[2]*c,-a[1]*s+a[3]*c],photoCenter:[a[0]*cx+a[2]*cy+a[4],a[1]*cx+a[3]*cy+a[5]]};
}
function pictureRect(L,image){
  const o=L.request,uprightW=L.turn%2?L.gateAcross:L.gateAlong,uprightH=L.turn%2?L.gateAlong:L.gateAcross;
  const cover=Math.max(uprightW/image.width,uprightH/image.height)*o.zoom,iw=image.width*cover,ih=image.height*cover;
  const ix=-iw/2+o.cropX*Math.max(0,iw-uprightW)/2,iy=-ih/2+o.cropY*Math.max(0,ih-uprightH)/2;
  return {uprightW,uprightH,ix,iy,iw,ih};
}
function physicalSvg(L,picture,width,height,materials){
  const image=key=>materials[key]?`<image href="${esc(materials[key])}" width="${n(L.widthMM)}" height="${n(L.heightMM)}" preserveAspectRatio="none"/>`:'',matrix=`matrix(${L.matrix.map(n).join(' ')})`;
  const frame=`<g mask="url(#gate)"><g transform="${matrix}">${picture}</g></g>`;
  let photos=frame;for(const offset of [-L.neighbourPrev,L.neighbourNext])if(offset)photos+=`<g transform="translate(${n(L.matrix[0]*offset)} ${n(L.matrix[1]*offset)})">${frame}</g>`;
  const mask=(id,layer)=>`<mask id="${id}" maskUnits="userSpaceOnUse" x="0" y="0" width="${n(L.widthMM)}" height="${n(L.heightMM)}">${image(layer)}</mask>`;
  const masks=mask('gate','picture')+(materials.film?mask('body','film'):'');
  let leaks='';if(L.request.leaks>0)leaks=`<g transform="${matrix}"><rect x="${n(L.sLo)}" y="0" width="${n(L.sHi-L.sLo)}" height="${n(L.filmW)}" fill="url(#leak)" opacity="${n(Math.min(.85,L.request.leaks*.22))}"/></g>`;
  return `<svg xmlns="http://www.w3.org/2000/svg" width="${width}" height="${height}" viewBox="0 0 ${n(L.widthMM)} ${n(L.heightMM)}"><defs>${masks}<radialGradient id="leak" cx="0" cy=".35" r=".85"><stop stop-color="#ffc58a" stop-opacity=".9"/><stop offset=".15" stop-color="#ed5f25" stop-opacity=".62"/><stop offset="1" stop-color="#a00000" stop-opacity="0"/></radialGradient></defs><g${materials.film?' mask="url(#body)"':''}>${image('background')}${photos}${leaks}${image('foreground')}</g></svg>`;
}
function renderSvg(input,image,{imageUri='',maxLong=0,materials=null}={}) {
  const L=layout(input,image),o=L.request,scale=maxLong>0?Math.min(1,maxLong/Math.max(L.out.width,L.out.height)):1;
  const width=Math.max(1,Math.round(L.out.width*scale)),height=Math.max(1,Math.round(L.out.height*scale));
  const matrix=`matrix(${L.matrix.map(n).join(' ')})`,gate=gatePath(L),gateMask=`<path d="${gate}" fill="white"/>${L.quads.map(quad).join('')}`;
  const defs=[`<mask id="gate" maskUnits="userSpaceOnUse" x="-250" y="-250" width="700" height="700"><rect x="-250" y="-250" width="700" height="700" fill="black"/>${gateMask}</mask>`];
  const holes=L.holes.map(h=>hole(L,h)).join(''),fullRect=`<rect width="${n(L.widthMM)}" height="${n(L.heightMM)}"`;
  if(o.holes==='transparent')defs.push(`<mask id="body" maskUnits="userSpaceOnUse" x="0" y="0" width="${n(L.widthMM)}" height="${n(L.heightMM)}">${fullRect} fill="white"/><g transform="${matrix}" fill="black">${holes}</g></mask>`);
  defs.push(`<mask id="border" maskUnits="userSpaceOnUse" x="-250" y="-250" width="700" height="700"><rect x="-250" y="-250" width="700" height="700" fill="white"/><g mask="url(#gate)"><rect x="-250" y="-250" width="700" height="700" fill="black"/></g></mask>`);
  if(grainUri())defs.push(`<pattern id="grain" patternUnits="userSpaceOnUse" width="2.8" height="2.8"><image href="${grainUri()}" width="2.8" height="2.8"/></pattern>`);
  defs.push(`<radialGradient id="leak" cx="0" cy=".35" r=".85"><stop stop-color="#ffc58a" stop-opacity=".9"/><stop offset=".15" stop-color="#ed5f25" stop-opacity=".62"/><stop offset=".5" stop-color="#ad2e1e" stop-opacity=".18"/><stop offset="1" stop-color="#a00000" stop-opacity="0"/></radialGradient>`);
  defs.push(`<filter id="dateGlow" x="-30%" y="-30%" width="160%" height="160%"><feGaussianBlur stdDeviation=".045"/></filter>`);
  const {uprightW,uprightH,ix,iy,iw,ih}=pictureRect(L,image);
  const picture=`<g transform="translate(${n(L.gateAlong/2)} ${n(L.gateT0+L.gateAcross/2)}) rotate(${-90*L.turn})"><image data-fe-photo="true" href="${esc(imageUri)}" x="${n(ix)}" y="${n(iy)}" width="${n(iw)}" height="${n(ih)}" preserveAspectRatio="none"/></g>`;
  if(materials){const ratio=uprightW/uprightH,source=image.width/image.height;return{svg:physicalSvg(L,picture,width,height,materials),width,height,layout:L,scene:sceneFor(L,image),materialEngine:materials.engine,cropped:Math.abs(ratio/source-1)>.015||o.zoom>1.001,retainedFraction:Math.min(source/ratio,ratio/source)/(o.zoom*o.zoom)};}
  const {rebate,ink,fog}=filmMaterial(L),base=cssRgb(rebate);
  const fade=Math.min(.24,L.fogWidth/L.filmW),stops=[0,fade,3*fade,.5,1-3*fade,1-fade,1].sort((a,b)=>a-b);
  const fogStops=stops.map(t=>{
    const exposure=L.fogAmp*.65*Math.exp(-Math.min(t,1-t)*L.filmW/L.fogWidth);
    return `<stop offset="${n(t)}" stop-color="${cssRgb(develop(rebate,fog,exposure))}"/>`;
  }).join('');
  defs.push(`<linearGradient id="fog" gradientUnits="userSpaceOnUse" x1="0" y1="0" x2="0" y2="${n(L.filmW)}">${fogStops}</linearGradient>`);
  const softenType=L.fmt.group==='120'&&L.edge.some(m=>m.type==='text');
  if(softenType)defs.push(`<filter id="imprintInk" x="-50%" y="-35%" width="200%" height="170%"><feGaussianBlur stdDeviation="${imprintBlurMM(L)}"/></filter>`);
  const printMark=(m,exposure)=>{
    const fill=cssRgb(develop(rebate,exposure,m.gain*o.edgeBrightness/MARK_GAIN));
    const filter=softenType&&m.type==='text'?' filter="url(#imprintInk)"':'';
    return `<g fill="${fill}"${filter}>${mark(m)}</g>`;
  };
  let film=`<rect x="${n(L.sLo-4)}" y="${n(L.tLo-4)}" width="${n(L.sHi-L.sLo+8)}" height="${n(L.tHi-L.tLo+8)}" fill="url(#fog)"/>`;
  const pictureLayer=`<g mask="url(#gate)">${imageUri?picture:`<path d="${gate}" fill="#425966"/>`}</g>`;
  film+=pictureLayer;
  for(const offset of [-L.neighbourPrev,L.neighbourNext])if(offset)film+=`<g transform="translate(${n(offset)} 0)">${pictureLayer}</g>`;
  if(grainUri())film+=`<g mask="url(#border)"><rect x="${n(L.sLo-2)}" y="0" width="${n(L.sHi-L.sLo+4)}" height="${n(L.filmW)}" fill="url(#grain)" opacity=".07"/></g>`;
  film+=L.edge.map(m=>printMark(m,ink)).join('');
  film+=L.stripes.map(m=>printMark(m,stripeExposure(rebate,m.color))).join('');
  if(o.leaks>0)film+=`<rect x="${n(L.sLo)}" y="0" width="${n(L.sHi-L.sLo)}" height="${n(L.filmW)}" fill="url(#leak)" opacity="${n(Math.min(.85,o.leaks*.22))}"/>`;
  if(L.date.length){const date=L.date.map(mark).join('');film+=`<g fill="#ff6a24" opacity="${n(Math.min(1,o.dateBrightness*.8))}" filter="url(#dateGlow)">${date}</g><g fill="#ff9a42" opacity="${n(Math.min(1,o.dateBrightness*.9))}">${date}</g>`;}
  if(o.holes!=='transparent')film+=`<g fill="${o.holes==='black'?'#000':'#f6f4f0'}">${holes}</g>`;
  const body=`${fullRect} fill="${base}"/><g transform="${matrix}">${film}</g>`;
  const svg=`<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" width="${width}" height="${height}" viewBox="0 0 ${n(L.widthMM)} ${n(L.heightMM)}"><defs>${defs.join('')}</defs><g${o.holes==='transparent'?' mask="url(#body)"':''}>${body}</g></svg>`;
  const expectedRatio=uprightW/uprightH,sourceRatio=image.width/image.height;
  return {svg,width,height,layout:L,scene:sceneFor(L,image),materialEngine:'svg',cropped:Math.abs(expectedRatio/sourceRatio-1)>.015||o.zoom>1.001,retainedFraction:Math.min(sourceRatio/expectedRatio,expectedRatio/sourceRatio)/(o.zoom*o.zoom)};
}
module.exports={renderSvg,gatePath,mark,pictureRect};
