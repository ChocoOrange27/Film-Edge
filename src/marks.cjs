// Port of FilmLayout.imprints/dateMarks. Typography uses bundled OFL Arimo
// outlines in place of platform Helvetica; Fuji/matrix faces are upstream's.
const {SplitMix64:Rng}=require('./random.cjs');
const {rect,dotRows,dotsText,matrixText,fitWords,dxBits,dxTracks,sevenSegment,sevenWidth,dateDots}=require('./glyphs.cjs');
const {textWidth}=require('./type.cjs');
const {faces}=require('./upstream-data.json');
const tx=(text,s,t,cap=1.22,hscale=1,trackingMM=.06,weight='bold',scaleAdvances=false)=>({type:'text',text,s,t,sizeMM:cap/.714,hscale,trackingMM,weight,scaleAdvances});
const fitText=(text,slot,size,tracking)=>{const n=Math.floor(Math.max(1,slot/(.68*size+tracking)));if(text.length<=n)return text;const c=text.lastIndexOf(' ',n);return text.slice(0,c>0?c:n);};
function imprints(L) {
  const o=L.request,stock=L.stock,look=stock.id==='cinestill_800t'?{...stock.look,k135:'cinestill',k120:'cinestill'}:stock.look,cam=BigInt(o.cameraSeed>>>0),frm=BigInt(o.frameSeed>>>0),rf=new Rng(Rng.stream(frm^(cam<<32n),3,7));
  const edgeText=o.showText?(o.edgeText||stock.edgeWords[L.fmt.group==='120'?1:0]):'';
  const span=.75*L.canvas.width*L.px,sMin=L.cs-span,sMax=L.cs+span,top=[],bot=[],W=L.filmW;
  if(L.cine)return;
  if(L.perforated) {
    const n0=o.frameNumber>0?o.frameNumber:1+Number(frm%34n),grid0=L.perfPhase+.62,fujiNeg=look.k135==='fujiNeg',ilford=look.k135==='ilford';
    const dx=['kodak','fujiNeg','ilford'].includes(look.k135)?(look.dx??-1):-1,dxLength=fujiNeg?14.1:ilford?13.06:12.7,mod=dxLength/31;
    L.dxNumber=dx>=0?dx:null;
    const dxCode=(s,num,half,dst)=>{
      if(dx<0)return;const bits=dxBits(dx,Math.max(0,num),half),tracks=dxTracks(bits);L.dxCodes.push({s,frame:Math.max(0,num),half,bits});
      for(const [row,ta,tb] of [[tracks.clock,W-2.17,W-.87+.01],[tracks.data,W-.87,W+.10]])for(let i=0;i<31;) {
        if(!row[i]){i++;continue;}let j=i;while(j<31&&row[j])j++;dst.push(rect(s+i*mod,ta,s+j*mod,tb));i=j;
      }
    };
    const arrow=(a0,a1,tc,head,halfH)=>{bot.push(rect(a0,tc-.09,a1-.75*head,tc+.09),{type:'poly',points:[a1-head,tc-halfH,a1,tc,a1-head,tc+halfH]});};
    const mLo=Math.floor((sMin-grid0)/19)-1,mHi=Math.ceil((sMax-grid0)/19)+1;
    for(let m=mLo;m<=mHi;m++) {
      const s=grid0+19*m+((look.k135==='kodak'||fujiNeg)?19:0),half=2*n0+m,num=Math.floor(half/2),aHalf=half%2!==0;
      switch(look.k135) {
        case 'kodak':{
          const light=look.lightNumbers,cap=light?1.07:1.22,base=light?1.69:1.53;
          if(!aHalf)top.push(tx(String(num),s+16.9,base,cap,light?1:1.25,light?.04:.25,light?'regular':'bold'));
          else if(edgeText) {
            const s0=s+(light?5.1:6.4),name=fitText(edgeText,19+16.9-(s0-s)-2,cap/.714,.06),nameTx=tx(name,s0,base,cap);
            if(light&&name.includes(' ')){const [head,...rest]=name.split(' ');nameTx.text=head;top.push(tx(rest.join(' '),s0+textWidth(head,nameTx)+1.3,base,cap,1,.06,'regular'));}
            top.push(nameTx);
            if(look.nameBlocks&&!light){let b0=s0+textWidth(nameTx.text,nameTx)+.58;for(let i=0;i<2;i++){top.push(rect(b0,base-cap,b0+1.09,base));b0+=1.52;}}
          }
          dxCode(s,num,aHalf,bot);
          if(aHalf){bot.push(tx(`${num}A`,s+15.3,W-.84,.90,light?1:1.25,light?.03:.25,light?'regular':'bold'));arrow(s+14.47,s+18.07,W-.28,.6,.26);}
          else bot.push(tx(String(num),s+16,W-.14,1.40,light?1:1.25,light?.03:.25,light?'regular':'bold'));
          break;
        }
        case 'fujiNeg':{
          const n=`${num}${aHalf?'A':''}`,ps=.090;
          dotsText(n,'small',{ps,s0:s+(aHalf?16.38:15.75),baseT:1.60},top);
          if(aHalf&&edgeText){const params={ps:.1155,d:.114,space:4},name=fitWords(edgeText,9.8,t=>dotsText(t,'names',params));dotsText(name,'names',{...params,s0:s+5.5,baseT:1.50},top);}
          dxCode(s,num,aHalf,bot);
          dotsText(n,'small',{ps,s0:s+(aHalf?16.1:15.25),baseT:aHalf?W-.41:W-.31},bot);
          if(aHalf)arrow(s+14.6,s+15.85,W-1,.55,.3);break;
        }
        case 'fujiSlide':{
          const sn=L.perfPhase+.56+3.5+19*m;
          if(!aHalf){
            dotsText(String(num),'numbers',{s0:sn,baseT:1.8},top);dotsText(String(num),'numbers',{s0:sn+.1,baseT:W-.27},bot);
            if(edgeText){const name=fitWords(edgeText,21,t=>dotsText(t,'names',{space:10}));dotsText(name,'names',{space:10,s0:sn+16,baseT:1.77},top);}
          }else{const sa=sn-19,foot=W-.40;dotsText('36','tiny',{ps:.135,s0:sa+14.75,baseT:foot},bot);dotRows(faces.arrow,{s0:sa+16.05+.057,t0:foot-.057-11*.0984,ps:.1155,pt:.0984,d:.114},bot);dotsText(`${num}A`,'small',{s0:sa+18.88,baseT:foot},bot);}break;
        }
        case 'ilford':{
          const c=L.perfPhase+2.85+19*(m+1),t0=top.length,b0=bot.length;
          dxCode(0,num,aHalf,top);
          if(aHalf){matrixText(`${num}A`,{cap:1.20,s0:14.9,baseT:W-.35},top);if(edgeText){const params={cap:1.5},name=fitWords(edgeText,26,t=>matrixText(t,params));matrixText(name,{...params,s0:8.7,baseT:1.85},bot);}}
          else matrixText(String(num),{cap:1.6,bold:true,s0:14.6,baseT:W-.35},top);
          for(const [arr,start] of [[top,t0],[bot,b0]])for(let i=start;i<arr.length;i++)if(arr[i].type==='poly')arr[i].points=arr[i].points.map((v,k)=>k%2?W-v:c-v);
          break;
        }
        case 'cinestill':{
          // Engine-only addition beyond the Swift guide: CineStill's square
          // name face and stepped arrow, overscan.cpp:2369 (same revision).
          const f=Math.floor(m/2),numbered=m-2*f===0,sN=L.perfPhase+6.34+19*(2*f),n=n0+f;
          const mono=(text,s,t,cap,hs)=>({...tx(text,s,t,cap,hs,0),nativeFont:'Menlo-Bold',nativeSizeMM:cap/.729,scaleAdvances:true});
          if(numbered){bot.push(mono(String(n),sN,W-.02,1.68,1.28));if(edgeText){const p={cap:1.38,xscale:1.16},name=fitWords(edgeText,36,t=>matrixText(t,p));matrixText(name,{...p,s0:sN-6.21,baseT:1.64},top);}}
          else{const sa=sN+18.59,tc=W-.915;let a0=0;for(const[end,halfH]of[[.37,.455],[.80,.365],[1.08,.235],[1.50,.094]]){bot.push(rect(sa+a0,tc-halfH,sa+end+.01,tc+halfH));a0=end;}bot.push(mono(`${n}A`,sa+1.75,W-.50,1,1.25));}break;
        }
        case 'cine':{
          if(half%2===0){const sd=s+2.06;bot.push(rect(sd,W-.91,sd+1.16,W-.69));if(((half/2)%2+2)%2===0&&edgeText){const p={cap:.88,xscale:.93},name=fitWords(edgeText,27.4,t=>matrixText(t,p));matrixText(name,{...p,s0:sd+10.1,baseT:W-.47},bot);}}break;
        }
      }
    }
    if(fujiNeg||look.stripes)for(const side of [0,1]) {
      const band=(d,w)=>{const c=side?W-d:d;return[c-w/2,c+w/2];};
      const[g0,g1]=band(2.83,.33);L.stripes.push({...rect(sMin,g0,sMax,g1),color:'#2d8155'});
      const[r0,r1]=band(3.73,.65);for(let k=Math.floor((sMin-grid0)/38)-1;k<=Math.ceil((sMax-grid0)/38)+1;k++){const a=grid0+k*38;L.stripes.push({...rect(a,r0,a+19,r1),color:'#923b33'});}
    }
  } else if(!L.holed) {
    if(look.k120==='fuji') {
      let maker='',words=edgeText;const cut=words.indexOf(' ');if(cut>=0){maker=words.slice(0,cut);words=words.slice(cut+1).trim();}
      const P=41.1,params={ps:.161,pt:.148,d:.15,space:4},big=(t,s=0,b=0,out)=>dotsText(t,'matrix57',{...params,s0:s,baseT:b},out);
      const roll=rf.uni(0,2*P);let n0=1+Math.floor(rf.uni(0,14));const lot=Math.floor(rf.uni(0,1000))%1000;
      if(o.frameNumber>0)n0=o.frameNumber-Math.ceil(roll/P);
      const tb=L.topRecess>0?Math.max(.9,L.gateT0+L.topRecess-.85):1.60;
      for(let j=Math.floor((sMin+roll)/P)-1;j<=Math.ceil((sMax+roll)/P)+1;j++) {
        const sn=-roll+j*P,num=n0+j,before=num%2===0?maker:String(lot).padStart(3,'0');
        if(before)big(before,sn-3.7-big(before),tb,top);
        if(num<1)continue;
        const wn=big(String(num),sn,tb,top),a=sn+wn+1.45;
        dotRows(faces.tack,{s0:a+.075,t0:tb-.075-6*.148,ps:.161,pt:.148,d:.15},top);
        if(words){const s0=a+4.95,slot=look.code?12:P-3.7-4.5-(s0-sn)-1;let name=words;while(name&&big(name)>slot)name=name.slice(0,-1);big(name,s0,tb,top);if(look.code)dotsText(look.code,'matrix57',{s0:s0+13.2,baseT:tb},top);}
      }
    }else if(look.k120==='cinestill'){
      // CineStill's roll count / left wedge and 4789 or 4727 batch line
      // (overscan.cpp:2549). OFL sans outlines replace platform-only fonts.
      const narrow=(text,cap,hs,s,base,out)=>{const digits=/^\d+$/.test(text),mark={...tx(text,s,base,cap,hs*(digits?1:.76),0,'regular',true),nativeFont:digits?'HelveticaNeue':'ArialNarrow',nativeSizeMM:cap/(digits?.714:.716),nativeHscale:hs};out.push(mark);return textWidth(text,mark);};
      const P=39.5,roll=rf.uni(0,P);let n0=1+Math.floor(rf.uni(0,14));if(o.frameNumber>0)n0=o.frameNumber-Math.ceil(roll/P);
      const tb=L.topRecess>0?Math.max(1.2,L.gateT0+L.topRecess-.85):1.66;
      for(let j=Math.floor((sMin+roll)/P)-1;j<=Math.ceil((sMax+roll)/P)+1;j++){const n=n0+j;if(n<1)continue;const sn=-roll+j*P,wn=narrow(String(n),.92,1.12,sn,tb,top),a=sn+wn+.17,tc=tb-.5;top.push({type:'poly',points:[a,tc,a+3.35,tc-.58,a+3.35,tc+.58]});}
      const Q=66.6,roll2=rf.uni(0,Q),batch=rf.uni()<.5?'4789':'4727',base=W-.43;
      for(let k=Math.floor((sMin+roll2)/Q)-1;k<=Math.ceil((sMax+roll2)/Q)+1;k++){const sb=-roll2+k*Q,wb=narrow(batch,1.15,1,sb,base,bot);if(edgeText){const p=tx('',0,0,1.15,1.13*.76,0,'regular',true);let name=edgeText;while(name&&textWidth(name,p)>20)name=name.slice(0,-1);narrow(name,1.15,1.13,sb+wb+25,base,bot);}}
    }else{
      const period=49.5,cap=1.13,lightTail=stock.id.includes('portra'),roll=rf.uni(0,period),n0=12+Math.floor(rf.uni(0,40));
      const tTop=L.topRecess>0?Math.max(.9,L.gateT0+L.topRecess-.85):1.60,tBot=W-.54;
      for(let j=Math.floor((sMin+roll)/period)-1;j<=Math.ceil((sMax+roll)/period)+1;j++) {
        const s=-roll+j*period,num=tx(String(n0+j),s,tTop,cap,1.3,.04,'bold',true);top.push(num);
        if(edgeText){const all=fitText(edgeText,period-10.8-3,cap/.714,.30),cut=all.indexOf(' '),head=tx(cut<0?all:all.slice(0,cut),0,tTop,cap,1.3,0,'bold',true),tail=tx(cut<0?'':all.slice(cut+1).trim(),0,tTop,cap,1.05,lightTail?.08:.03,lightTail?'medium':'bold',true);
          const gap=tail.text?2.5:0,wn=textWidth(num.text,num),wh=textWidth(head.text,head),wt=tail.text?textWidth(tail.text,tail):0;
          head.s=s+wn+.5*(period-wn-wh-gap-wt);top.push(head);if(tail.text){tail.s=head.s+wh+gap;top.push(tail);}
        }
      }
      const markPeriod=29,mroll=rf.uni(0,markPeriod);let kFirst=Math.ceil(mroll/markPeriod);if((kFirst%2+2)%2)kFirst++;
      for(let k=Math.floor((sMin+mroll)/markPeriod)-1;k<=Math.ceil((sMax+mroll)/markPeriod)+1;k++) {
        const s=-mroll+k*markPeriod,mh=1.12;bot.push({type:'poly',points:[s,tBot-mh,s+1.83*mh,tBot-.5*mh,s,tBot]});
        if((k%2+2)%2===0){const digit=o.frameNumber>0?o.frameNumber+(k-kFirst)/2:1+((Math.trunc(k/2)%9+9)%9);if(digit>=1)bot.push(tx(String(digit),s+2.8,tBot,1.15,1.3,.04,'bold',true));}
      }
    }
  }
  L.edge=top.concat(bot);
  // Manufacturer imprint variance, exactly the upstream frame-7 stream.
  for(const mark of [...L.edge,...L.stripes])mark.gain=mark.type==='circle'?Math.max(.8,Math.min(1,.92+.03*rf.normal())):Math.max(.6,Math.min(1,.80+.2*rf.uni()+.05*rf.normal()));
}
function dateMarks(L) {
  const o=L.request,format=L.fmt.id;if(!['135','135_half','120_645'].includes(format))return [];
  const text=o.dateText;if(!text)return [];
  const marks=[],style=o.dateStyle,k=o.dateSize,gw=L.gateAlong,gh=L.gateAcross,gt=L.gateT0;
  const width=(t,h)=>style==='lcd'?sevenWidth(t,h):dateDots(t,h);
  const draw=(t,h,place)=>{
    if(style==='lcd')for(const points of sevenSegment(t,h)){const mapped=[];for(let i=0;i<points.length;i+=2)mapped.push(...place(points[i],points[i+1]));marks.push({type:'poly',points:mapped});}
    else dateDots(t,h,(x,y,p)=>{if(style==='dots'){const[s,t]=place(x,y);marks.push({type:'circle',s,t,r:.36*p});}else{const hp=.51*p,points=[];for(const[px,py]of[[x-hp,y-hp],[x+hp,y-hp],[x+hp,y+hp],[x-hp,y+hp]])points.push(...place(px,py));marks.push({type:'poly',points});}});
  };
  if(format==='120_645'){const h=.55*k,base=gt+gh+.30+h,s0=.92*gw-width(text,h);draw(text,h,(x,y)=>[s0+x,base-y]);return marks;}
  if(o.datePlacement==='between'||style==='data') {
    const gap=Math.max(.6,L.canvas.width*L.px-gw)*.5,h=(style==='data'?.50:.55)*k,w=width(text,h),sC=-.5*gap,tC=gt+.5*gh+.5*w;
    draw(text,h,(x,y)=>[sC+.5*h-y,tC-x]);
  }else{
    const h=(style==='dots'?.95:1.3)*k,w=width(text,h),right=o.dateCorner.endsWith('r'),bottom=o.dateCorner.startsWith('b'),over=(style==='lcd'?h*Math.tan(8*Math.PI/180):0)+.1;
    const s0=Math.min(Math.max(right?gw-3-w:3,.1),Math.max(.1,gw-w-over));
    const base=Math.min(Math.max(bottom?gt+gh-2.4:gt+2.4+h,Math.min(gt+h+.1,gt+gh-.1)),gt+gh-.1);
    draw(text,h,(x,y)=>[s0+x,base-y]);
  }return marks;
}
module.exports={imprints,dateMarks};
