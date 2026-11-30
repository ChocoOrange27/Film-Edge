const fs=require('node:fs/promises');
const path=require('node:path');
const {spawnSync}=require('node:child_process');
const {root,workspaceEnv}=require('./workspace-env.cjs');
const {attachImage}=require('./disk-image.cjs');
const {version}=require('../package.json');
const arch=process.argv[2]||process.arch,env={...workspaceEnv(),PYTHONDONTWRITEBYTECODE:'1'};
function run(command,args,options={}){const result=spawnSync(command,args,{cwd:root,env,stdio:'inherit',...options});if(result.error)throw result.error;if(result.status!==0)throw new Error(`${command} failed (${result.status})`);}
(async()=>{
  if(process.platform!=='darwin')throw new Error('Installation verification requires macOS');
  const dmg=path.join(root,'dist',`Film-Edge-${version}-macOS-${arch}.dmg`);
  const installed='/Applications/Film Edge.app';
  try{await fs.access(installed);throw new Error('An application already exists at the destination; leave it intact and inspect before updating');}catch(e){if(e.code!=='ENOENT')throw e;}
  let mounted=false,mount,completed=false;const preview=process.argv.includes('--preview');
  try{
    mount=attachImage(dmg,{readOnly:true,env,cwd:root});mounted=true;
    run('python3',[path.join(root,'scripts/dmg-layout.py'),mount,'verify']);
    // Copy through the actual destination link that Finder's drag uses.
    const target=path.join(mount,'Applications/Film Edge.app');
    run('/usr/bin/ditto',[path.join(mount,'Film Edge.app'),target]);
    run('/usr/bin/codesign',['--verify','--deep','--strict',installed]);
    const pkg=JSON.parse(await fs.readFile(path.join(installed,'Contents/Resources/app/package.json'),'utf8'));if(pkg.version!==version)throw new Error('Installed version mismatch');
    const hint=JSON.parse(await fs.readFile(path.join(installed,'Contents/Resources/app/film-edge.install.json'),'utf8'));if(hint.workspace!==root)throw new Error('External workspace link missing');
    const runtime={...env};delete runtime.ELECTRON_RUN_AS_NODE;delete runtime.FILM_EDGE_WORKSPACE;
    const binary=path.join(installed,'Contents/MacOS/Film Edge');run(binary,['--verify-build'],{cwd:'/Applications',env:runtime});
    const verified=JSON.parse(await fs.readFile(path.join(root,'test-output/packaged-verification/report.json'),'utf8'));
    if(verified.version!==version||!verified.packaged||verified.paths.workspace!==root||verified.outputs.some(o=>o.materialEngine!=='spektralab-metal'))throw new Error('Installed application rendering check failed');
    const report={version,sourceDMG:dmg,installedApplication:installed,verifiedBinary:binary,layoutVerified:true,mountPoint:mount,destinationLink:'/Applications',signatureVerified:true,externalWorkspace:verified.paths.workspace,runtimePaths:verified.paths,native:verified.native,outputs:verified.outputs,copyMethod:'ditto through the mounted Applications link; this is a file-copy installation check, not an automated pointer drag'};
    const directory=path.join(root,'test-output/installation');await fs.mkdir(directory,{recursive:true});await fs.writeFile(path.join(directory,'report.json'),JSON.stringify(report,null,2));console.log(JSON.stringify(report,null,2));completed=true;
  }finally{if(mounted&&(!completed||!preview))run('/usr/bin/hdiutil',['detach',mount]);}
})().catch(e=>{console.error(e);process.exit(1);});
