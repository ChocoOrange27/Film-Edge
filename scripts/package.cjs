const fs=require('node:fs/promises');
const path=require('node:path');
const {spawnSync}=require('node:child_process');
const {root,workspaceEnv}=require('./workspace-env.cjs');
const env=workspaceEnv();Object.assign(process.env,env);
const platform=process.argv[2]||process.platform,arch=process.argv[3]||process.arch;
if(!['darwin','win32'].includes(platform)||!['arm64','x64'].includes(arch))throw new Error('Supported targets: darwin arm64/x64; win32 x64/arm64');
function run(command,args,options={}){
  const result=spawnSync(command,args,{cwd:root,env,stdio:'inherit',...options});
  if(result.error)throw result.error;
  if(result.status!==0)throw new Error(`${command} failed (${result.signal??result.status})`);
}
(async()=>{
  const windowsWorker=platform==='win32'&&arch==='x64';
  if(windowsWorker&&process.platform!=='win32')throw new Error('Build the Windows x64 Vulkan worker and package on Windows.');
  if(platform==='darwin'||windowsWorker){
    run(process.execPath,[path.join(root,'scripts/build-native.cjs'),arch]);
  }
  const stage=path.join(root,'.tmp',`package-${platform}-${arch}`);
  await fs.mkdir(stage,{recursive:true});
  // Install the locked production dependencies for the target platform.
  const skip=(windowsWorker?['assets/bin/FilmEdgeRenderer','assets/shaders/surface.metal']:['assets/bin/win32-x64','assets/shaders/win32-x64'])
    .map(relative=>path.join(root,relative));
  for(const dir of ['app','src','assets','native','third_party','docs']){
    await fs.rm(path.join(stage,dir),{recursive:true,force:true});
    await fs.cp(path.join(root,dir),path.join(stage,dir),{recursive:true,filter:file=>!skip.includes(file)});
  }
  for(const file of ['LICENSE','NOTICE.md','README.md','package.json','package-lock.json'])await fs.copyFile(path.join(root,file),path.join(stage,file));
  const pkg=require('../package.json');
  const installRecord=path.join(stage,'film-edge.install.json');
  if(platform==='darwin'&&!process.argv.includes('--release')){
    // Keep the external workspace linked when Finder copies the Mac app.
    await fs.writeFile(installRecord,JSON.stringify({workspace:root},null,2));
  }else await fs.rm(installRecord,{force:true});

  const npmArgs=['ci','--omit=dev','--ignore-scripts','--include=optional',`--os=${platform}`,`--cpu=${arch}`,'--no-audit','--no-fund'];
  if(process.platform==='win32'){
    // Only fixed flags and validated target names go through cmd.exe. The
    // staging path is passed as the working directory, outside shell parsing.
    run(`npm.cmd ${npmArgs.join(' ')}`,[],{cwd:stage,shell:true});
  }else run('npm',npmArgs,{cwd:stage});
  const {packager}=await import('@electron/packager');
  const [folder]=await packager({
    dir:stage,name:pkg.productName,executableName:pkg.productName,appBundleId:'app.filmedge.desktop',appVersion:pkg.version,
    platform,arch,out:path.join(root,'dist'),overwrite:true,prune:false,asar:false,tmpdir:path.join(root,'.tmp/packager'),
    electronVersion:require('electron/package.json').version,
    download:{cacheRoot:path.join(root,'.cache/electron'),checksums:require('electron/checksums.json')},
    icon:path.join(root,'assets/icon'),win32metadata:platform==='win32'?{CompanyName:pkg.productName}:undefined,
    osxSign:false,osxNotarize:false,darwinDarkModeSupport:true,appCategoryType:'public.app-category.photography',
    usageDescription:{NSPhotoLibraryUsageDescription:'选择照片以添加胶片边框。'},
  });
  const archive=path.join(root,'dist',`Film-Edge-${pkg.version}-${platform==='darwin'?'macOS':'Windows'}-${arch}.zip`);
  if(platform==='darwin'&&process.platform==='darwin'){
    // Local ad-hoc signing allows a self-built app to launch without a paid
    // Developer ID. No signing identity or credential is accessed.
    run('/usr/bin/codesign',['--force','--deep','--sign','-',path.join(folder,'Film Edge.app')]);
    run('/usr/bin/ditto',['-c','-k','--norsrc','--keepParent',path.join(folder,'Film Edge.app'),archive]);
  } else {
    const script=path.join(root,'scripts/zip-directory.py');run(process.platform==='win32'?'python':'python3',['-X','utf8',script,folder,archive]);
  }
  console.log(JSON.stringify({folder,archive},null,2));
})().catch(e=>{console.error(e);process.exit(1);});
