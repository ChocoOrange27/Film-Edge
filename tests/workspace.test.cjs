const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const fsp=require('node:fs/promises');
const path=require('node:path');
const {resolveWorkspace}=require('../src/workspace.cjs');
async function setup(t){const folder=await fsp.mkdtemp(path.resolve('.tmp/workspace-test-'));t.after(()=>fsp.rm(folder,{recursive:true,force:true}));const external=path.join(folder,'external');await fsp.mkdir(external);await fsp.writeFile(path.join(external,'film-edge.workspace.json'),'{}');return{folder,external};}
test('drag-installed app inside the external workspace retains the workspace data root',async t=>{
  const {external}=await setup(t),execPath=path.join(external,'Applications/Film Edge.app/Contents/MacOS/Film Edge');
  assert.equal(resolveWorkspace({packaged:true,execPath,platform:'darwin'}),external);
});
test('an app copied to Applications uses its external workspace install record',async t=>{
  const {external,folder}=await setup(t),installHint=path.join(folder,'film-edge.install.json');await fsp.writeFile(installHint,JSON.stringify({workspace:external}));
  assert.equal(resolveWorkspace({packaged:true,execPath:'/Applications/Film Edge.app/Contents/MacOS/Film Edge',installHint,platform:'darwin'}),external);
});
test('a disconnected external workspace fails without falling back to internal app data',async t=>{
  const {external,folder}=await setup(t),installHint=path.join(folder,'film-edge.install.json');await fsp.writeFile(installHint,JSON.stringify({workspace:external}));await fsp.rm(external,{recursive:true});
  assert.throws(()=>resolveWorkspace({packaged:true,execPath:'/Applications/Film Edge.app/Contents/MacOS/Film Edge',installHint,defaultWorkspace:path.join(folder,'Film Edge'),platform:'darwin'}),/连接对应磁盘/);assert.equal(fs.existsSync(external),false);
});
test('a Mac release installed outside the source tree uses the user workspace',async t=>{
  const {folder}=await setup(t);
  const defaultWorkspace=path.join(folder,'Library/Application Support/Film Edge');
  const execPath='/Applications/Film Edge.app/Contents/MacOS/Film Edge';
  const installHint=path.join(folder,'film-edge.install.json');
  assert.equal(resolveWorkspace({packaged:true,execPath,installHint,defaultWorkspace,platform:'darwin'}),defaultWorkspace);
});
test('a Windows package uses its own folder even under a workspace or with an old install record',async t=>{
  const {external,folder}=await setup(t);
  const installHint=path.join(folder,'film-edge.install.json');
  await fsp.writeFile(installHint,JSON.stringify({workspace:external}));
  for(const parent of [external,folder]){
    const portable=path.join(parent,'胶片 Film Edge');
    const execPath=path.join(portable,'Film Edge.exe');
    assert.equal(resolveWorkspace({packaged:true,execPath,installHint,platform:'win32'}),portable);
  }
});
