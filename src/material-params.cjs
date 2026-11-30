const {toLinear}=require('./film-material.cjs');

// The parameter block is the original overscan.metal OsP ABI (313 floats).
// Film Edge compiles that unmodified shader and calls its gate_sdf,
// penumbra, perf_sdf and film_alpha functions from an added output kernel.
function materialParams(L,width,height,colour){
  const P=Array(313).fill(0),m=L.matrix,det=m[0]*m[3]-m[1]*m[2];
  const inverse=[m[3]/det,-m[1]/det,-m[2]/det,m[0]/det,(m[2]*m[5]-m[3]*m[4])/det,(m[1]*m[4]-m[0]*m[5])/det];
  const px=L.widthMM/width,py=L.heightMM/height;
  P[0]=width;P[1]=height;P[2]=px;P[5]=inverse[0];P[6]=inverse[2]*py/px;P[7]=inverse[1];P[8]=inverse[3]*py/px;P[9]=inverse[4];P[10]=inverse[5];
  P[14]=0;P[15]=L.gateT0;P[16]=L.gateAlong;P[17]=L.gateAcross;P[19]=L.penumbra;
  for(let i=0;i<12;i++){P[20+i]=L.wobbleA[i];P[32+i]=L.wobblePhase[i];}
  P[44]=L.filmW;P[45]=L.fogAmp;P[46]=L.fogWidth;P[47]=L.fogSeed;P[48]=L.fogPeriod;
  colour.fog.forEach((v,i)=>P[49+i]=v);
  P[83]=L.holed?1:0;P[84]=L.perf.pitch;P[85]=L.perf.along;P[86]=L.perf.across;P[87]=L.perf.edge;P[88]=L.perf.radius;P[89]=L.perfPhase;
  P[93]=L.flareAmp;P[94]=L.flareWidth;
  L.gateR.forEach((v,i)=>P[95+i]=v);P[99]=L.quads.length;
  L.quads.forEach((q,i)=>{let points=[...q.points];if(points.length===6)points.push(points[4],points[5]);while(points.length<8)points.push(0);for(let j=0;j<8;j++)P[100+i*10+j]=points[j];P[108+i*10]=q.round;P[109+i*10]=q.sign;});
  P[180]=L.roughAmp;P[181]=L.roughPeriod;P[182]=L.roughSeed;
  P[183]=L.request.holes==='white'?1:0;
  [246,244,240].forEach((v,i)=>P[184+i]=L.request.holes==='white'?toLinear(v/255):0);
  P[187]=L.perfSeed;P[190]=.125;P[191]=L.wallTilt[0];P[192]=L.wallTilt[1];
  colour.wall.forEach((v,i)=>P[194+i]=v);
  P[197]=L.wallGlow;P[198]=L.wallScatter;P[199]=2;
  P[283]=L.perfDT;P[304]=L.perfShape;P[305]=L.perfRows;
  if(L.cine){const ranges={'8_super':[.08,.18,.5],'16_super':[.18,.32,.75],'35_4perf':[.05,.20,1],'65_5perf':[.3,.6,1],'65_15perf':[.3,.6,1]};const [lo,hi,jit]=ranges[L.fmt.id];P[306]=lo;P[307]=hi;P[308]=jit;}
  P[309]=L.neighbourPrev;P[310]=L.neighbourNext;
  return P;
}
module.exports={materialParams};
