// Shared crop math. Coordinates are in the upright photo's millimetres.
// This module has no IPC, decoding or asynchronous rendering dependency.
(function(root,factory){const api=factory();if(typeof module==='object'&&module.exports)module.exports=api;else root.FilmEdgeCrop=api;})(globalThis,function(){
  const clamp=(v,a,b)=>Math.max(a,Math.min(b,v));
  function box(plan,settings){
    const scale=Math.max(plan.gateWidth/plan.sourceWidth,plan.gateHeight/plan.sourceHeight)*settings.zoom;
    const width=plan.sourceWidth*scale,height=plan.sourceHeight*scale;
    const rangeX=Math.max(0,width-plan.gateWidth)/2,rangeY=Math.max(0,height-plan.gateHeight)/2;
    return{x:-width/2+settings.cropX*rangeX,y:-height/2+settings.cropY*rangeY,width,height,rangeX,rangeY};
  }
  function inverseVector(plan,x,y){const[a,b,c,d]=plan.photoLinear,det=a*d-b*c;return[(d*x-c*y)/det,(-b*x+a*y)/det];}
  function pan(plan,start,dx,dy,pixelsPerMM){
    const b=box(plan,start),[x,y]=inverseVector(plan,dx/pixelsPerMM,dy/pixelsPerMM);
    return{cropX:b.rangeX>1e-8?clamp(start.cropX+x/b.rangeX,-1,1):0,cropY:b.rangeY>1e-8?clamp(start.cropY+y/b.rangeY,-1,1):0};
  }
  function zoom(plan,settings,value,point){
    const target=clamp(value,1,3),before=box(plan,settings),after=box(plan,{...settings,zoom:target});
    const local=point?inverseVector(plan,point[0]-plan.photoCenter[0],point[1]-plan.photoCenter[1]):[0,0];
    const u=(local[0]-before.x)/before.width,v=(local[1]-before.y)/before.height;
    const x=local[0]-u*after.width,y=local[1]-v*after.height;
    return{zoom:target,cropX:after.rangeX>1e-8?clamp((x+after.width/2)/after.rangeX,-1,1):0,cropY:after.rangeY>1e-8?clamp((y+after.height/2)/after.rangeY,-1,1):0};
  }
  function retained(plan,settings){const ratio=plan.gateWidth/plan.gateHeight,source=plan.sourceWidth/plan.sourceHeight;return Math.min(source/ratio,ratio/source)/(settings.zoom*settings.zoom);}
  function frameCoalescer(draw,request,cancel){let queued=null,handle=null;return{
    push(value){queued=value;if(handle===null)handle=request(()=>{handle=null;const value=queued;queued=null;if(value!==null)draw(value);});},
    flush(){if(handle!==null)cancel(handle);handle=null;const value=queued;queued=null;if(value!==null)draw(value);},
    cancel(){if(handle!==null)cancel(handle);handle=null;queued=null;},
  };}
  return{box,pan,zoom,retained,frameCoalescer};
});
