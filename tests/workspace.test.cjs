const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const fsp=require('node:fs/promises');
const path=require('node:path');
const {resolveWorkspace}=require('../src/workspace.cjs');
async function setup(t){const folder=await fsp.mkdtemp(path.resolve('.tmp/workspace-test-'));t.after(()=>fsp.rm(folder,{recursive:true,force:true}));const external=path.join(folder,'external');await fsp.mkdir(external);await fsp.writeFile(path.join(external,'film-edge.workspace.json'),'{}');return{folder,external};}
test('drag-installed app inside the external workspace retains the workspace data root',async t=>{
  const {external}=await setup(t),execPath=path.join(external,'Applications/Film Edge.app/Contents/MacOS/Film Edge');
  assert.equal(resolveWorkspace({packaged:true,execPath}),external);
});
test('an app copied to Applications uses its external workspace install record',async t=>{
  const {external,folder}=await setup(t),installHint=path.join(folder,'film-edge.install.json');await fsp.writeFile(installHint,JSON.stringify({workspace:external}));
  assert.equal(resolveWorkspace({packaged:true,execPath:'/Applications/Film Edge.app/Contents/MacOS/Film Edge',installHint}),external);
});
test('a disconnected external workspace fails without falling back to internal app data',async t=>{
  const {external,folder}=await setup(t),installHint=path.join(folder,'film-edge.install.json');await fsp.writeFile(installHint,JSON.stringify({workspace:external}));await fsp.rm(external,{recursive:true});
  assert.throws(()=>resolveWorkspace({packaged:true,execPath:'/Applications/Film Edge.app/Contents/MacOS/Film Edge',installHint}),/连接对应磁盘/);assert.equal(fs.existsSync(external),false);
});
