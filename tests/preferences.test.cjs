const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs/promises');
const path=require('node:path');
const {Preferences}=require('../src/preferences.cjs');
const base=path.resolve('.tmp/preferences-test');
async function fixture(t){const dir=await fs.mkdtemp(base+'-');t.after(()=>fs.rm(dir,{recursive:true,force:true}));return{dir,file:path.join(dir,'preferences.json'),fallback:path.join(dir,'exports')};}
test('old preferences migrate without losing recipes and use the workspace export default',async t=>{
  const {file,fallback}=await fixture(t);await fs.writeFile(file,JSON.stringify({settings:{quality:88},presets:[{id:'mine',name:'我的配方',settings:{zoom:1.5}}]}));
  const prefs=new Preferences(file,fallback);assert.equal(prefs.outputDir,fallback);assert.equal(prefs.snapshot().settings.quality,88);assert.equal(prefs.snapshot().presets[0].name,'我的配方');
  assert.equal(prefs.snapshot().quickPreview,false);
  await prefs.update({outputDir:'relative/folder'});assert.equal(prefs.outputDir,fallback);
});
test('the default export directory follows saved preferences to a new workspace',async t=>{
  const {file,fallback,dir}=await fixture(t);
  const prefs=new Preferences(file,fallback);
  await prefs.update({settings:{quality:93}});
  const movedDefault=path.join(dir,'移出的应用','exports');
  const moved=new Preferences(file,movedDefault);
  assert.equal(moved.outputDir,movedDefault);
  assert.equal(moved.snapshot().settings.quality,93);
});
test('a chosen folder survives overlapping recipe saves and a restart, including Chinese and spaces',async t=>{
  const {file,fallback,dir}=await fixture(t);const chosen=path.join(dir,'照片导出 A'),prefs=new Preferences(file,fallback);
  await Promise.all([prefs.update({outputDir:chosen}),prefs.update({settings:{quality:82},presets:[{id:'a',name:'胶片',settings:{}}]}),prefs.update({settings:{quality:91}})]);
  const restarted=new Preferences(file,fallback);assert.equal(restarted.outputDir,chosen);assert.equal(restarted.snapshot().settings.quality,91);assert.equal(restarted.snapshot().presets[0].id,'a');
  const snapshot=restarted.snapshot();snapshot.outputDir='/wrong';assert.equal(restarted.outputDir,chosen);
});
test('failed preference writes keep the prior directory and do not poison later saves',async t=>{
  const {dir,fallback}=await fixture(t),parent=path.join(dir,'blocked');await fs.writeFile(parent,'file');
  const prefs=new Preferences(path.join(parent,'preferences.json'),fallback);await assert.rejects(prefs.update({outputDir:path.join(dir,'failed')}));assert.equal(prefs.outputDir,fallback);
  await fs.rm(parent);await fs.mkdir(parent);const chosen=path.join(dir,'recovered');await prefs.update({outputDir:chosen});assert.equal(new Preferences(prefs.file,fallback).outputDir,chosen);
});
test('quick preview survives a restart and recipe changes until turned off',async t=>{
  const {file,fallback}=await fixture(t),prefs=new Preferences(file,fallback);
  await prefs.update({quickPreview:true});
  await prefs.update({settings:{edgeBrightness:1.3}});
  const restarted=new Preferences(file,fallback);
  assert.equal(restarted.snapshot().quickPreview,true);
  assert.equal(restarted.snapshot().settings.edgeBrightness,1.3);
  await restarted.update({quickPreview:false});
  assert.equal(new Preferences(file,fallback).snapshot().quickPreview,false);
});
