// A separate bundle and data directory keep UI checks out of the user's app.
const fs=require('node:fs/promises');
const path=require('node:path');
const {spawn,spawnSync}=require('node:child_process');
const {root,workspaceEnv}=require('./workspace-env.cjs');
(async()=>{
  const env=workspaceEnv();delete env.ELECTRON_RUN_AS_NODE;
  const qa=path.join(root,'.tmp/Film Edge QA.app'),home=path.join(root,'.tmp/qa-workspace');
  await fs.mkdir(home,{recursive:true});
  try{await fs.access(qa);}catch{await fs.cp(path.join(root,'node_modules/electron/dist/Electron.app'),qa,{recursive:true,verbatimSymlinks:true});}
  const script="import plistlib,sys\np=sys.argv[1]\nwith open(p,'rb') as f: d=plistlib.load(f)\nd.update(CFBundleIdentifier='app.filmedge.qa',CFBundleName='Film Edge QA',CFBundleDisplayName='Film Edge QA')\nwith open(p,'wb') as f: plistlib.dump(d,f)\n";
  const edited=spawnSync('python3',['-c',script,path.join(qa,'Contents/Info.plist')],{env,cwd:root,stdio:'inherit'});if(edited.status!==0)throw new Error('QA bundle setup failed');
  const signed=spawnSync('/usr/bin/codesign',['--force','--deep','--sign','-',qa],{env,cwd:root,stdio:'inherit'});if(signed.status!==0)throw new Error('QA bundle signing failed');
  env.FILM_EDGE_WORKSPACE=home;
  const child=spawn(path.join(qa,'Contents/MacOS/Electron'),[root],{env,cwd:root,stdio:'inherit'});child.on('error',console.error);child.on('exit',code=>process.exit(code??1));
})().catch(e=>{console.error(e);process.exit(1);});
