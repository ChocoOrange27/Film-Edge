// FilmLayout.layout and gateShape ported from SpektraLab (GPL-3.0-or-later).
// All coordinates are millimetres along (s) / across (t) the film.
const { SplitMix64:Rng } = require('./random.cjs');
const {settings:normalize,catalog}=require('./settings.cjs');
const {imprints,dateMarks}=require('./marks.cjs');
const clamp=(v,a,b)=>Math.min(b,Math.max(a,v));
const CINE={
  '8_super':{pitch:4.234,along:1.143,across:.914,edge:.51,radius:.13,shape:0,rows:1,perfs:1,aspect:[3,2],guided:1.47,mech:.25,tTol:.025,reg:.08,advErr:.02,neighbours:true,atLine:false},
  '16_super':{pitch:7.605,along:1.270,across:1.829,edge:.902,radius:.25,shape:0,rows:2,perfs:1,aspect:[16,9],guided:2.825,mech:.35,tTol:.04,reg:.04,advErr:.015,neighbours:true,atLine:true},
  '35_4perf':{pitch:4.740,along:1.854,across:2.794,edge:2.01,radius:.127,shape:1,rows:0,perfs:4,aspect:[3,2],guided:0,mech:.5,tTol:.05,reg:.03,advErr:.01,neighbours:false},
  '65_5perf':{pitch:4.75,along:1.981,across:2.794,edge:2.97,radius:.51,shape:0,rows:0,perfs:5,aspect:[20,9],guided:0,mech:.5,tTol:.05,reg:.03,advErr:.01,neighbours:false},
  '65_15perf':{pitch:4.75,along:1.981,across:2.794,edge:2.97,radius:.51,shape:0,rows:0,perfs:15,aspect:[4,3],guided:0,mech:.5,tTol:.05,reg:.03,advErr:.01,neighbours:false},
};
function gateShape(L,family,rc) {
  if(family==='shouldered')L.gateT0=rc.uni(1.10,1.35)+(L.gateT0-.5*(L.filmW-L.gateAcross));
  const s0=0,t0=L.gateT0,gw=L.gateAlong,gh=L.gateAcross,quads=[];
  const quad=(points,round,sign)=>{if(quads.length<8)quads.push({points,round,sign});};
  const radii=(lo,hi)=>{for(let i=0;i<4;i++)L.gateR[i]=rc.uni(lo,hi);};
  const sideCut=(top,ea,eb,depth,slope,round)=>{
    const te=top?t0:t0+gh,out=top?-1:1,dIn=depth-round,k=slope/Math.max(depth,.001);
    quad([s0+ea-k+round,te+out,s0+gw-eb+k-round,te+out,s0+gw-eb-slope+round,te-out*dIn,s0+ea+slope-round,te-out*dIn],round,-1);
  };
  const bandCut=(top,ea,eb,d0,d1,a0,a1)=>{const te=top?t0:t0+gh,out=top?-1:1;quad([s0+ea+a0,te-out*d0,s0+gw-eb-a0,te-out*d0,s0+gw-eb-a1,te-out*d1,s0+ea+a1,te-out*d1],.02,-1);};
  L.gateFamily=family;
  switch(family) {
    case 'rounded':{const r=rc.uni(.42,.62);for(let i=0;i<4;i++)L.gateR[i]=Math.max(.2,r+rc.uni(-.08,.08));break;}
    case 'eared':
      radii(.02,.08);
      for(const top of [true,false]) {
        const te=top?t0:t0+gh,out=top?-1:1,depth=rc.uni(.48,.65),ea=rc.uni(0,.05),eb=rc.uni(0,.05),la=rc.uni(1.5,2.2),lb=rc.uni(1.5,2.2);
        quad([s0+ea+la,te+out,s0+gw-eb-lb,te+out,s0+gw-eb-lb,te-out*depth,s0+ea+la,te-out*depth],0,-1);
        const ra=(la*la+depth*depth)/(2*depth),rb=(lb*lb+depth*depth)/(2*depth);
        quad([s0+ea+la,te+out*(ra-depth),ra,ra],0,-2);
        quad([s0+gw-eb-lb,te+out*(rb-depth),rb,rb],0,-2);
      }break;
    case 'shouldered':{
      radii(.04,.12);L.gateR[0]=rc.uni(.28,.5);L.gateR[1]=rc.uni(.28,.5);
      const ea=rc.uni(3.1,3.8),eb=rc.uni(3.1,3.8),depth=rc.uni(1.35,1.6),steep=rc.uni(.35,.45),knee=rc.uni(.3,.4),leg=rc.uni(2,2.6);
      sideCut(true,ea,eb,knee*depth,steep,.03);bandCut(true,ea,eb,knee*depth-.05,depth,steep-.03,steep+leg);L.topRecess=depth;break;
    }
    case 'kicked':{
      radii(.02,.10);const first=Math.floor(rc.uni(0,4))%4;
      for(let j=0;j<2;j++) {
        const c=(first+2*j+(rc.uni()<.3?1:0))%4,right=c===1||c===2,bottom=c===2||c===3,sc=right?s0+gw:s0,tc=bottom?t0+gh:t0;
        const len=rc.uni(.6,1),kick=rc.uni(.14,.26),dir=right?-1:1,out=bottom?1:-1;
        quad([sc+dir*len,tc-out*.05,sc,tc-out*.05,sc,tc+out*kick],.01,1);
      }break;
    }
    default:radii(L.perforated?.10:.06,L.perforated?.38:.32);
  }
  const nicks=Math.floor(rc.uni(0,2.6));
  for(let i=0;i<nicks;i++) {
    const side=Math.floor(rc.uni(0,4))%4,sz=rc.uni(.04,.12),pos=rc.uni(.08,.92),sign=rc.uni()<.5?1:-1;
    if(side===0||side===2) {const te=side===0?t0:t0+gh,out=(side===0?-1:1)*sign,sc=s0+pos*gw,ax=sc+rc.uni(-.5,.5)*sz;quad([sc-sz,te,sc+sz,te,ax,te+out*sz],.005,sign);}
    else {const se=side===3?s0:s0+gw,out=(side===3?-1:1)*sign,tc=t0+pos*gh,bx=tc+rc.uni(-.5,.5)*sz;quad([se,tc-sz,se,tc+sz,se+out*sz,bx],.005,sign);}
  }
  L.quads=quads;
  // These draws follow the original C++ gate_shape, and use the gate's own
  // stream. The previous guide retained neither the machined edge nor seed.
  L.roughAmp=rc.uni(.003,.009);L.roughPeriod=rc.uni(.08,.20);L.roughSeed=Number(rc.next()&0xffffffn);
}
function filmToCanvas(L) {
  const c=Math.cos(L.scanRot),sn=Math.sin(L.scanRot);
  let m=[c,-sn,sn,c,L.cu-c*L.cs-sn*L.ct,L.cv+sn*L.cs-c*L.ct],w=L.canvas.width*L.px,h=L.canvas.height*L.px;
  for(let i=0;i<L.turn;i++){m=[-m[1],m[0],-m[3],m[2],h-m[5],m[4]];[w,h]=[h,w];}return m;
}
function layout(input,image={width:3600,height:2400}) {
  const o=normalize(input),fmt=catalog.formats.find(f=>f.id===o.format),stock=catalog.stocks.find(s=>s.id===o.stockId),cine=CINE[fmt.id],small=cine?Math.min(1,2*cine.mech):1;
  const photoLandscape=o.orientation==='auto'?image.width>=image.height:o.orientation==='landscape';
  const base=(photoLandscape!==(fmt.along>=fmt.across))?1:0;
  const turn=(base+o.rotation)%4,orientedW=turn%2?fmt.across:fmt.along,orientedH=turn%2?fmt.along:fmt.across;
  const density=Math.min(Math.max(1,image.width)/orientedW,Math.max(1,image.height)/orientedH);
  const frameW=Math.max(1,Math.round(fmt.along*density)),frameH=Math.max(1,Math.round(fmt.across*density));
  const px=Math.max(fmt.along,fmt.across)*1000/Math.max(frameW,frameH)/1000;
  const cam=BigInt(o.cameraSeed>>>0),frm=BigInt(o.frameSeed>>>0),rc=new Rng(Rng.stream(cam,2,1)),rf=new Rng(Rng.stream(frm^(cam<<32n),3,1));
  const L={request:o,fmt,stock,cine,px,turn,gateAlong:frameW*px,gateAcross:frameH*px,gateS0:0,gateR:[0,0,0,0],topRecess:0,perforated:fmt.perforated,holed:fmt.perforated,perfPhase:0,perfDT:0,perfShape:0,perfRows:0,neighbourPrev:0,neighbourNext:0,perf:{pitch:4.75,along:1.98,across:2.8,edge:2,radius:.5},edge:[],date:[],dxCodes:[],stripes:[]};
  if(cine){rc.uni();L.filmW=fmt.film;const tOff=rc.uni(-cine.tTol,cine.tTol)+rf.normal()*.025*small,guided=cine.guided<=0?.5*(L.filmW-L.gateAcross):cine.rows===2?L.filmW-cine.guided-L.gateAcross:cine.guided;L.gateT0=guided+tOff;}
  else {L.filmW=fmt.film+(fmt.perforated?0:rc.uni(-.15,.15));L.gateT0=.5*(L.filmW-L.gateAcross)+(fmt.perforated?rc.uni(-.10,.10):rc.uni(-.45,.45))+rf.normal()*.025;}
  L.wobbleA=[];L.wobblePhase=[];
  for(let i=0;i<12;i++){L.wobbleA.push(rc.normal()*.012/(i%3+1)*(cine?.mech||1));L.wobblePhase.push(rc.uni(0,2*Math.PI));} L.penumbra=rc.uni(.18,.4)*(cine?.mech||1)/(2*5.6);
  const rg=new Rng(Rng.stream(cam,2,2)),family=o.gate==='auto'?fmt.families[Math.floor(rg.uni(0,fmt.families.length))%fmt.families.length]:o.gate;
  gateShape(L,family,rg);
  if(cine){L.gateR=L.gateR.map(r=>r*cine.mech);L.roughAmp*=cine.mech;if(cine.mech<.5)L.quads=[];}
  if(fmt.perforated){L.perfPhase=clamp(-3.3+rc.uni(-.7,.7)+rf.normal()*.08,-4.1,-2.6);if(fmt.id==='135_sprocket')L.perfPhase=-new Rng(Rng.stream(frm^(cam<<32n),3,26)).uni(0,4.75);}
  if(cine){
    const rk=new Rng(Rng.stream(cam,2,29)),rn=new Rng(Rng.stream(frm^(cam<<32n),3,30));
    L.holed=true;L.perf={pitch:cine.pitch,along:cine.along,across:cine.across,edge:cine.edge,radius:cine.radius};L.perfShape=cine.shape;L.perfRows=cine.rows;
    const reg=rk.uni(-cine.reg,cine.reg),jitter=rn.normal()*cine.advErr;
    L.perfPhase=.5*L.gateAlong-.5*cine.along+((cine.atLine||cine.perfs%2===0)?.5*cine.pitch:0)+reg+jitter;
    const prev=cine.perfs*cine.pitch+rn.normal()*cine.advErr,next=cine.perfs*cine.pitch+rn.normal()*cine.advErr;
    if(cine.neighbours){L.neighbourPrev=prev;L.neighbourNext=next;}
  }
  const keyhole=fmt.group==='120'&&(o.perforation==='ks65'||(o.perforation==='auto'&&stock.use==='cine'));
  if(keyhole){L.holed=true;L.perf={pitch:4.75,along:1.981,across:2.794,edge:.985,radius:.51};L.perfDT=new Rng(Rng.stream(cam,2,23)).uni(-.25,.25);L.perfPhase=-new Rng(Rng.stream(frm^(cam<<32n),3,24)).uni(0,4.75);}
  let marginAlong;
  if(o.view==='strip'||fmt.id==='135_sprocket'||cine){marginAlong=fmt.perforated?(fmt.along<20?rc.uni(.4,.5):rc.uni(.75,.95)):rc.uni(1.3,2.1)+rf.uni(-.25,.25);L.tLo=0;L.tHi=L.filmW;}
  else {marginAlong=.9+rf.uni(-.1,.1);L.tLo=L.gateT0-1.1;L.tHi=L.gateT0+L.gateAcross+1.1;}
  if(cine){const [a,b]=cine.aspect,canvasAlong=!cine.neighbours?cine.perfs*cine.pitch:fmt.across>fmt.along?L.filmW*b/a:L.filmW*a/b;marginAlong=Math.max(0,.5*(canvasAlong-L.gateAlong));}
  const mPx=Math.round(marginAlong/px),alongPx=frameW+2*mPx,acrossPx=Math.round((L.tHi-L.tLo)/px),sOrigin=-mPx*px,tOrigin=L.gateT0-Math.round((L.gateT0-L.tLo)/px)*px;
  L.canvas={width:alongPx,height:acrossPx};L.out=turn%2?{width:acrossPx,height:alongPx}:L.canvas;
  const tiltLim=Math.min(.35,Math.asin(Math.min(1,.27/(.5*alongPx*px)))*180/Math.PI);
  L.scanRot=clamp(rf.normal()*.14,-tiltLim,tiltLim)*Math.PI/180;
  const ds=rf.normal()*.08*small,dt=rf.normal()*.06*small;
  L.cu=.5*alongPx*px;L.cv=.5*acrossPx*px;L.cs=sOrigin+.5*alongPx*px+ds;L.ct=tOrigin+.5*acrossPx*px+dt;
  L.sLo=sOrigin;L.sHi=sOrigin+alongPx*px;L.matrix=filmToCanvas(L);L.widthMM=L.out.width*px;L.heightMM=L.out.height*px;
  L.fogAmp=o.fog>0?o.fog*.184*2**(.3+rc.uni(-.4,.4)):0;
  L.fogWidth=fmt.perforated?rc.uni(.8,1.8):rc.uni(1.2,2.6);
  if(cine)L.fogWidth=(.8+(L.fogWidth-1.2)/1.4)*small;
  L.flareAmp=rc.uni(.10,.35);L.flareWidth=rc.uni(.03,.08);L.fogSeed=Number(rf.next()&0xffffffn);L.fogPeriod=rc.uni(5,11);
  const rl=new Rng(Rng.stream(frm^(cam<<32n),3,3));L.perfSeed=Number(rl.next()&0xffffffn);
  const wallAngle=rl.uni(0,2*Math.PI);L.wallTilt=[Math.cos(wallAngle),Math.sin(wallAngle)];L.wallGlow=o.holes==='white'?rl.uni(.02,.06):rl.uni(.01,.03);L.wallScatter=rl.uni(.02,.035);
  L.holes=[];
  if(L.holed)for(let k=Math.floor((L.sLo-6-L.perfPhase)/L.perf.pitch);L.perfPhase+k*L.perf.pitch<L.sHi+6;k++) {
    const s=L.perfPhase+k*L.perf.pitch;
    for(const [row,t] of [[1,L.perf.edge+L.perfDT],[2,L.filmW-L.perf.edge-L.perf.across+L.perfDT]])if(!L.perfRows||L.perfRows===row)L.holes.push({s,t,w:L.perf.along,h:L.perf.across});
  }
  imprints(L);if(o.dateEnabled)L.date=dateMarks(L);
  return L;
}
module.exports={layout,gateShape,filmToCanvas,CINE};
