const fs=require('node:fs/promises');
const {existsSync}=require('node:fs');
const path=require('node:path');
const {spawnSync}=require('node:child_process');
const sharp=require('sharp');
const {attachImage}=require('./disk-image.cjs');
const {root,workspaceEnv}=require('./workspace-env.cjs');
const {version}=require('../package.json');
const arch=process.argv[2]||process.arch,env={...workspaceEnv(),PYTHONDONTWRITEBYTECODE:'1'};
function run(command,args){const result=spawnSync(command,args,{cwd:root,env,stdio:'inherit'});if(result.error)throw result.error;if(result.status!==0)throw new Error(`${command} failed (${result.status})`);}
async function background(folder,linkedWorkspace){
  const footer=linkedWorkspace?'设置、缓存和默认导出使用外置工作区':'可在应用中更改照片保存位置';
  const svg=`<svg xmlns="http://www.w3.org/2000/svg" width="720" height="440" viewBox="0 0 720 440"><defs><linearGradient id="paper" x2="0" y2="1"><stop stop-color="#faf8f2"/><stop offset="1" stop-color="#f0eee6"/></linearGradient></defs><rect width="720" height="440" fill="url(#paper)"/><g fill="none" stroke="#ae8b4e" stroke-width="2"><rect x="47" y="42" width="28" height="32" rx="3"/><path d="M54 42v32M68 42v32M47 51h7M47 65h7M68 51h7M68 65h7"/></g><text x="91" y="60" font-family="Helvetica Neue,Arial" font-weight="600" letter-spacing="2" font-size="24" fill="#303a3b">FILM EDGE</text><text x="92" y="80" font-family="PingFang SC,Arial" font-size="11" letter-spacing="2" fill="#838b87">胶片边框工作室</text><text x="673" y="57" text-anchor="end" font-family="Helvetica Neue,Arial" font-size="12" fill="#94968d">${version}</text><path d="M46 105H674" stroke="#d8d8cc"/><text x="360" y="147" text-anchor="middle" font-family="PingFang SC,Arial" font-size="18" font-weight="500" fill="#384244">拖动应用，完成安装</text><text x="360" y="172" text-anchor="middle" font-family="PingFang SC,Arial" font-size="12" fill="#818881">将左侧 Film Edge 拖入右侧“应用程序”</text><g fill="none" stroke="#b19359" stroke-width="4" stroke-linecap="round" stroke-linejoin="round"><path d="M315 236h90m-16-16 16 16-16 16"/></g><text x="360" y="355" text-anchor="middle" font-family="PingFang SC,Arial" font-size="12" fill="#666f6c">安装后，从“应用程序”打开 Film Edge</text><text x="360" y="378" text-anchor="middle" font-family="PingFang SC,Arial" font-size="11" fill="#92958b">${footer}</text></svg>`;
  const one=path.join(folder,'background.png'),two=path.join(folder,'background@2x.png'),tiff=path.join(folder,'background.tiff');
  await sharp(Buffer.from(svg)).png().toFile(one);await sharp(Buffer.from(svg),{density:144}).png().withMetadata({density:144}).toFile(two);
  run('/usr/bin/tiffutil',['-cathidpicheck',one,two,'-out',tiff]);return tiff;
}
(async()=>{
  if(process.platform!=='darwin')throw new Error('DMG creation requires macOS');
  if(!['arm64','x64'].includes(arch))throw new Error('Unsupported architecture');
  const app=path.join(root,'dist',`Film Edge-darwin-${arch}`,'Film Edge.app');
  const appResources=path.join(app,'Contents/Resources/app');
  const bundled=JSON.parse(await fs.readFile(path.join(appResources,'package.json'),'utf8'));if(bundled.version!==version)throw new Error('Build the current application before creating its DMG');
  const linkedWorkspace=existsSync(path.join(appResources,'film-edge.install.json'));
  await fs.access(path.join(root,'.cache/dmg-python/ds_store/__init__.py')).catch(()=>{throw new Error('Run node scripts/install-dmg-tools.cjs first');});
  const stage=path.join(root,'.tmp',`dmg-${arch}`),writable=path.join(stage,'installer.dmg'),dmg=path.join(root,'dist',`Film-Edge-${version}-macOS-${arch}.dmg`);
  await fs.rm(stage,{recursive:true,force:true});await fs.mkdir(stage,{recursive:true});
  let mounted=false,mount;
  try{
    const image=await background(stage,linkedWorkspace);
    const preview=path.join(root,'test-output/installation');await fs.mkdir(preview,{recursive:true});await fs.copyFile(path.join(stage,'background.png'),path.join(preview,'installer-background.png'));
    run('/usr/bin/hdiutil',['create','-ov','-volname',`Film Edge ${version}`,'-fs','HFS+','-size','450m',writable]);
    mount=attachImage(writable,{env,cwd:root});mounted=true;
    run('/usr/bin/ditto',[app,path.join(mount,'Film Edge.app')]);await fs.symlink('/Applications',path.join(mount,'Applications'));
    await fs.mkdir(path.join(mount,'.background'));await fs.copyFile(image,path.join(mount,'.background/background.tiff'));
    await fs.copyFile(path.join(root,'assets/icon.icns'),path.join(mount,'.VolumeIcon.icns'));run('/usr/bin/SetFile',['-a','C',mount]);
    run('python3',[path.join(root,'scripts/dmg-layout.py'),mount]);
    run('/usr/bin/codesign',['--verify','--deep','--strict',path.join(mount,'Film Edge.app')]);
    run('/usr/bin/hdiutil',['detach',mount]);mounted=false;
    run('/usr/bin/hdiutil',['resize','-quiet','-sectors','min',writable]);
    run('/usr/bin/hdiutil',['convert',writable,'-format','UDZO','-imagekey','zlib-level=9','-ov','-o',dmg]);
    run('/usr/bin/hdiutil',['verify',dmg]);
    console.log(JSON.stringify({dmg,installTarget:'/Applications',finderWindow:{width:720,height:440,icons:2}},null,2));
  }finally{if(mounted){const detached=spawnSync('/usr/bin/hdiutil',['detach',mount],{cwd:root,env,stdio:'inherit'});if(detached.status!==0)throw new Error('DMG is still mounted; leaving its temporary folder intact');}await fs.rm(stage,{recursive:true,force:true});}
})().catch(e=>{console.error(e);process.exit(1);});
