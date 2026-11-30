const {root,workspaceEnv}=require('./workspace-env.cjs');
Object.assign(process.env,workspaceEnv());
const path=require('node:path');
const fs=require('node:fs/promises');
const {spawn}=require('node:child_process');
(async()=>{
  const {downloadArtifact}=await import('@electron/get');
  const platform=process.argv[2]||process.platform,arch=process.argv[3]||process.arch;
  const version=require('electron/package.json').version;
  let last=-1;
  const downloader={download:async(url,target)=>{
    const incoming=path.join(root,'.cache/transfers');await fs.mkdir(incoming,{recursive:true});const file=path.join(incoming,path.basename(new URL(url).pathname));
    for(let attempt=0;attempt<10;attempt++){
      const size=await fs.stat(file).then(s=>s.size).catch(()=>0);console.log(`${platform}/${arch}: download attempt ${attempt+1}, resuming at ${Math.round(size/1048576)} MB`);
      const timer=setInterval(async()=>{const size=await fs.stat(file).then(s=>s.size).catch(()=>0),part=Math.floor(size/15728640);if(part!==last){last=part;console.log(`${platform}/${arch}: ${Math.round(size/1048576)} MB received`);}},5000);
      const code=await new Promise((resolve,reject)=>{const child=spawn('curl',['--location','--fail','--silent','--show-error','--connect-timeout','20','--max-time','240','--continue-at','-','--output',file,url],{env:process.env,stdio:'inherit'});child.on('error',reject);child.on('exit',resolve);}).finally(()=>clearInterval(timer));
      if(code===0){await fs.copyFile(file,target);return;}
      if(code===33)throw new Error('Download server did not accept a range request; partial download kept in workspace.');
      console.log(`Transfer interrupted (${code}); retrying the preserved partial file.`);
    }throw new Error('Runtime download failed after 10 resumable attempts.');
  }};
  const file=await downloadArtifact({version,platform,arch,artifactName:'electron',cacheRoot:path.join(root,'.cache/electron'),checksums:require('electron/checksums.json'),downloader});
  console.log('Runtime cached:',file);
})().catch(e=>{console.error(e);process.exit(1);});
