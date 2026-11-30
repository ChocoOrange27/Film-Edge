// Port of Face5x7, DotFaces, DXBars and SevenSegmentFace from SpektraLab.
// See third_party/SpektraLab and NOTICE.md. GPL-3.0-or-later.
const { faces } = require('./upstream-data.json');
const rect = (s0,t0,s1,t1) => ({type:'poly', points:[s0,t0,s1,t0,s1,t1,s0,t1]});
function glyph(ch) { return faces.matrix57[ch] || faces.matrix57[ch.toUpperCase()]; }
function matrixText(text,{cap=1.5,xscale=1,bold=false,s0=0,baseT=0}={},out) {
  const p=cap/7,cw=p*xscale,ov=.02*p,ncol=bold?6:5; let x=0;
  for(const ch of text) {
    const g=ch==='0'?[14,17,17,17,17,17,14]:glyph(ch);
    if(ch===' '||!g){x+=4*cw;continue;}
    if(out) for(let row=0;row<7;row++) {
      const bits=bold?((g[row]<<1)|g[row]):g[row], top=bold?0x20:0x10;
      for(let c=0;c<ncol;) {
        if(!(bits&(top>>c))){c++;continue;} let e=c;
        while(e<ncol&&(bits&(top>>e)))e++;
        out.push(rect(s0+x+c*cw-ov,baseT-(7-row)*p-ov,s0+x+e*cw+ov,baseT-(6-row)*p+ov)); c=e;
      }
    }
    x+=(ncol+1)*cw;
  }
  return Math.max(0,x-cw);
}
const FACE = { names:[7,9,9], numbers:[12,16,14],small:[8,12,10],tiny:[3,5,4],matrix57:[5,7,6] };
function dotRows(rows,{s0,t0,ps,pt,d},out) {
  if(!out)return;
  rows.forEach((row,r)=>[...row].forEach((cell,c)=>{if(cell==='#')out.push({type:'circle',s:s0+c*ps,t:t0+r*pt,r:d/2});}));
}
function dotsText(text,face='names',{ps=.1155,pt=.0984,d=.114,space=4,s0=0,baseT=0}={},out) {
  const [ncol,nrow,advance]=FACE[face];let x=0;
  for(let i=0;i<text.length;) {
    if(text[i]===' '){x+=space*ps;i++;continue;}
    let rows,ch=text[i++];
    const roman3=text.slice(i-1,i+2)==='III'&&(i+2===text.length||text[i+2]===' ')&&i>1&&![' ','I'].includes(text[i-2]);
    const roman2=text.slice(i-1,i+1)==='II'&&(i+1===text.length||text[i+1]===' ')&&i>1&&text[i-2]===' ';
    if((face==='names'||face==='matrix57')&&roman3) { rows=face==='names'?faces.namesRoman3:Array(7).fill('#.#.#');i+=2; }
    else if(face==='names'&&roman2){ rows=faces.namesRoman2;i++; }
    else if(face==='matrix57') {
      const bits=ch.toUpperCase()==='D'?[30,17,17,17,17,17,30]:glyph(ch);
      rows=bits?.map(b=>Array.from({length:5},(_,j)=>b&(16>>j)?'#':'.').join(''));
    } else if(face==='tiny') rows=faces.tinyTable[Number(ch)];
    else rows=faces[face][ch.toUpperCase()];
    if(rows)dotRows(rows,{s0:s0+x+d/2,t0:baseT-d/2-(nrow-1)*pt,ps,pt,d},out);
    x+=advance*ps;
  }
  return Math.max(0,x-(advance-ncol+1)*ps+d);
}
function fitWords(text,width,measure) {
  let s=text;
  while(s&&measure(s)>width) {const cut=s.lastIndexOf(' ');s=cut>0?s.slice(0,cut):s.slice(0,-1);}
  return s;
}
function dxBits(dx,frame,half) {
  const bits=Array(23).fill(0),p1=(dx>>4)&127,p2=dx&15,f=Math.min(Math.max(frame,0),63);
  for(let i=0;i<7;i++)bits[1+i]=(p1>>(6-i))&1;
  for(let i=0;i<4;i++)bits[9+i]=(p2>>(3-i))&1;
  for(let i=0;i<6;i++)bits[13+i]=(f>>(5-i))&1;
  bits[19]=half?1:0;bits[21]=bits.slice(0,21).reduce((a,b)=>a+b,0)%2;return bits;
}
function dxTracks(bits) {
  return {clock:Array.from({length:31},(_,i)=>i<5||i>=28?1:(i-5)%2),data:Array.from({length:31},(_,i)=>i<5?(i%2===0?1:0):i>=28?((i-28)%2===0?1:0):bits[i-5])};
}
function sevenSegment(text,h,skew=Math.tan(8*Math.PI/180)) {
  const segments=['abcdef','bc','abged','abgcd','fgbc','afgcd','afgedc','abc','abcdefg','abcdfg'];
  const w=.52*h,th=.14*h;let x=0;const polys=[];
  const add=(x0,y0,ww,hh)=>polys.push([x0+skew*y0,y0,x0+ww+skew*y0,y0,x0+ww+skew*(y0+hh),y0+hh,x0+skew*(y0+hh),y0+hh]);
  for(const ch of text) {
    if(ch===' '){x+=.45*h;continue;}
    if(ch==="'"){add(x,.72*h,th,.28*h);x+=.35*h;continue;}
    if(!/\d/.test(ch)){x+=.45*h;continue;}
    const gap=.6*th;
    for(const seg of segments[Number(ch)]) {
      if(seg==='a')add(x+gap,h-th,w-2*gap,th);
      if(seg==='g')add(x+gap,.5*h-.5*th,w-2*gap,th);
      if(seg==='d')add(x+gap,0,w-2*gap,th);
      if(seg==='f')add(x,.5*h+.3*th,th,.5*h-.9*th);
      if(seg==='b')add(x+w-th,.5*h+.3*th,th,.5*h-.9*th);
      if(seg==='e')add(x,.6*th,th,.5*h-.9*th);
      if(seg==='c')add(x+w-th,.6*th,th,.5*h-.9*th);
    } x+=w+.28*h;
  } return polys;
}
function sevenWidth(text,h){let x=0;for(const c of text)x+=(c===' '?.45:c==="'"?.35:.80)*h;return Math.max(0,x-.28*h);}
function dateDots(text,h,emit) {
  const p=h/7;let x=0;
  for(const ch of text) {const g=glyph(ch);if(ch===' '||!g){x+=4*p;continue;}
    for(let row=0;row<7;row++)for(let col=0;col<5;col++)if(g[row]&(16>>col))emit?.(x+(col+.5)*p,(6-row+.5)*p,p);
    x+=6*p;
  }return Math.max(0,x-p);
}
module.exports={rect,dotRows,dotsText,matrixText,fitWords,dxBits,dxTracks,sevenSegment,sevenWidth,dateDots};
