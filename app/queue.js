// Shared photo queue ordering helpers. Pure functions so Node tests and the
// renderer share the exact same behavior as Android's StudioStateLogic.
(function(root,factory){
  const api=factory();
  if(typeof module==='object'&&module.exports)module.exports=api;
  else root.FilmEdgeQueue=api;
})(globalThis,function(){
  function reverseQueue(items,selectedId){
    if(!Array.isArray(items)||items.length<2){
      return{items:Array.isArray(items)?items.slice():[],selectedId:selectedId??null,changed:false};
    }
    const next=items.slice().reverse();
    return{items:next,selectedId:next[0]?.id??null,changed:true};
  }

  function moveQueueItem(items,fromIndex,toIndex){
    if(!Array.isArray(items))return{items:[],changed:false};
    if(!Number.isInteger(fromIndex)||!Number.isInteger(toIndex))return{items:items.slice(),changed:false};
    if(fromIndex<0||fromIndex>=items.length||toIndex<0||toIndex>=items.length||fromIndex===toIndex){
      return{items:items.slice(),changed:false};
    }
    const next=items.slice();
    const [moved]=next.splice(fromIndex,1);
    next.splice(toIndex,0,moved);
    return{items:next,changed:true};
  }

  // Maps a drop insertion slot (0..length) in a vertical list into the final
  // index after removing the dragged item from fromIndex.
  function insertionToMoveIndex(fromIndex,insertAt,length){
    if(!Number.isInteger(fromIndex)||!Number.isInteger(insertAt)||!Number.isInteger(length)||length<2)return fromIndex;
    if(fromIndex<0||fromIndex>=length)return fromIndex;
    const clamped=Math.max(0,Math.min(length,insertAt));
    return clamped>fromIndex?clamped-1:clamped;
  }

  return{reverseQueue,moveQueueItem,insertionToMoveIndex};
});
