const {spawn}=require('node:child_process');
const fs=require('node:fs');
const fsp=require('node:fs/promises');
const path=require('node:path');
const crypto=require('node:crypto');
const readline=require('node:readline');
const {materialParams}=require('./material-params.cjs');
const {PRINT_POWER,MARK_GAIN,filmMaterial,stripeExposure,imprintBlurMM}=require('./film-material.cjs');
const root=process.env.FILM_EDGE_WORKSPACE||path.resolve(__dirname,'..');
const windows=process.platform==='win32'&&process.arch==='x64';
const binary=path.join(__dirname,'../assets/bin',windows?'win32-x64/FilmEdgeRenderer.exe':'FilmEdgeRenderer');
const engine=windows?'spektralab-vulkan':'spektralab-metal';
let worker,ready,disabled,sequence=0,cacheBytes=0,workerInfo;
const pending=new Map(),cache=new Map();
function available(){return (windows||process.platform==='darwin')&&!disabled&&fs.existsSync(binary);}
function usesPhotoScatter(){return windows&&available();}
async function supportsComposite(){
  return usesPhotoScatter()&&(await start().catch(()=>null))?.composite===true;
}
function dispose(){worker?.kill();worker=null;ready=null;for(const p of pending.values()){clearTimeout(p.timer);p.reject(new Error('Material worker stopped'));}pending.clear();}
function start(){
  if(ready)return ready;
  ready=new Promise((resolve,reject)=>{
    const temporary=path.join(root,'.tmp/native'),env={...process.env,TMPDIR:temporary,TMP:temporary,TEMP:temporary};
    fs.mkdirSync(temporary,{recursive:true});
    let args,cwd;
    if(windows){
      // The original rasteriser opens ASCII font filenames relative to this Unicode-safe working directory.
      cwd=path.join(__dirname,'../assets/fonts/spektra');
      env.SPEKTRALAB_FONT_DIR='.';
      args=['../../shaders/win32-x64'];
    }else{
      const nativeHome=path.join(root,'.film-edge-data/native-home'),shaderCache=path.join(root,'.cache/metal');
      for(const dir of [nativeHome,shaderCache])fs.mkdirSync(dir,{recursive:true});
      Object.assign(env,{CFFIXED_USER_HOME:nativeHome,XDG_CACHE_HOME:shaderCache,CLANG_MODULE_CACHE_PATH:shaderCache,MTL_SHADER_CACHE_PATH:shaderCache});
      args=[path.join(__dirname,'../third_party/SpektraLab/engine/src/shaders/overscan.metal'),path.join(__dirname,'../assets/shaders/surface.metal')];
    }
    const timer=setTimeout(()=>reject(new Error('Material worker startup timed out')),30000);
    const child=spawn(binary,args,{cwd,env,windowsHide:true,stdio:['pipe','pipe','pipe']});
    worker=child;
    child.unref();child.stdin.unref?.();child.stdout.unref?.();child.stderr.unref?.();
    readline.createInterface({input:child.stdout}).on('line',line=>{
      if(worker!==child)return;
      let data;try{data=JSON.parse(line);}catch{return;}
      if(data.event==='ready'){clearTimeout(timer);workerInfo=data;resolve(data);return;}
      if(data.event==='error'){clearTimeout(timer);reject(new Error(data.error));return;}
      const p=pending.get(data.id);if(!p)return;pending.delete(data.id);clearTimeout(p.timer);if(data.error)p.reject(new Error(data.error));else p.resolve(data);
    });
    child.stderr.on('data',data=>{if(process.env.FILM_EDGE_NATIVE_DEBUG)process.stderr.write(data);});
    // Individual request writes report pipe errors to their callers.
    child.stdin.on('error',()=>{});
    child.once('error',error=>{clearTimeout(timer);reject(error);});
    child.once('exit',(code,signal)=>{
      clearTimeout(timer);
      const error=new Error(`Material worker exited (${code??signal})`);
      reject(error);
      if(worker!==child)return;
      for(const p of pending.values()){clearTimeout(p.timer);p.reject(error);}
      pending.clear();worker=null;ready=null;
    });
  });
  return ready;
}
async function request(value){
  await start();
  const child=worker;
  if(!child)throw new Error('Material worker stopped');
  // Full-size jobs also encode their material layers to files in the worker.
  const timeout=Math.max(120000,30000+Math.ceil(value.width*value.height/500000)*1000);
  return new Promise((resolve,reject)=>{
    const id=String(++sequence),timer=setTimeout(()=>{pending.delete(id);reject(new Error('Material render timed out'));},timeout);
    pending.set(id,{resolve,reject,timer});
    child.stdin.write(JSON.stringify({...value,id})+'\n',error=>{
      if(error&&pending.delete(id)){clearTimeout(timer);reject(error);}
    });
  });
}
async function materials(L,width,height,{directory,opaquePhoto=false,photo,fullPhoto}={}){
  if(!available()){if(process.env.FILM_EDGE_NATIVE_REQUIRED)throw new Error(disabled||'Native material worker unavailable');return null;}
  const colour=filmMaterial(L);
  const payload={
    width,height,widthMM:L.widthMM,heightMM:L.heightMM,matrix:L.matrix,
    params:materialParams(L,width,height,colour),
    surface:[L.request.holes==='transparent'?1:0,L.request.edgeBrightness/MARK_GAIN,L.request.dateBrightness,...colour.rebate,PRINT_POWER,opaquePhoto?1:0],
    edge:[...L.edge.map(m=>({...m,rgb:colour.ink})),...L.stripes.map(m=>({...m,rgb:stripeExposure(colour.rebate,m.color)}))],
    date:L.date,blurMM:imprintBlurMM(L),
  };
  if(windows&&photo)payload.photo={width:photo.width,height:photo.height,transform:photo.transform,hash:photo.hash};
  const key=directory?null:crypto.createHash('sha256').update(JSON.stringify(payload)).digest('hex');
  if(key&&cache.has(key)){const hit=cache.get(key);cache.delete(key);cache.set(key,hit);return hit;}
  const workingDir=directory||path.join(root,'.tmp/surfaces',crypto.randomUUID());
  try{
    if(payload.photo){
      await fsp.mkdir(workingDir,{recursive:true});
      payload.photo.file=path.join(workingDir,'scatter-source.rgba');
      await fsp.writeFile(payload.photo.file,photo.data);
    }
    if(fullPhoto){
      const file=path.join(workingDir,'source.rgba');
      await fsp.writeFile(file,fullPhoto.data);
      payload.fullPhoto={file,width:fullPhoto.width,height:fullPhoto.height};
    }
    const response=await request({...payload,directory:workingDir});
    if(response.composite)return {composite:response.composite,engine,gpu:response.gpu,seconds:response.seconds};
    const layers=['background','picture','foreground','film'].filter(layer=>response[layer]);
    const entries=await Promise.all(layers.map(async layer=>{
      const file=response[layer];
      return [layer,directory?path.basename(file):'data:image/png;base64,'+(await fsp.readFile(file)).toString('base64')];
    }));
    const result={...Object.fromEntries(entries),engine,gpu:response.gpu,seconds:response.seconds,workerHome:workerInfo.home,workerCache:workerInfo.cache};
    if(!key)return result;
    const bytes=entries.reduce((n,[,s])=>n+s.length,0);result.bytes=bytes;
    if(bytes<32*1024*1024){cache.set(key,result);cacheBytes+=bytes;while(cacheBytes>64*1024*1024||cache.size>24){const first=cache.keys().next().value;cacheBytes-=cache.get(first).bytes;cache.delete(first);}}
    return result;
  }catch(error){
    if(fullPhoto)return null;
    if(process.env.FILM_EDGE_NATIVE_REQUIRED)throw error;
    disabled=error.message;dispose();return null;
  }finally{if(!directory)await fsp.rm(workingDir,{force:true,recursive:true}).catch(()=>{});}
}
module.exports={materials,usesPhotoScatter,supportsComposite,dispose,getInfo:()=>workerInfo,getFailure:()=>disabled};
