const test=require('node:test');
const assert=require('node:assert/strict');

function setup(t){
  const {createPreviewScheduler}=require('../app/preview.js');
  t.mock.timers.enable({apis:['setTimeout']});
  const requests=[];
  const scheduler=createPreviewScheduler((quick,isCurrent)=>new Promise(resolve=>{
    requests.push({quick,isCurrent,resolve});
  }));
  return {scheduler,requests};
}

test('standard previews use their existing debounce and full resolution',t=>{
  const {scheduler,requests}=setup(t);
  scheduler.schedule(60);
  t.mock.timers.tick(40);
  scheduler.schedule(60);
  t.mock.timers.tick(59);
  assert.equal(requests.length,0);
  t.mock.timers.tick(1);
  assert.deepEqual(requests.map(r=>r.quick),[false]);
  requests[0].resolve();
});

test('slider input coalesces low-resolution requests and settles at full resolution',async t=>{
  const {scheduler,requests}=setup(t);
  scheduler.adjust();
  t.mock.timers.tick(80);
  scheduler.adjust();
  t.mock.timers.tick(80);
  scheduler.adjust();
  assert.deepEqual(requests.map(r=>r.quick),[true]);
  assert.equal(requests[0].isCurrent(),true,'an in-flight draft can display during the drag');

  requests[0].resolve();
  await Promise.resolve();
  assert.deepEqual(requests.map(r=>r.quick),[true,true]);
  t.mock.timers.tick(200);
  assert.equal(requests.length,2,'the full render waits for the in-flight draft');
  requests[1].resolve();
  await Promise.resolve();
  assert.deepEqual(requests.map(r=>r.quick),[true,true,false]);
  requests[2].resolve();
});

test('switching to standard preview discards a queued draft and invalidates the running one',async t=>{
  const {scheduler,requests}=setup(t);
  scheduler.adjust();
  scheduler.adjust();
  scheduler.schedule(0);
  t.mock.timers.tick(1);
  assert.deepEqual(requests.map(r=>r.quick),[true,false]);
  assert.equal(requests[0].isCurrent(),false);
  requests[0].resolve();
  await Promise.resolve();
  t.mock.timers.tick(250);
  assert.equal(requests.length,2);
  assert.equal(requests[1].isCurrent(),true);
  scheduler.cancel();
  assert.equal(requests[1].isCurrent(),false);
  requests[1].resolve();
});
