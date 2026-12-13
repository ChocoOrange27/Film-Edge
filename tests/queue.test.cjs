const test=require('node:test');
const assert=require('node:assert/strict');
const {reverseQueue,moveQueueItem,insertionToMoveIndex}=require('../app/queue.js');

test('reverseQueue ignores empty or single-photo lists without mutating',()=>{
  const empty=reverseQueue([],null);
  assert.deepEqual(empty,{items:[],selectedId:null,changed:false});
  const singleInput=[{id:'a',settings:{frameSeed:1,cropX:0.2}}];
  const single=reverseQueue(singleInput,'a');
  assert.equal(single.changed,false);
  assert.equal(single.selectedId,'a');
  assert.deepEqual(single.items,singleInput);
  assert.notEqual(single.items,singleInput);
});

test('reverseQueue reverses photo order, selects the new first photo, and preserves per-photo settings',()=>{
  const a={id:'a',name:'0001.jpg',settings:{frameSeed:1,cropX:0.25,zoom:1.4,rotation:1}};
  const b={id:'b',name:'0002.jpg',settings:{frameSeed:2,cropX:-0.1,zoom:1,rotation:0}};
  const c={id:'c',name:'0003.jpg',settings:{frameSeed:3,cropX:0.5,zoom:2,rotation:2}};
  const original=[a,b,c];

  const first=reverseQueue(original,'a');
  assert.equal(first.changed,true);
  assert.deepEqual(first.items.map(x=>x.id),['c','b','a']);
  assert.equal(first.selectedId,'c');
  assert.equal(first.items[0].settings.cropX,0.5);
  assert.equal(first.items[2].settings.rotation,1);
  assert.deepEqual(original.map(x=>x.id),['a','b','c'],'original array is not mutated');

  // Reversing a second time restores both order and the original first selection.
  const second=reverseQueue(first.items,first.selectedId);
  assert.equal(second.changed,true);
  assert.deepEqual(second.items.map(x=>x.id),['a','b','c']);
  assert.equal(second.selectedId,'a');
});

test('moveQueueItem reorders up and down without mutating the source array',()=>{
  const items=['a','b','c','d'].map((id,i)=>({id,settings:{frameSeed:i+1}}));
  const down=moveQueueItem(items,0,2);
  assert.equal(down.changed,true);
  assert.deepEqual(down.items.map(x=>x.id),['b','c','a','d']);
  assert.deepEqual(items.map(x=>x.id),['a','b','c','d']);

  const up=moveQueueItem(down.items,3,1);
  assert.equal(up.changed,true);
  assert.deepEqual(up.items.map(x=>x.id),['b','d','c','a']);
  assert.equal(up.items[1].settings.frameSeed,4);
});

test('moveQueueItem rejects no-op and out-of-range moves',()=>{
  const items=[{id:'a'},{id:'b'}];
  assert.equal(moveQueueItem(items,0,0).changed,false);
  assert.equal(moveQueueItem(items,-1,1).changed,false);
  assert.equal(moveQueueItem(items,0,2).changed,false);
  assert.equal(moveQueueItem(items,0.5,1).changed,false);
});

test('insertionToMoveIndex maps drop gaps to exact destination indices',()=>{
  // List of 4 items: [0, 1, 2, 3], drop gaps are 0..4
  assert.equal(insertionToMoveIndex(0,0,4),0);
  assert.equal(insertionToMoveIndex(0,1,4),0);
  assert.equal(insertionToMoveIndex(0,2,4),1);
  assert.equal(insertionToMoveIndex(0,4,4),3);

  assert.equal(insertionToMoveIndex(3,0,4),0);
  assert.equal(insertionToMoveIndex(3,2,4),2);
  assert.equal(insertionToMoveIndex(3,3,4),3);
  assert.equal(insertionToMoveIndex(3,4,4),3);

  assert.equal(insertionToMoveIndex(2,1,4),1);
  assert.equal(insertionToMoveIndex(2,2,4),2);
  assert.equal(insertionToMoveIndex(2,3,4),2);
  assert.equal(insertionToMoveIndex(2,4,4),3);

  assert.equal(insertionToMoveIndex(1,99,4),3);
  assert.equal(insertionToMoveIndex(1,-5,4),0);
  assert.equal(insertionToMoveIndex(0,1,1),0);
});
