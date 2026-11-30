const path=require('node:path');
const fs=require('node:fs');
const opentype=require('opentype.js');
const fonts=new Map();
function font(weight='bold') {
  const w=weight==='regular'?400:weight==='medium'?500:700;
  if(!fonts.has(w)) {
    const bundled=path.join(__dirname,'../assets/fonts',`arimo-latin-${w}-normal.woff`);
    const source=fs.existsSync(bundled)?bundled:path.join(__dirname,`../node_modules/@fontsource/arimo/files/arimo-latin-${w}-normal.woff`);
    const buffer=fs.readFileSync(source);
    fonts.set(w,opentype.parse(buffer.buffer.slice(buffer.byteOffset,buffer.byteOffset+buffer.byteLength)));
  }return fonts.get(w);
}
function textWidth(text,{sizeMM,trackingMM=0,hscale=1,weight='bold'}) {
  const f=font(weight);let x=0;
  for(let i=0;i<text.length;i++) {
    const g=f.charToGlyph(text[i]);x+=(g.advanceWidth||0)/f.unitsPerEm*sizeMM;
    if(i<text.length-1)x+=trackingMM+f.getKerningValue(g,f.charToGlyph(text[i+1]))/f.unitsPerEm*sizeMM;
  }return x*hscale;
}
function textPath(tx) {
  const f=font(tx.weight),size=tx.sizeMM;let advance=0;const out=new opentype.Path();
  for(let i=0;i<tx.text.length;i++) {
    const g=f.charToGlyph(tx.text[i]),p=g.getPath(0,0,size),dx=tx.s+advance*(tx.scaleAdvances?tx.hscale:1);
    for(const cmd of p.commands) {
      const c={...cmd};for(const k of ['x','x1','x2'])if(c[k]!==undefined)c[k]=dx+c[k]*tx.hscale;
      for(const k of ['y','y1','y2'])if(c[k]!==undefined)c[k]+=tx.t;
      out.commands.push(c);
    }
    advance+=(g.advanceWidth||0)/f.unitsPerEm*size;
    if(i<tx.text.length-1)advance+=tx.trackingMM+f.getKerningValue(g,f.charToGlyph(tx.text[i+1]))/f.unitsPerEm*size;
  }return out.toPathData(5);
}
module.exports={textWidth,textPath};
