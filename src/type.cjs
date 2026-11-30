const path=require('node:path');
const fs=require('node:fs');
const opentype=require('opentype.js');
const fonts=new Map();
function font({weight='bold',nativeFont}={}) {
  const w=weight==='regular'?400:weight==='medium'?500:700,key=nativeFont||w;
  if(!fonts.has(key)) {
    const file=path.join(__dirname,'../assets/fonts');
    const nimbus=nativeFont==='Menlo-Bold'?'NimbusMonoPS-Bold':w===400?'NimbusSans-Regular':'NimbusSans-Bold';
    const preferred=path.join(file,'spektra',nimbus+'.otf'),arimo=`arimo-latin-${w}-normal.woff`,bundled=path.join(file,arimo);
    const source=process.platform==='win32'&&process.arch==='x64'&&fs.existsSync(preferred)?preferred:
      fs.existsSync(bundled)?bundled:path.join(__dirname,'../node_modules/@fontsource/arimo/files',arimo);
    const buffer=fs.readFileSync(source);
    fonts.set(key,opentype.parse(buffer.buffer.slice(buffer.byteOffset,buffer.byteOffset+buffer.byteLength)));
  }return fonts.get(key);
}
function textWidth(text,options) {
  const {sizeMM,trackingMM=0,hscale=1}=options,f=font(options);let x=0;
  for(let i=0;i<text.length;i++) {
    const g=f.charToGlyph(text[i]);x+=(g.advanceWidth||0)/f.unitsPerEm*sizeMM;
    if(i<text.length-1)x+=trackingMM+f.getKerningValue(g,f.charToGlyph(text[i+1]))/f.unitsPerEm*sizeMM;
  }return x*hscale;
}
function textPath(tx) {
  const face=font(tx),size=tx.sizeMM;
  const commands=[];
  let advance=0;
  for(let i=0;i<tx.text.length;i++) {
    const glyph=face.charToGlyph(tx.text[i]);
    const xOffset=tx.s+advance*(tx.scaleAdvances?tx.hscale:1);
    const point=(x,y)=>`${(xOffset+x*tx.hscale).toFixed(5)} ${(tx.t+y).toFixed(5)}`;
    for(const command of glyph.getPath(0,0,size).commands) {
      const coordinates=[];
      if(command.x1!==undefined)coordinates.push(point(command.x1,command.y1));
      if(command.x2!==undefined)coordinates.push(point(command.x2,command.y2));
      if(command.x!==undefined)coordinates.push(point(command.x,command.y));
      commands.push(command.type+coordinates.join(' '));
    }
    advance+=(glyph.advanceWidth||0)/face.unitsPerEm*size;
    if(i<tx.text.length-1)advance+=tx.trackingMM+face.getKerningValue(glyph,face.charToGlyph(tx.text[i+1]))/face.unitsPerEm*size;
  }
  // OpenType's packed SVG serializer can emit NaN near integer coordinates.
  return commands.join(' ');
}
module.exports={textWidth,textPath};
