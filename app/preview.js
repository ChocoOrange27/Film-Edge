(function(root){
  function createPreviewScheduler(render){
    let timer,revision=0,adjusting=false,quickInFlight=false,pending=null;

    function request(quick){
      const current=revision;
      return render(quick,()=>current===revision);
    }

    function cancel(){
      clearTimeout(timer);
      pending=null;
      adjusting=false;
      revision++;
    }

    function schedule(delay=80){
      cancel();
      timer=setTimeout(()=>request(false),delay);
    }

    async function renderPending(){
      if(quickInFlight||pending===null)return;
      const quick=pending;
      pending=null;
      if(!quick){
        adjusting=false;
        await request(false);
        return;
      }
      quickInFlight=true;
      try{
        await request(true);
      }finally{
        quickInFlight=false;
        renderPending();
      }
    }

    function adjust(){
      clearTimeout(timer);
      // Let a quick preview display during this drag even if more input arrives.
      if(!adjusting){
        adjusting=true;
        revision++;
      }
      timer=setTimeout(()=>{
        pending=false;
        renderPending();
      },200);
      pending=true;
      renderPending();
    }

    return {schedule,adjust,cancel};
  }

  const api={createPreviewScheduler};
  if(typeof module==='object'&&module.exports)module.exports=api;
  else root.FilmEdgePreview=api;
})(globalThis);
