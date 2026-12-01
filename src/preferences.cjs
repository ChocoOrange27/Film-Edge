const fs=require('node:fs');
const fsp=require('node:fs/promises');
const path=require('node:path');
const crypto=require('node:crypto');
const {settings:normalize}=require('./settings.cjs');
const cleanPresets=value=>Array.isArray(value)?value.slice(0,100).filter(x=>x&&typeof x.name==='string').map(x=>({id:typeof x.id==='string'?x.id.slice(0,80):crypto.randomUUID(),name:x.name.slice(0,40),settings:normalize(x.settings)})):[];
function clean(value,fallback){
  const outputDir=typeof value?.outputDir==='string'&&value.outputDir.length<=4096&&!value.outputDir.includes('\0')&&path.isAbsolute(value.outputDir)?path.resolve(value.outputDir):fallback;
  return{settings:normalize(value?.settings),presets:cleanPresets(value?.presets),outputDir,quickPreview:value?.quickPreview===true};
}
class Preferences {
  constructor(file,defaultOutput){
    this.file=file;this.defaultOutput=path.resolve(defaultOutput);this.queue=Promise.resolve();
    let saved={};try{const raw=fs.readFileSync(file,'utf8');if(raw.length<=1000000)saved=JSON.parse(raw);}catch{}
    this.value=clean(saved,this.defaultOutput);
  }
  snapshot(){return structuredClone(this.value);}
  get outputDir(){return this.value.outputDir;}
  update(patch){
    const input=structuredClone(patch);
    // Merge inside the queue so a delayed recipe save cannot lose a chosen path.
    const pending=this.queue.catch(()=>{}).then(async()=>{
      const next=clean({...this.value,...input},this.defaultOutput);
      const temporary=this.file+'.'+crypto.randomUUID()+'.tmp';
      const saved={...next,outputDir:next.outputDir===this.defaultOutput?undefined:next.outputDir};
      try{await fsp.writeFile(temporary,JSON.stringify(saved,null,2));await fsp.rename(temporary,this.file);this.value=next;return this.snapshot();}
      finally{await fsp.rm(temporary,{force:true}).catch(()=>{});}
    });
    this.queue=pending;return pending;
  }
}
module.exports={Preferences};
