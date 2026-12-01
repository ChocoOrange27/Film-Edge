const fs=require('node:fs/promises');
const os=require('node:os');
const path=require('node:path');
const crypto=require('node:crypto');
const sharp=require('sharp');
const {renderSvg,pictureRect}=require('./render.cjs');
const {layout}=require('./layout.cjs');
const native=require('./native-material.cjs');
const {settings:normalize}=require('./settings.cjs');
sharp.cache({memory:96,files:0,items:32});
sharp.concurrency(2);
const EXTENSIONS=new Set(['.jpg','.jpeg','.png','.tif','.tiff']);
const INPUT={limitInputPixels:180000000,failOn:'error',pages:1};
const previews=new Map();
const proxySize=512;
// The source and its flare proxy share a Vulkan storage buffer.
const gpuSourcePixels=128*1024*1024/4-proxySize**2;
const gpuFramePixels=Math.min(64_000_000,Math.floor(os.totalmem()/128));
let destinationQueue=Promise.resolve();
function publicImage(record){return{id:record.id,name:record.name,width:record.width,height:record.height,format:record.format,depth:record.depth,thumbnail:record.thumbnail,demo:record.demo||false};}
async function readImage(file,id=crypto.randomUUID(),demo=false) {
  if(!EXTENSIONS.has(path.extname(file).toLowerCase()))throw new Error('请选择 JPEG、PNG 或 TIFF 图片');
  const stat=await fs.stat(file);if(!stat.isFile())throw new Error('这不是图片文件');
  const meta=await sharp(file,INPUT).metadata();
  if(!['jpeg','png','tiff'].includes(meta.format))throw new Error('图片内容与支持的格式不符');
  const swap=[5,6,7,8].includes(meta.orientation),width=swap?meta.height:meta.width,height=swap?meta.width:meta.height;
  if(!width||!height)throw new Error('无法读取图片尺寸');
  const thumb=await sharp(file,INPUT).autoOrient().resize(240,180,{fit:'inside',withoutEnlargement:true}).toColourspace('srgb').jpeg({quality:80}).toBuffer();
  return{id,file,name:demo?'街头 · 演示照片':path.basename(file),width,height,format:meta.format,depth:meta.depth,hasAlpha:meta.hasAlpha,thumbnail:`data:image/jpeg;base64,${thumb.toString('base64')}`,demo};
}
function orientedPhoto(record) {
  return sharp(record.file,INPUT).autoOrient().toColourspace('srgb');
}
async function scatterPhoto(pipeline,withHash=false) {
  if(!native.usesPhotoScatter())return;
  const {data,info}=await pipeline.resize(proxySize,proxySize,{fit:'inside',withoutEnlargement:true})
    .ensureAlpha().raw({depth:'uchar'}).toBuffer({resolveWithObject:true});
  return {data,width:info.width,height:info.height,hash:withHash?crypto.createHash('sha256').update(data).digest('hex'):undefined};
}
function placeScatterPhoto(photo,L,record) {
  if(!photo)return;
  const {ix,iy,iw,ih}=pictureRect(L,record),angle=L.turn*Math.PI/2,c=Math.cos(angle),s=Math.sin(angle);
  const cx=L.gateAlong/2,cy=L.gateT0+L.gateAcross/2;
  return {...photo,transform:[c/iw,-s/iw,(-c*cx+s*cy-ix)/iw,s/ih,c/ih,(-s*cx-c*cy-iy)/ih]};
}
async function previewSource(record) {
  if(previews.has(record.id)) {const value=previews.get(record.id);previews.delete(record.id);previews.set(record.id,value);return value;}
  const png=await orientedPhoto(record).resize(1800,1800,{fit:'inside',withoutEnlargement:true}).png({compressionLevel:1}).toBuffer();
  const source={uri:`data:image/png;base64,${png.toString('base64')}`,scatter:await scatterPhoto(sharp(png,INPUT),true)};
  previews.set(record.id,source);while(previews.size>3)previews.delete(previews.keys().next().value);
  return source;
}
async function preview(record,input,quick=false) {
  const maxLong=quick===true?800:1600;
  const {uri,scatter}=await previewSource(record),L=layout(input,record),scale=Math.min(1,maxLong/Math.max(L.out.width,L.out.height));
  const surface=await native.materials(L,Math.max(1,Math.round(L.out.width*scale)),Math.max(1,Math.round(L.out.height*scale)),
    {opaquePhoto:record.hasAlpha===false,photo:placeScatterPhoto(scatter,L,record)});
  const render=renderSvg(input,record,{imageUri:uri,maxLong,materials:surface});
  const original=render.layout.out;
  const s=normalize(input),factor=s.longEdge>0?Math.min(1,s.longEdge/Math.max(original.width,original.height)):1;
  return {svg:render.svg,scene:render.scene,original:uri,materialEngine:render.materialEngine,width:Math.round(original.width*factor),height:Math.round(original.height*factor),cropped:render.cropped,retainedFraction:render.retainedFraction,format:render.layout.fmt.label,stock:render.layout.stock.name};
}
async function uniqueDestination(directory,base,extension) {
  const safe=base.replace(/[<>:"/\\|?*\x00-\x1f]/g,'_').replace(/[. ]+$/g,'').slice(0,160)||'photo';
  // Atomic exclusive reservation also protects against a second app instance.
  for(let i=0;i<10000;i++) {
    const file=path.join(directory,`${safe}${i?`_${i+1}`:''}.${extension}`);
    try{const handle=await fs.open(file,'wx');await handle.close();return file;}catch(e){if(e.code!=='EEXIST')throw e;}
  }throw new Error('同名导出文件过多，请整理导出目录');
}
function reserveExport(directory,record,settings,extension){
  const base=path.parse(record.demo?'demo-street.jpg':record.name).name+settings.exportSuffix;
  const reservation=destinationQueue.then(async()=>{
    await fs.mkdir(directory,{recursive:true});
    return uniqueDestination(directory,base,extension);
  });
  destinationQueue=reservation.catch(()=>{});
  return reservation;
}
function exportSize(L){
  const longEdge=L.request.longEdge,scale=longEdge>0?Math.min(1,longEdge/Math.max(L.out.width,L.out.height)):1;
  return {width:Math.max(1,Math.round(L.out.width*scale)),height:Math.max(1,Math.round(L.out.height*scale))};
}
async function compositeOnGpu(record,L,width,height,directory){
  // The SVG path also draws optional leaks and repeated cine frames.
  if(L.request.leaks>0||L.neighbourPrev||L.neighbourNext||width*height>gpuFramePixels||!await native.supportsComposite())return null;
  const {iw,ih}=pictureRect(L,record);
  const zoom=Math.max(iw*width/(L.widthMM*record.width),ih*height/(L.heightMM*record.height));
  const scale=Math.min(1,Math.max(zoom,proxySize/Math.max(record.width,record.height)));
  const w=Math.max(1,Math.ceil(record.width*scale)),h=Math.max(1,Math.ceil(record.height*scale));
  if(w*h>gpuSourcePixels)return null;

  let source=orientedPhoto(record);
  if(scale<1)source=source.resize(w,h,{fit:'inside',withoutEnlargement:true});
  const {data,info}=await source.ensureAlpha().raw().toBuffer({resolveWithObject:true});
  const raw={width:info.width,height:info.height,channels:4};
  const proxy=await scatterPhoto(sharp(data,{raw}));
  const surface=await native.materials(L,width,height,{
    directory,opaquePhoto:record.hasAlpha===false,photo:placeScatterPhoto(proxy,L,record),
    fullPhoto:{data,width:info.width,height:info.height},
  });
  if(!surface?.composite)return null;
  const frame=await fs.readFile(surface.composite).catch(()=>null);
  if(frame?.length!==width*height*4)return null;
  return {input:sharp(frame,{raw:{width,height,channels:4},limitInputPixels:INPUT.limitInputPixels}),
    engine:surface.engine,compositor:'vulkan'};
}
async function compositeWithSvg(record,s,L,width,height,staging){
  // Relative image files keep full-size photos out of the SVG attribute.
  const photo='photo.png',photoFile=path.join(staging,photo),frame=path.join(staging,'frame.svg');
  await orientedPhoto(record).png({compressionLevel:1}).toFile(photoFile);
  const surface=await native.materials(L,width,height,{
    directory:staging,opaquePhoto:record.hasAlpha===false,
    photo:placeScatterPhoto(await scatterPhoto(sharp(photoFile,INPUT)),L,record),
  });
  const render=renderSvg(s,record,{imageUri:photo,maxLong:s.longEdge,materials:surface});
  await fs.writeFile(frame,render.svg);
  return {input:sharp(frame,{limitInputPixels:INPUT.limitInputPixels}),engine:render.materialEngine,compositor:'svg'};
}
async function exportImage(record,input,directory) {
  const s=normalize(input);if(s.exportFormat==='jpeg'&&s.holes==='transparent')s.holes='white';
  const ext=s.exportFormat==='jpeg'?'jpg':s.exportFormat==='tiff'?'tif':'png';
  const L=layout(s,record),{width,height}=exportSize(L);
  if(width*height>INPUT.limitInputPixels)throw new Error('导出尺寸过大，请减小最长边后重试');

  let staging,file,temp;
  try {
    file=await reserveExport(directory,record,s,ext);
    staging=await fs.mkdtemp(path.join(os.tmpdir(),'film-edge-export-'));
    const rendered=await compositeOnGpu(record,L,width,height,staging)
      ?? await compositeWithSvg(record,s,L,width,height,staging);
    temp=file+`.${crypto.randomUUID()}.tmp`;
    let pipeline=rendered.input.toColourspace('srgb').withIccProfile('srgb');
    if(s.exportFormat==='jpeg')pipeline=pipeline.flatten({background:'#f6f4f0'}).jpeg({quality:s.quality,chromaSubsampling:'4:4:4'});
    else if(s.exportFormat==='tiff')pipeline=pipeline.tiff({compression:'lzw',predictor:'horizontal'});
    else pipeline=pipeline.png({compressionLevel:6});
    await pipeline.toFile(temp);
    await fs.rename(temp,file);
    return {file,width,height,name:path.basename(file),materialEngine:rendered.engine,compositor:rendered.compositor};
  }catch(e){
    if(temp)await fs.rm(temp,{force:true}).catch(()=>{});
    if(file)await fs.rm(file,{force:true}).catch(()=>{});
    throw e;
  }finally{if(staging)await fs.rm(staging,{force:true,recursive:true}).catch(()=>{});}
}
async function collectImages(directory,depth=0,result=[]) {
  if(depth>8||result.length>=5000)return result;
  const entries=await fs.readdir(directory,{withFileTypes:true});entries.sort((a,b)=>a.name.localeCompare(b.name,'zh-CN',{numeric:true}));
  for(const entry of entries) {
    if(entry.name.startsWith('.'))continue;
    const full=path.join(directory,entry.name);
    if(entry.isFile()&&EXTENSIONS.has(path.extname(entry.name).toLowerCase()))result.push(full);
    else if(entry.isDirectory())await collectImages(full,depth+1,result);
    if(result.length>=5000)break;
  }return result;
}
const exportBatchOptions={
  parallel:process.platform==='win32'&&os.availableParallelism()>=4&&os.totalmem()>=8*1024**3?2:1,
  canOverlap(record,settings){
    // Large inputs and wide film canvases can hold several uncompressed surfaces.
    if(record.width*record.height>32_000_000||os.freemem()<2*1024**3)return false;
    const {width,height}=exportSize(layout(settings,record));
    return width*height<=48_000_000;
  },
};
module.exports={EXTENSIONS,readImage,publicImage,preview,exportImage,exportBatchOptions,collectImages,uniqueDestination};
