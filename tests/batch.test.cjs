const test=require('node:test');
const assert=require('node:assert/strict');
const {BatchExporter}=require('../src/batch.cjs');
test('a batch snapshots each original and settings before selection or edits change',async()=>{
  const records=new Map([['a',{id:'a',file:'/photos/a.jpg',name:'a.jpg'}],['b',{id:'b',file:'/photos/b.tif',name:'b.tif'}]]);
  const jobs=[{id:'a',settings:{frameNumber:8,stockId:'kodak_portra_400'}},{id:'b',settings:{frameNumber:9,stockId:'fujifilm_velvia_100'}}],seen=[];
  const batch=new BatchExporter(async(record,settings)=>{seen.push({file:record.file,frame:settings.frameNumber,stock:settings.stockId});if(seen.length===1){jobs[1].settings.frameNumber=99;records.get('b').file='/photos/current-selection.jpg';records.delete('b');await Promise.resolve();}return{file:record.file};});
  const result=await batch.run(jobs,id=>records.get(id),'/workspace/exports');
  assert.equal(result.completed.length,2);assert.deepEqual(seen,[{file:'/photos/a.jpg',frame:8,stock:'kodak_portra_400'},{file:'/photos/b.tif',frame:9,stock:'fujifilm_velvia_100'}]);assert.equal(batch.running,false);
});
test('cancellation finishes the current frame and skips the remaining queue',async()=>{
  let batch;const seen=[];batch=new BatchExporter(async(r)=>{seen.push(r.id);batch.cancel();return{file:r.id};});
  const result=await batch.run([{id:'a'},{id:'b'},{id:'c'}],id=>({id,name:id}),'/workspace/exports');
  assert.deepEqual(seen,['a']);assert.equal(result.cancelled,true);assert.equal(result.completed.length,1);assert.equal(batch.running,false);
});
test('a failed frame is reported while later frames continue, and concurrent batches are refused',async()=>{
  let batch;const progress=[];batch=new BatchExporter(async r=>{await assert.rejects(batch.run([{id:'x'}],id=>({id,name:id}),'/exports'),/正在运行/);if(r.id==='bad')throw new Error('Damaged TIFF');return{file:r.id};});
  const result=await batch.run([{id:'bad'},{id:'ok'}],id=>({id,name:id}),'/exports',p=>progress.push(p.done));
  assert.deepEqual(result.errors,[{name:'bad',message:'Damaged TIFF'}]);assert.deepEqual(result.completed,[{file:'ok'}]);assert.equal(progress.at(-1),2);assert.equal(batch.running,false);
});

test('parallel cancellation drains the two active exports and keeps queue order',{timeout:3000},async()=>{
  const first=Promise.withResolvers(),second=Promise.withResolvers(),bothStarted=Promise.withResolvers(),oneDone=Promise.withResolvers();
  const started=[],progress=[];
  const batch=new BatchExporter(async record=>{
    started.push(record.id);
    if(started.length===2)bothStarted.resolve();
    if(record.id==='a')await first.promise;
    if(record.id==='b')await second.promise;
    return {file:record.id};
  },{parallel:2});
  const result=batch.run(['a','b','c'].map(id=>({id})),id=>({id,name:id}),'/exports',event=>{
    progress.push(event.done);
    if(event.done===1)oneDone.resolve();
  });
  await bothStarted.promise;
  second.resolve();
  await oneDone.promise;
  batch.cancel();
  first.resolve();
  const summary=await result;
  assert.deepEqual(started,['a','b']);
  assert.deepEqual(summary.completed,[{file:'a'},{file:'b'}]);
  assert.deepEqual(progress,[0,0,1,2]);
  assert.equal(summary.cancelled,true);
});

test('a memory-intensive export runs without overlapping smaller exports',async()=>{
  const active=new Set();
  const batch=new BatchExporter(async record=>{
    active.add(record.id);
    await Promise.resolve();
    if(record.id==='large')assert.equal(active.size,1);
    else assert.ok(!active.has('large'));
    active.delete(record.id);
    return {file:record.id};
  },{parallel:2,canOverlap:record=>record.id!=='large'});
  const result=await batch.run(['a','large','b'].map(id=>({id})),id=>({id,name:id}),'/exports');
  assert.deepEqual(result.errors,[]);
  assert.deepEqual(result.completed.map(entry=>entry.file),['a','large','b']);
});
