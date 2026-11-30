const fs=require('node:fs/promises');
const {existsSync}=require('node:fs');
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
  const release=process.argv.includes('--release'),preview=process.argv.includes('--preview');
  let mounted=false,mount,completed=false,testHome;
  try{
    if(release)testHome=await fs.mkdtemp(path.join(await fs.realpath('/tmp'),'Film Edge 验收-'));
    const installed=testHome?path.join(testHome,'Applications/Film Edge.app'):'/Applications/Film Edge.app';
    if(existsSync(installed))throw new Error('An application already exists at the installation destination');
    mount=attachImage(dmg,{readOnly:true,env,cwd:root});mounted=true;
    run('python3',[path.join(root,'scripts/dmg-layout.py'),mount,'verify']);
    const mountedApp=path.join(mount,'Film Edge.app');
    const resources='Contents/Resources/app';
    const hint=path.join(mountedApp,resources,'film-edge.install.json');
    if(release){
      if(existsSync(hint))throw new Error('A release DMG must not contain a workspace install record');
      await fs.mkdir(path.dirname(installed),{recursive:true});
    }else if(JSON.parse(await fs.readFile(hint,'utf8')).workspace!==root){
      throw new Error('External workspace link missing');
    }
    const target=release?installed:path.join(mount,'Applications/Film Edge.app');
    run('/usr/bin/ditto',[mountedApp,target]);
    run('/usr/bin/codesign',['--verify','--deep','--strict',installed]);
    const pkg=JSON.parse(await fs.readFile(path.join(installed,resources,'package.json'),'utf8'));if(pkg.version!==version)throw new Error('Installed version mismatch');
    const runtime={...env};delete runtime.ELECTRON_RUN_AS_NODE;delete runtime.FILM_EDGE_WORKSPACE;
    if(testHome)Object.assign(runtime,{HOME:testHome,CFFIXED_USER_HOME:testHome});
    const binary=path.join(installed,'Contents/MacOS/Film Edge');run(binary,['--verify-build'],{cwd:path.dirname(installed),env:runtime});
    const workspace=testHome?path.join(testHome,'Library/Application Support/Film Edge'):root;
    const verified=JSON.parse(await fs.readFile(path.join(workspace,'test-output/packaged-verification/report.json'),'utf8'));
    const expectedWorkspace=await fs.realpath(workspace);
    const actualWorkspace=await fs.realpath(verified.paths.workspace);
    const sharpDirectory=await fs.realpath(path.join(installed,resources,'node_modules/@img',`sharp-darwin-${arch}`));
    if(verified.version!==version||!verified.packaged||verified.arch!==arch||actualWorkspace!==expectedWorkspace||
      verified.paths.defaultOutput!==path.join(verified.paths.workspace,'exports')||
      !verified.sharp.binary?.startsWith(sharpDirectory+path.sep)||
      verified.outputs.some(output=>output.materialEngine!=='spektralab-metal')){
      throw new Error('Installed application rendering check failed');
    }
    const report={
      version,sourceDMG:dmg,installedApplication:installed,verifiedBinary:binary,layoutVerified:true,
      mountPoint:mount,destinationLink:'/Applications',signatureVerified:true,workspace:verified.paths.workspace,
      externalWorkspace:release?undefined:verified.paths.workspace,runtimePaths:verified.paths,
      sharp:verified.sharp,native:verified.native,outputs:verified.outputs,
      copyMethod:release?'ditto into an isolated Applications directory':'ditto through the mounted Applications link',
    };
    const directory=path.join(root,'test-output/installation');await fs.mkdir(directory,{recursive:true});await fs.writeFile(path.join(directory,'report.json'),JSON.stringify(report,null,2));console.log(JSON.stringify(report,null,2));completed=true;
  }finally{
    try{if(mounted&&(!completed||!preview))run('/usr/bin/hdiutil',['detach',mount]);}
    finally{if(testHome)await fs.rm(testHome,{recursive:true,force:true});}
  }
})().catch(e=>{console.error(e);process.exit(1);});
