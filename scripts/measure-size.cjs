const fs=require('node:fs/promises');
const path=require('node:path');
const {root}=require('./workspace-env.cjs');
const {version}=require('../package.json');
const arch=process.argv[2]||process.arch;
async function diskUsage(target){
  const seen=new Set();let apparentBytes=0,allocatedBytes=0,files=0;
  async function walk(file){
    const stat=await fs.lstat(file),key=`${stat.dev}:${stat.ino}`;if(seen.has(key))return;seen.add(key);
    allocatedBytes+=stat.blocks*512;
    if(stat.isDirectory()){for(const name of await fs.readdir(file))await walk(path.join(file,name));}
    else{apparentBytes+=stat.size;files++;}
  }
  await walk(target);return{path:target,apparentBytes,allocatedBytes,files};
}
(async()=>{
  const app=path.join(root,'dist',`Film Edge-darwin-${arch}`,'Film Edge.app'),dmg=path.join(root,'dist',`Film-Edge-${version}-macOS-${arch}.dmg`);
  const report={version,units:'bytes (MB = 1,000,000 bytes; allocated size depends on destination filesystem)',app:await diskUsage(app),dmg:await diskUsage(dmg),frameworks:await diskUsage(path.join(app,'Contents/Frameworks')),applicationPayload:await diskUsage(path.join(app,'Contents/Resources/app')),currentRuntimeData:await diskUsage(path.join(root,'.film-edge-data'))};
  const installed='/Applications/Film Edge.app';
  try{const metadata=JSON.parse(await fs.readFile(path.join(installed,'Contents/Resources/app/package.json'),'utf8'));if(metadata.version===version)report.installedApp=await diskUsage(installed);}catch{}
  report.dmgAndInstalledAppAllocatedBytes=(report.installedApp||report.app).allocatedBytes+report.dmg.allocatedBytes;
  const file=path.join(root,'dist',`Film-Edge-${version}-sizes.json`);await fs.writeFile(file,JSON.stringify(report,null,2));console.log(JSON.stringify(report,null,2));
})().catch(e=>{console.error(e);process.exit(1);});
