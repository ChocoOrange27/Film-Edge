const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs/promises');
const path=require('node:path');
const crypto=require('node:crypto');
const sharp=require('sharp');
const {readImage,preview,exportImage,collectImages}=require('../src/images.cjs');
const {layout}=require('../src/layout.cjs');
const root=path.resolve(__dirname,'../test-output/images');
async function fixture(name,format='png',orientation){
  await fs.mkdir(root,{recursive:true});const w=480,h=320,raw=Buffer.alloc(w*h*3);
  for(let y=0;y<h;y++)for(let x=0;x<w;x++){const i=(y*w+x)*3;raw[i]=x<w/2?230:25;raw[i+1]=x<w/2?40:70;raw[i+2]=x<w/2?30:230;}
  let p=sharp(raw,{raw:{width:w,height:h,channels:3}});if(orientation)p=p.withMetadata({orientation});
  const file=path.join(root,name);await p.toFormat(format).toFile(file);return readImage(file);
}
async function pixel(file,x,y){const{data,info}=await sharp(file).ensureAlpha().raw().toBuffer({resolveWithObject:true});return[...data.subarray((y*info.width+x)*4,(y*info.width+x)*4+4)];}
test('JPEG EXIF orientation is normalized before computing the gate and dimensions',async()=>{
  const r=await fixture('竖幅 orientation6.jpg','jpeg',6);assert.deepEqual([r.width,r.height],[320,480]);
  const result=await exportImage(r,{longEdge:500},root);const metadata=await sharp(result.file).metadata();assert.equal(metadata.width,result.width);assert.equal(metadata.height,result.height);assert.ok(!metadata.orientation||metadata.orientation===1);
});
test('JPEG, PNG and TIFF roundtrip through the actual export path with matching dimensions',async()=>{
  const record=await fixture('中文 空格 # source.tif','tiff');const before=crypto.createHash('sha256').update(await fs.readFile(record.file)).digest('hex');
  for(const format of ['jpeg','png','tiff']){
    const s={exportFormat:format,longEdge:520,dateEnabled:true,dateText:"'26 11 16"},p=await preview(record,s),out=await exportImage(record,s,root),meta=await sharp(out.file).metadata();
    assert.equal(meta.format,format);assert.deepEqual([meta.width,meta.height],[p.width,p.height]);assert.ok(Math.max(meta.width,meta.height)<=520);assert.equal(meta.space,'srgb');assert.ok(meta.icc);
  }
  assert.equal(crypto.createHash('sha256').update(await fs.readFile(record.file)).digest('hex'),before,'input must remain byte-identical');
});
test('quick preview lowers only the preview resolution, with the same scene and export dimensions',async()=>{
  await fs.mkdir(root,{recursive:true});
  const file=path.join(root,'preview-resolution.png');
  await sharp({create:{width:1800,height:1200,channels:3,background:'#4090c0'}}).png().toFile(file);
  const record=await readImage(file),settings={longEdge:1024};
  const full=await preview(record,settings),quick=await preview(record,settings,true);
  const longEdge=result=>{
    const [,width,height]=/^<svg\b[^>]*\bwidth="(\d+)" height="(\d+)"/.exec(result.svg);
    return Math.max(Number(width),Number(height));
  };
  assert.equal(longEdge(full),1600);
  assert.equal(longEdge(quick),800);
  assert.deepEqual(quick.scene,full.scene);
  assert.deepEqual([quick.width,quick.height],[full.width,full.height]);
  assert.equal(Math.max(quick.width,quick.height),1024);
});
test('full-size export accepts a photo whose PNG data exceeds the SVG attribute limit',async()=>{
  await fs.mkdir(root,{recursive:true});
  const raw={width:2300,height:1800,channels:3};
  const pixels=crypto.randomBytes(raw.width*raw.height*raw.channels);
  const file=path.join(root,'large-source.jpg');
  await sharp(pixels,{raw}).jpeg({quality:95,chromaSubsampling:'4:4:4'}).toFile(file);
  const encoded=await sharp(file).png({compressionLevel:1}).toBuffer();
  assert.ok(4*Math.ceil(encoded.length/3)>10_000_000,'the reference path would exceed libxml’s attribute limit');
  const record=await readImage(file);
  const expected=layout({longEdge:0},record).out;
  const out=await exportImage(record,{longEdge:0,exportFormat:'jpeg'},root);
  const metadata=await sharp(out.file).metadata();
  assert.deepEqual([metadata.width,metadata.height],[expected.width,expected.height]);
});
test('transparent perforations stay transparent in PNG/TIFF and flatten in JPEG',async()=>{
  const record=await fixture('alpha-source.png'),s={holes:'transparent',longEdge:0};const L=layout(s,record);
  const transform=(s,t)=>{const m=L.matrix;return[(m[0]*s+m[2]*t+m[4])/L.px,(m[1]*s+m[3]*t+m[5])/L.px];};
  const point=L.holes.map(h=>transform(h.s+h.w/2,h.t+h.h/2)).find(([x,y])=>x>4&&x<L.out.width-4&&y>4&&y<L.out.height-4);assert.ok(point);
  for(const format of ['png','tiff','jpeg']){
    const out=await exportImage(record,{...s,exportFormat:format},root),rgba=await pixel(out.file,Math.round(point[0]),Math.round(point[1]));
    if(format==='jpeg'){assert.equal(rgba[3],255);assert.ok(rgba[0]>230&&rgba[1]>230&&rgba[2]>220);}
    else assert.equal(rgba[3],0,format+' must preserve alpha at the hole centre');
  }
});
test('crop position changes the exported photo, and solid photo colour is preserved',async()=>{
  const record=await fixture('crop-source.png');
  const base={format:'120_6x6',exportFormat:'png',view:'filed',showText:false,fog:0,leaks:0};
  const a=await exportImage(record,{...base,cropX:1},root),b=await exportImage(record,{...base,cropX:-1},root);
  const pa=await pixel(a.file,Math.floor(a.width/2),Math.floor(a.height/2)),pb=await pixel(b.file,Math.floor(b.width/2),Math.floor(b.height/2));
  assert.ok(pa[0]>200&&pa[2]<60,'rightward photo pan reveals red half');assert.ok(pb[2]>200&&pb[0]<60,'leftward photo pan reveals blue half');
});
test('transparent source pixels expose the film base without leaking their RGB',async()=>{
  const width=240,height=240,bytes=Buffer.alloc(width*height*4);
  for(let i=0;i<bytes.length;i+=4){
    bytes[i]=240;bytes[i+1]=32;bytes[i+2]=22;
    bytes[i+3]=(i/4)%width<width/2?255:0;
  }
  const file=path.join(root,'transparent-source.png');
  await sharp(bytes,{raw:{width,height,channels:4}}).png().toFile(file);
  const record=await readImage(file);
  const out=await exportImage(record,{format:'120_6x6',exportFormat:'png',showText:false,fog:0},root);
  const mid=Math.floor(out.height/2);
  const left=await pixel(out.file,Math.floor(out.width*.3),mid);
  const right=await pixel(out.file,Math.floor(out.width*.7),mid);
  assert.deepEqual(left,[240,32,22,255]);
  assert.ok(right.slice(0,3).every(channel=>channel<40));
  assert.equal(right[3],255);
});
test('a second export keeps the first file intact and does not leave temporary files',async()=>{
  const record=await fixture('duplicate-source.png');const a=await exportImage(record,{exportFormat:'png'},root);const content=await fs.readFile(a.file);const b=await exportImage(record,{exportFormat:'png'},root);assert.notEqual(a.file,b.file);assert.deepEqual(await fs.readFile(a.file),content);
  const temp=(await fs.readdir(root)).filter(n=>n.endsWith('.tmp'));assert.deepEqual(temp,[]);
});
test('parallel exports reserve duplicate names in the order they enter the queue',async()=>{
  const directory=await fs.mkdtemp(path.join(root,'parallel-'));
  try{
    const record=await fixture('parallel-source.png');
    const options={exportFormat:'png',exportSuffix:'_parallel'};
    const [first,second]=await Promise.all([
      exportImage(record,{...options,longEdge:0},directory),
      exportImage(record,{...options,longEdge:100},directory),
    ]);
    assert.equal(first.name,'parallel-source_parallel.png');
    assert.equal(second.name,'parallel-source_parallel_2.png');
    assert.ok(first.width>second.width);
    assert.deepEqual((await fs.readdir(directory)).sort(),[first.name,second.name].sort());
  }finally{await fs.rm(directory,{recursive:true,force:true});}
});
test('folder import finds supported photos and rejects corrupt images',async()=>{
  await fixture('folder photo.jpeg','jpeg');await fs.writeFile(path.join(root,'corrupt.tiff'),'not an image');
  const files=await collectImages(root);assert.ok(files.some(p=>p.endsWith('folder photo.jpeg')));await assert.rejects(readImage(path.join(root,'corrupt.tiff')));
});
