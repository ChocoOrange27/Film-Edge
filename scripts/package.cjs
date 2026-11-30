const fs=require('node:fs/promises');
const path=require('node:path');
const {spawnSync}=require('node:child_process');
const {root,workspaceEnv}=require('./workspace-env.cjs');
const env=workspaceEnv();Object.assign(process.env,env);
const platform=process.argv[2]||process.platform,arch=process.argv[3]||process.arch;
if(!['darwin','win32'].includes(platform)||!['arm64','x64'].includes(arch))throw new Error('Supported targets: darwin arm64/x64; win32 x64/arm64');
function run(cmd,args){const r=spawnSync(cmd,args,{cwd:root,env,stdio:'inherit',shell:process.platform==='win32'&&cmd.endsWith('.cmd')});if(r.status!==0)throw new Error(`${cmd} failed (${r.status})`);}
(async()=>{
  if(platform==='darwin')run(process.execPath,[path.join(root,'scripts/build-native.cjs'),arch]);
  const stage=path.join(root,'.tmp',`package-${platform}-${arch}`);
  await fs.mkdir(stage,{recursive:true});
  // A separate platform install prevents macOS sharp binaries leaking into
  // Windows builds. Existing stage dependencies are reused between builds.
  for(const dir of ['app','src','assets','native','third_party','docs']){await fs.rm(path.join(stage,dir),{recursive:true,force:true});await fs.cp(path.join(root,dir),path.join(stage,dir),{recursive:true});}
  for(const file of ['LICENSE','NOTICE.md','README.md'])await fs.copyFile(path.join(root,file),path.join(stage,file));
  const pkg=require('../package.json');
  await fs.writeFile(path.join(stage,'package.json'),JSON.stringify({name:pkg.name,productName:pkg.productName,version:pkg.version,main:pkg.main,license:pkg.license,private:true,dependencies:{sharp:pkg.dependencies.sharp,'opentype.js':pkg.dependencies['opentype.js']}} ,null,2));
  // This personal-use build keeps data on the external workspace after a
  // Finder copy moves the app out of the source tree.
  await fs.writeFile(path.join(stage,'film-edge.install.json'),JSON.stringify({workspace:root},null,2));
  run(process.platform==='win32'?'npm.cmd':'npm',['install','--prefix',stage,'--omit=dev','--ignore-scripts','--include=optional',`--os=${platform}`,`--cpu=${arch}`,'--no-audit','--no-fund']);
  const {packager}=await import('@electron/packager');
  const result=await packager({dir:stage,name:'Film Edge',executableName:'Film Edge',appBundleId:'app.filmedge.desktop',appVersion:pkg.version,platform,arch,out:path.join(root,'dist'),overwrite:true,prune:false,asar:false,tmpdir:path.join(root,'.tmp/packager'),electronVersion:require('electron/package.json').version,download:{cacheRoot:path.join(root,'.cache/electron'),checksums:require('electron/checksums.json')},icon:path.join(root,'assets/icon'),osxSign:false,osxNotarize:false,darwinDarkModeSupport:true,appCategoryType:'public.app-category.photography',usageDescription:{NSPhotoLibraryUsageDescription:'选择照片以添加胶片边框。'}});
  const folder=result[0],archive=path.join(root,'dist',`Film-Edge-${pkg.version}-${platform==='darwin'?'macOS':'Windows'}-${arch}.zip`);
  if(platform==='darwin'&&process.platform==='darwin'){
    // Local ad-hoc signing allows a self-built app to launch without a paid
    // Developer ID. No signing identity or credential is accessed.
    run('/usr/bin/codesign',['--force','--deep','--sign','-',path.join(folder,'Film Edge.app')]);
    run('/usr/bin/ditto',['-c','-k','--norsrc','--keepParent',path.join(folder,'Film Edge.app'),archive]);
  } else {
    const script=path.join(root,'scripts/zip-directory.py');run(process.platform==='win32'?'python':'python3',[script,folder,archive]);
  }
  console.log(JSON.stringify({folder,archive},null,2));
})().catch(e=>{console.error(e);process.exit(1);});
