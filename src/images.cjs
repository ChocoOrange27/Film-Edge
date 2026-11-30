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
async function scatterPhoto(input,withHash=false) {
  if(!native.usesPhotoScatter())return;
  const {data,info}=await sharp(input,INPUT).resize(512,512,{fit:'inside',withoutEnlargement:true})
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
  const source={uri:`data:image/png;base64,${png.toString('base64')}`,scatter:await scatterPhoto(png,true)};
  previews.set(record.id,source);while(previews.size>3)previews.delete(previews.keys().next().value);
  return source;
}
async function preview(record,input) {
  const {uri,scatter}=await previewSource(record),L=layout(input,record),scale=Math.min(1,1600/Math.max(L.out.width,L.out.height));
  const surface=await native.materials(L,Math.max(1,Math.round(L.out.width*scale)),Math.max(1,Math.round(L.out.height*scale)),
    {opaquePhoto:record.hasAlpha===false,photo:placeScatterPhoto(scatter,L,record)});
  const render=renderSvg(input,record,{imageUri:uri,maxLong:1600,materials:surface});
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
async function exportImage(record,input,directory) {
  const s=normalize(input);if(s.exportFormat==='jpeg'&&s.holes==='transparent')s.holes='white';
  await fs.mkdir(directory,{recursive:true});
  const ext=s.exportFormat==='jpeg'?'jpg':s.exportFormat==='tiff'?'tif':'png';
  const L=layout(s,record),scale=s.longEdge>0?Math.min(1,s.longEdge/Math.max(L.out.width,L.out.height)):1;
  const width=Math.max(1,Math.round(L.out.width*scale)),height=Math.max(1,Math.round(L.out.height*scale));
  if(width*height>INPUT.limitInputPixels)throw new Error('导出尺寸过大，请减小最长边后重试');

  const staging=await fs.mkdtemp(path.join(os.tmpdir(),'film-edge-export-'));
  let file,temp;
  try {
    // Relative PNG files keep the SVG small and preserve the photo's pixels until encoding.
    const photo='photo.png',frame=path.join(staging,'frame.svg');
    const photoFile=path.join(staging,photo);
    await orientedPhoto(record).png({compressionLevel:1}).toFile(photoFile);
    const surface=await native.materials(L,width,height,{
      directory:staging,opaquePhoto:record.hasAlpha===false,photo:placeScatterPhoto(await scatterPhoto(photoFile),L,record),
    });
    const render=renderSvg(s,record,{imageUri:photo,maxLong:s.longEdge,materials:surface});
    await fs.writeFile(frame,render.svg);
    file=await uniqueDestination(directory,path.parse(record.demo?'demo-street.jpg':record.name).name+s.exportSuffix,ext);
    temp=file+`.${crypto.randomUUID()}.tmp`;
    let pipeline=sharp(frame,{limitInputPixels:INPUT.limitInputPixels}).toColourspace('srgb').withIccProfile('srgb');
    if(s.exportFormat==='jpeg')pipeline=pipeline.flatten({background:'#f6f4f0'}).jpeg({quality:s.quality,chromaSubsampling:'4:4:4'});
    else if(s.exportFormat==='tiff')pipeline=pipeline.tiff({compression:'lzw',predictor:'horizontal'});
    else pipeline=pipeline.png({compressionLevel:6});
    await pipeline.toFile(temp);
    await fs.rename(temp,file);
    return {file,width:render.width,height:render.height,name:path.basename(file),materialEngine:render.materialEngine};
  }catch(e){
    if(temp)await fs.rm(temp,{force:true}).catch(()=>{});
    if(file)await fs.rm(file,{force:true}).catch(()=>{});
    throw e;
  }finally{await fs.rm(staging,{force:true,recursive:true}).catch(()=>{});}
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
module.exports={EXTENSIONS,readImage,publicImage,preview,exportImage,collectImages,uniqueDestination};
